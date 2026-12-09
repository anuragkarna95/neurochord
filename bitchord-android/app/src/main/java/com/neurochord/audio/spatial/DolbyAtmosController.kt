package com.neurochord.audio.spatial

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.Spatializer
import android.media.audiofx.AudioEffect
import android.os.Build
import androidx.compose.runtime.Immutable
import com.neurochord.audio.VirtualAtmosMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

@Immutable
data class SpatialAudioStatus(
    val spatializerSupported: Boolean = false,
    val spatializerEnabled: Boolean = false,
    val headTrackerAvailable: Boolean = false,
    val immersiveLevelLabel: String = "None",
    val motorolaDolbyInstalled: Boolean = false,
    val virtualAtmosMode: VirtualAtmosMode = VirtualAtmosMode.OFF,
    val bypassedForUsbDac: Boolean = false,
)

/**
 * Android 16 `AudioManager.spatializer` + Motorola Dolby Atmos bridge + 3D Virtual Atmos controller.
 */
object DolbyAtmosController {

    private const val MOTOROLA_DOLBY_PACKAGE = "com.motorola.dolby.dolbyui"

    private val _status = MutableStateFlow(SpatialAudioStatus())
    val status: StateFlow<SpatialAudioStatus> = _status.asStateFlow()

    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val motoInstalled = runCatching {
            appCtx.packageManager.getLaunchIntentForPackage(MOTOROLA_DOLBY_PACKAGE) != null
        }.getOrDefault(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && am != null) {
            runCatching {
                val spatializer = am.spatializer
                val level = spatializer.immersiveAudioLevel
                val levelLabel = when (level) {
                    Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL -> "Multichannel Atmos"
                    Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "None"
                    else -> "Immersive Spatial"
                }
                val headTracker = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    spatializer.isHeadTrackerAvailable
                } else {
                    false
                }
                _status.update {
                    it.copy(
                        spatializerSupported = level != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE,
                        spatializerEnabled = spatializer.isEnabled && spatializer.isAvailable,
                        headTrackerAvailable = headTracker,
                        immersiveLevelLabel = levelLabel,
                        motorolaDolbyInstalled = motoInstalled,
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    spatializer.addOnHeadTrackerAvailableListener(callbackExecutor) { _, available ->
                        _status.update { s -> s.copy(headTrackerAvailable = available) }
                    }
                }
                spatializer.addOnSpatializerStateChangedListener(
                    callbackExecutor,
                    object : Spatializer.OnSpatializerStateChangedListener {
                        override fun onSpatializerEnabledChanged(sp: Spatializer, enabled: Boolean) {
                            _status.update { s -> s.copy(spatializerEnabled = enabled && sp.isAvailable) }
                        }

                        override fun onSpatializerAvailableChanged(sp: Spatializer, available: Boolean) {
                            _status.update { s -> s.copy(spatializerEnabled = sp.isEnabled && available) }
                        }
                    },
                )
            }
        } else {
            _status.update { it.copy(motorolaDolbyInstalled = motoInstalled) }
        }
    }

    fun setVirtualAtmosMode(mode: VirtualAtmosMode, explicitOverride: Boolean = true) {
        _status.update {
            it.copy(
                virtualAtmosMode = mode,
                bypassedForUsbDac = if (explicitOverride) false else it.bypassedForUsbDac,
            )
        }
    }

    /**
     * Automatically disables conflicting virtual spatialization when a wired USB DAC + IEM
     * profile is active to avoid double-processing, unless the user explicitly enabled it.
     */
    fun onUsbDacStateChanged(usbDacActive: Boolean) {
        _status.update { current ->
            if (usbDacActive && current.virtualAtmosMode == VirtualAtmosMode.OFF) {
                current.copy(bypassedForUsbDac = true)
            } else if (!usbDacActive) {
                current.copy(bypassedForUsbDac = false)
            } else {
                current
            }
        }
    }

    /**
     * Builds a 1-tap Intent to open Motorola's system Dolby Atmos panel (`com.motorola.dolby.dolbyui`)
     * or falls back to Android's standard `ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL`.
     */
    fun createSystemDolbyIntent(context: Context, audioSessionId: Int = 0): Intent {
        val motoLaunch = runCatching {
            context.packageManager.getLaunchIntentForPackage(MOTOROLA_DOLBY_PACKAGE)
        }.getOrNull()
        if (motoLaunch != null) {
            return motoLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
