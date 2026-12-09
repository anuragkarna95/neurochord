package com.bitchord.synth

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.neurochord.audio.AudiophileDspConfig
import com.neurochord.audio.FftSpectrumFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-wide singleton coordinating NeuroChord's [AiSynthAudioProcessor] instances across
 * BitChord's active & spare ExoPlayer decks, automatic headphone/speaker entrainment routing,
 * and UI state observation.
 */
@OptIn(UnstableApi::class)
object NeuroSynthController {

    private val _state = MutableStateFlow(SynthEngineState())
    val state: StateFlow<SynthEngineState> = _state.asStateFlow()

    private val _audiophileConfig = MutableStateFlow(AudiophileDspConfig())
    val audiophileConfig: StateFlow<AudiophileDspConfig> = _audiophileConfig.asStateFlow()

    private val _fftSpectrum = MutableStateFlow(FftSpectrumFrame())
    val fftSpectrum: StateFlow<FftSpectrumFrame> = _fftSpectrum.asStateFlow()

    private val attachedProcessors = CopyOnWriteArrayList<AiSynthAudioProcessor>()
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appContext = context.applicationContext

        // Probe optional external QNN stem model weights without blocking startup
        val modelFile = File(appContext.filesDir, "neuro_models/neurochord_stems_q8.onnx")
        val probeEngine = QnnStemEngine(modelFile)
        val qnnReady = probeEngine.initializeQnnIfAvailable()
        val label = probeEngine.backendLabel
        probeEngine.release()

        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val initialHeadphones = audioManager?.let { isHeadphonesConnected(it) } ?: true

        _state.update {
            it.copy(
                headphonesConnected = initialHeadphones,
                qnnNpuActive = qnnReady,
                qnnBackendLabel = label,
            )
        }
        broadcastState()

        audioManager?.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    updateAudioOutputState(audioManager)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    updateAudioOutputState(audioManager)
                }
            },
            null,
        )
    }

    fun registerProcessor(processor: AiSynthAudioProcessor) {
        if (!attachedProcessors.contains(processor)) {
            attachedProcessors.add(processor)
        }
        processor.updateState(_state.value)
        processor.updateAudiophileConfig(_audiophileConfig.value)
    }

    fun latestFftFrame(): FftSpectrumFrame =
        attachedProcessors.firstOrNull()?.fftSpectrumFlow?.value ?: _fftSpectrum.value

    fun updateAudiophileConfig(transform: (AudiophileDspConfig) -> AudiophileDspConfig) {
        _audiophileConfig.update(transform)
        val cfg = _audiophileConfig.value
        for (proc in attachedProcessors) {
            proc.updateAudiophileConfig(cfg)
        }
    }

    fun unregisterProcessor(processor: AiSynthAudioProcessor) {
        attachedProcessors.remove(processor)
    }

    fun selectPreset(preset: SynthPreset) {
        _state.update { current ->
            val enableEntrainment =
                if (preset == SynthPreset.HIGH_FOCUS_BINAURAL) true else current.entrainmentEnabled
            val hz = if (preset.defaultEntrainmentHz > 0f) {
                preset.defaultEntrainmentHz
            } else {
                current.entrainmentHz
            }
            current.copy(
                preset = preset,
                stemGains = preset.defaultStemGains,
                entrainmentEnabled = enableEntrainment,
                entrainmentHz = hz.coerceIn(0.5f, 40.0f),
            )
        }
        broadcastState()
    }

    fun setStemGains(gains: StemGains) {
        _state.update { it.copy(stemGains = gains.coerced()) }
        broadcastState()
    }

    fun setEntrainment(enabled: Boolean, hz: Float = _state.value.entrainmentHz, mixDb: Float = _state.value.entrainmentMixDb) {
        _state.update {
            it.copy(
                entrainmentEnabled = enabled,
                entrainmentHz = hz.coerceIn(0.5f, 40.0f),
                entrainmentMixDb = mixDb.coerceIn(-24.0f, -18.0f),
            )
        }
        broadcastState()
    }

    fun setMoodPilotEnabled(enabled: Boolean) {
        _state.update { it.copy(moodPilotEnabled = enabled) }
        broadcastState()
    }

    fun setTargetFeel(feel: UniqueFeelTarget) {
        _state.update {
            it.copy(
                targetFeel = feel,
                entrainmentHz = feel.defaultHz.coerceIn(0.5f, 40.0f),
            )
        }
        broadcastState()
    }

    fun applyIsoSteeringDirective(
        preset: SynthPreset,
        entrainmentHz: Float,
        entrainmentMixDb: Float,
        stemGains: StemGains? = null,
    ) {
        _state.update { current ->
            current.copy(
                preset = preset,
                stemGains = (stemGains ?: preset.defaultStemGains).coerced(),
                entrainmentEnabled = true,
                entrainmentHz = entrainmentHz.coerceIn(0.5f, 40.0f),
                entrainmentMixDb = entrainmentMixDb.coerceIn(-24.0f, -18.0f),
            )
        }
        broadcastState()
    }

    private fun updateAudioOutputState(audioManager: AudioManager) {
        val connected = isHeadphonesConnected(audioManager)
        _state.update { it.copy(headphonesConnected = connected) }
        broadcastState()
    }

    private fun broadcastState() {
        val snapshot = _state.value
        for (proc in attachedProcessors) {
            proc.updateState(snapshot)
        }
    }

    private fun isHeadphonesConnected(audioManager: AudioManager): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }
}
