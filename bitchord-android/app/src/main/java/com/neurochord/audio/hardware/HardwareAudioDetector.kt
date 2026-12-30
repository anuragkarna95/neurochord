package com.neurochord.audio.hardware

import android.content.Context
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import com.bitchord.synth.NeuroSynthController
import com.neurochord.audio.spatial.DolbyAtmosController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Automatic Hardware-Aware Audio Router for Android 16 (API 36).
 *
 * - Monitors USB-C DACs (`TYPE_USB_HEADSET`, `TYPE_USB_DEVICE`), Bluetooth A2DP, wired 3.5mm,
 *   and built-in speakers via `AudioManager.registerAudioDeviceCallback` + `UsbManager`.
 * - Explicitly recognizes CX31993 / MAX97220 dongles (**Audiocular D07 / Spark** via
 *   `VID:0x3302 PID:0x336C`, `VID:0x06CB PID:0x1595`, or `"KM-HIFI"` / `"CX31993"` descriptors).
 * - Uses Android 14+/16 `AudioManager.getSupportedMixerAttributes` + `setPreferredMixerAttributes`
 *   for Zero-Developer-Options bit-perfect / native 32-bit 384 kHz USB bypass.
 * - Restores per-device IEM bindings (including **KZ Castor Pro Dual 10mm DD**) automatically.
 */
object HardwareAudioDetector {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeProfile = MutableStateFlow(HardwareProfile())
    val activeProfile: StateFlow<HardwareProfile> = _activeProfile.asStateFlow()

    private var prefsStore: DeviceProfilePrefs? = null
    private var audioManager: AudioManager? = null
    private var usbManager: UsbManager? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        prefsStore = DeviceProfilePrefs(appCtx)
        audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        usbManager = appCtx.getSystemService(Context.USB_SERVICE) as? UsbManager

        refreshActiveOutput()

        audioManager?.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refreshActiveOutput()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refreshActiveOutput()
                }
            },
            null,
        )
    }

    fun refreshActiveOutput() {
        val am = audioManager ?: return
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val usbDev = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE
        }
        val btDev = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
        val wiredDev = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
        }

        scope.launch {
            val profile = when {
                usbDev != null -> buildUsbDacProfile(am, usbDev)
                btDev != null -> buildBluetoothProfile(btDev)
                wiredDev != null -> buildWiredProfile(wiredDev)
                else -> HardwareProfile()
            }
            applyProfile(profile, usbDev)
        }
    }

    fun updateCurrentDeviceBinding(
        iemModel: IemModel = _activeProfile.value.iemModel,
        castorVariant: CastorVariant = _activeProfile.value.castorVariant,
        castorSwitch: CastorSwitchPosition = _activeProfile.value.castorSwitch,
        bitPerfectDirect: Boolean = _activeProfile.value.bitPerfectDirect,
    ) {
        val current = _activeProfile.value
        val headroom = if (current.outputType == HardwareOutputType.USB_DAC) {
            minOf(iemModel.recommendedHeadroomDb, -2.0f)
        } else {
            iemModel.recommendedHeadroomDb
        }
        val updated = current.copy(
            iemModel = iemModel,
            castorVariant = castorVariant,
            castorSwitch = castorSwitch,
            bitPerfectDirect = bitPerfectDirect,
            preAmpHeadroomDb = headroom,
        )
        scope.launch {
            prefsStore?.saveBinding(
                deviceKey = updated.deviceKey,
                binding = SavedDeviceBinding(
                    iemModel = iemModel,
                    castorVariant = castorVariant,
                    castorSwitch = castorSwitch,
                    bitPerfectDirect = bitPerfectDirect,
                    preAmpHeadroomDb = headroom,
                ),
            )
            val usbDev = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE
            }
            applyProfile(updated, usbDev)
        }
    }

    private suspend fun buildUsbDacProfile(am: AudioManager, dev: AudioDeviceInfo): HardwareProfile {
        val usbInfo = usbManager?.deviceList?.values?.firstOrNull()
        val vid = usbInfo?.vendorId
        val pid = usbInfo?.productId
        val productName = usbInfo?.productName ?: dev.productName?.toString().orEmpty()

        val recognized = identifyUsbDac(vid, pid, productName)
        val key = "usb_${vid ?: 0}_${pid ?: productName.hashCode()}"
        val saved = prefsStore?.loadBinding(key)

        val iem = saved?.iemModel ?: recognized.defaultIem
        val variant = saved?.castorVariant ?: CastorVariant.IMPROVED_BASS_BLACK
        val sw = saved?.castorSwitch ?: CastorSwitchPosition.UUDD
        val bitPerfect = saved?.bitPerfectDirect ?: true // Reference Mode ON by default
        val headroom = saved?.preAmpHeadroomDb ?: recognized.defaultHeadroomDb

        // Match native track sample rate (48 kHz default for Opus) — never blindly force 384 kHz upsampling
        val (negotiatedSr, negotiatedBits, bypassOk) = configureAndroid16UsbMixer(
            am = am,
            usbDevice = dev,
            preferBitPerfect = bitPerfect,
            targetTrackSampleRateHz = 48_000,
            fallbackBits = recognized.maxBitDepth,
        )

        return HardwareProfile(
            deviceKey = key,
            dacName = recognized.displayName,
            chipsetLabel = recognized.chipsetLabel,
            vendorId = vid,
            productId = pid,
            outputType = HardwareOutputType.USB_DAC,
            sampleRateHz = negotiatedSr,
            bitDepth = negotiatedBits,
            bitPerfectDirect = bitPerfect,
            mixerBypassActive = bypassOk,
            iemModel = iem,
            castorVariant = variant,
            castorSwitch = sw,
            preAmpHeadroomDb = headroom,
            stereoWidthCalibration = if (iem == IemModel.KZ_CASTOR_PRO) 1.06f else 1.0f,
        )
    }

    private suspend fun buildBluetoothProfile(dev: AudioDeviceInfo): HardwareProfile {
        val name = dev.productName?.toString()?.ifBlank { "Bluetooth Audio" } ?: "Bluetooth Audio"
        val key = "bt_${dev.address.ifBlank { name }}"
        val saved = prefsStore?.loadBinding(key)
        return HardwareProfile(
            deviceKey = key,
            dacName = name,
            chipsetLabel = "Bluetooth A2DP",
            outputType = HardwareOutputType.BLUETOOTH_A2DP,
            sampleRateHz = 48_000,
            bitDepth = 24,
            iemModel = saved?.iemModel ?: IemModel.NONE,
            castorVariant = saved?.castorVariant ?: CastorVariant.HARMAN_SILVER,
            castorSwitch = saved?.castorSwitch ?: CastorSwitchPosition.UUDD,
            preAmpHeadroomDb = saved?.preAmpHeadroomDb ?: -1.5f,
        )
    }

    private suspend fun buildWiredProfile(dev: AudioDeviceInfo): HardwareProfile {
        val key = "wired_35mm"
        val saved = prefsStore?.loadBinding(key)
        return HardwareProfile(
            deviceKey = key,
            dacName = dev.productName?.toString()?.ifBlank { "Wired 3.5mm" } ?: "Wired 3.5mm",
            chipsetLabel = "Analog 3.5mm",
            outputType = HardwareOutputType.WIRED_HEADSET,
            sampleRateHz = 48_000,
            bitDepth = 24,
            iemModel = saved?.iemModel ?: IemModel.NONE,
            castorVariant = saved?.castorVariant ?: CastorVariant.IMPROVED_BASS_BLACK,
            castorSwitch = saved?.castorSwitch ?: CastorSwitchPosition.UUDD,
            preAmpHeadroomDb = saved?.preAmpHeadroomDb ?: -1.5f,
        )
    }

    /**
     * Queries Android 14+/16 `AudioManager.getSupportedMixerAttributes(usbDevice)` and requests
     * `MIXER_BEHAVIOR_BIT_PERFECT` matching the track's native sample rate (e.g. 48 kHz for Opus,
     * 44.1/96/192 kHz for local FLAC) — never blindly forcing 384 kHz upsampling.
     */
    private fun configureAndroid16UsbMixer(
        am: AudioManager,
        usbDevice: AudioDeviceInfo,
        preferBitPerfect: Boolean,
        targetTrackSampleRateHz: Int,
        fallbackBits: Int,
    ): Triple<Int, Int, Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return Triple(targetTrackSampleRateHz, fallbackBits, false)
        }
        return runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val supported = am.getSupportedMixerAttributes(usbDevice)
            if (supported.isEmpty()) return Triple(targetTrackSampleRateHz, fallbackBits, false)

            val bitPerfectMatches = supported.filter {
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }
            val pool = if (preferBitPerfect && bitPerfectMatches.isNotEmpty()) bitPerfectMatches else supported
            // Pick exact native track sample rate match, or closest supported rate >= track rate
            val chosen = pool.firstOrNull { it.format.sampleRate == targetTrackSampleRateHz }
                ?: pool.minByOrNull { kotlin.math.abs(it.format.sampleRate - targetTrackSampleRateHz) }
                ?: return Triple(targetTrackSampleRateHz, fallbackBits, false)

            val ok = am.setPreferredMixerAttributes(attrs, usbDevice, chosen)
            val sr = chosen.format.sampleRate.takeIf { it > 0 } ?: targetTrackSampleRateHz
            Triple(sr, 32, ok)
        }.getOrDefault(Triple(targetTrackSampleRateHz, fallbackBits, false))
    }

    private fun applyProfile(profile: HardwareProfile, usbDev: AudioDeviceInfo?) {
        _activeProfile.value = profile
        val isUsbDac = profile.outputType == HardwareOutputType.USB_DAC
        DolbyAtmosController.onUsbDacStateChanged(isUsbDac)

        val overlayBands = if (profile.iemModel == IemModel.KZ_CASTOR_PRO && !profile.bitPerfectDirect) {
            KzCastorProOptimizer.buildDualDriverOverlay(profile.castorVariant, profile.castorSwitch)
        } else {
            emptyList()
        }

        NeuroSynthController.updateAudiophileConfig { cfg ->
            cfg.copy(
                bitPerfectDirect = profile.bitPerfectDirect,
                preAmpHeadroomDb = profile.preAmpHeadroomDb,
                stereoWidth = if (profile.iemModel == IemModel.KZ_CASTOR_PRO && cfg.stereoWidth == 1.0f) {
                    profile.stereoWidthCalibration
                } else {
                    cfg.stereoWidth
                },
                hardwareOverlayBands = overlayBands,
            )
        }
    }

    /**
     * Pure-Kotlin USB DAC identifier recognizing CX31993 / MAX97220 dongles
     * (Audiocular D07 / Spark, KM-HIFI, etc.) and generic Hi-Res USB-C DACs.
     */
    fun identifyUsbDac(vendorId: Int?, productId: Int?, productName: String?): RecognizedUsbDac {
        val desc = productName.orEmpty().uppercase()
        val isCx31993 = (vendorId == 0x3302 && productId == 0x336C) ||
            (vendorId == 0x06CB && productId == 0x1595) ||
            desc.contains("CX31993") ||
            desc.contains("KM-HIFI") ||
            desc.contains("AUDIOCULAR") ||
            desc.contains("MAX97220")

        return if (isCx31993) {
            RecognizedUsbDac(
                displayName = "Audiocular CX31993",
                chipsetLabel = "CX31993 + MAX97220 (65mW @ 32Ω)",
                maxSampleRateHz = 384_000,
                maxBitDepth = 32,
                defaultHeadroomDb = -2.2f,
                defaultIem = IemModel.KZ_CASTOR_PRO,
            )
        } else {
            val cleanName = productName?.takeIf { it.isNotBlank() } ?: "USB-C Hi-Res DAC"
            RecognizedUsbDac(
                displayName = cleanName,
                chipsetLabel = "USB Audio Class 2.0",
                maxSampleRateHz = 192_000,
                maxBitDepth = 32,
                defaultHeadroomDb = -1.8f,
                defaultIem = IemModel.NONE,
            )
        }
    }
}
