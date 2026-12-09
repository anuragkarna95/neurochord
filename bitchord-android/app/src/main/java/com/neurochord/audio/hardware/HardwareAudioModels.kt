package com.neurochord.audio.hardware

import androidx.compose.runtime.Immutable
import com.neurochord.audio.FilterType
import com.neurochord.audio.ParametricBand

@Immutable
enum class HardwareOutputType(val label: String) {
    USB_DAC("USB-C DAC"),
    WIRED_HEADSET("Wired 3.5mm"),
    BLUETOOTH_A2DP("Bluetooth"),
    BUILTIN_SPEAKER("Phone Speaker"),
}

@Immutable
enum class CastorSwitchPosition(val code: String, val description: String) {
    UDDD("UDDD", "Sub-Bass Lift (+1)"),
    UUDD("UUDD", "Deep Bass & Balanced Mids (+2)"),
    DDUD("DDUD", "Vocal & Treble Clarity"),
    UUUU("UUUU", "Full-Range V-Shape Boost"),
}

@Immutable
enum class CastorVariant(val displayName: String) {
    HARMAN_SILVER("Harman Silver"),
    IMPROVED_BASS_BLACK("Improved Bass Black"),
}

@Immutable
enum class IemModel(val displayName: String, val recommendedHeadroomDb: Float) {
    NONE("Generic / Unbound", -1.5f),
    KZ_CASTOR_PRO("KZ Castor Pro (Dual 10mm DD)", -2.2f),
    MOONDROP_CHU_2("Moondrop Chu II", -1.8f),
    SONY_WH1000XM5("Sony WH-1000XM5", -2.0f),
    AIRPODS_PRO_2("Apple AirPods Pro 2", -1.5f),
    SENNHEISER_HD650("Sennheiser HD 650", -2.5f),
}

@Immutable
data class RecognizedUsbDac(
    val displayName: String,
    val chipsetLabel: String,
    val maxSampleRateHz: Int,
    val maxBitDepth: Int,
    val defaultHeadroomDb: Float,
    val defaultIem: IemModel = IemModel.KZ_CASTOR_PRO,
)

@Immutable
data class HardwareProfile(
    val deviceKey: String = "builtin_speaker",
    val dacName: String = "Phone Speaker",
    val chipsetLabel: String = "Internal",
    val vendorId: Int? = null,
    val productId: Int? = null,
    val outputType: HardwareOutputType = HardwareOutputType.BUILTIN_SPEAKER,
    val sampleRateHz: Int = 48_000,
    val bitDepth: Int = 24,
    val bitPerfectDirect: Boolean = false,
    val mixerBypassActive: Boolean = false,
    val iemModel: IemModel = IemModel.NONE,
    val castorVariant: CastorVariant = CastorVariant.IMPROVED_BASS_BLACK,
    val castorSwitch: CastorSwitchPosition = CastorSwitchPosition.UUDD,
    val preAmpHeadroomDb: Float = -1.5f,
    val stereoWidthCalibration: Float = 1.0f,
) {
    /** Compact label for the Now Playing Live Hardware Pill. */
    fun pillLabel(): String {
        val srKhz = if (sampleRateHz >= 1000) "${sampleRateHz / 1000}kHz" else "${sampleRateHz}Hz"
        val iemTag = when (iemModel) {
            IemModel.KZ_CASTOR_PRO -> " • Castor Pro [${castorSwitch.code}]"
            IemModel.NONE -> ""
            else -> " • ${iemModel.displayName}"
        }
        return when (outputType) {
            HardwareOutputType.USB_DAC -> "$dacName • ${bitDepth}-bit/$srKhz$iemTag"
            HardwareOutputType.WIRED_HEADSET -> "Wired Audio$iemTag"
            HardwareOutputType.BLUETOOTH_A2DP -> "$dacName$iemTag"
            HardwareOutputType.BUILTIN_SPEAKER -> "Speaker • Isochronic Safe"
        }
    }
}

/**
 * Dual-Driver Crossover-Aware Acoustic Optimizer for **KZ Castor Pro (Dual 10mm Dynamic Driver)**.
 *
 * Splits compensation across the two physical 10mm acoustic chambers:
 * 1. Dedicated 10mm Bass Driver (20–250 Hz): 22 Hz high-pass rumble filter + linear sub-bass shelf
 *    calibrated to the physical DIP switch (`UDDD`, `UUDD`, `DDUD`, `UUUU`) and variant.
 * 2. Crossover & Lower-Mid Fill (300 Hz–1 kHz): +1.0 to +1.8 dB warmth fill countering the
 *    Castor Pro's natural lower-mid scoop so vocals stay lush and organic.
 * 3. 10mm Mid-High Driver (2.5 kHz & 8–10 kHz): narrow-Q smoothing for micro-detail without sibilance.
 */
object KzCastorProOptimizer {

    fun buildDualDriverOverlay(
        variant: CastorVariant,
        switchPos: CastorSwitchPosition,
    ): List<ParametricBand> {
        val isBlackBass = variant == CastorVariant.IMPROVED_BASS_BLACK
        val subShelfDb = when (switchPos) {
            CastorSwitchPosition.UDDD -> if (isBlackBass) 0.6f else 1.8f
            CastorSwitchPosition.UUDD -> if (isBlackBass) -0.4f else 1.2f
            CastorSwitchPosition.DDUD -> if (isBlackBass) 1.5f else 2.4f
            CastorSwitchPosition.UUUU -> if (isBlackBass) -0.8f else 0.5f
        }
        val lowerMidFillDb = when (switchPos) {
            CastorSwitchPosition.UDDD -> 1.4f
            CastorSwitchPosition.UUDD -> 1.7f
            CastorSwitchPosition.DDUD -> 1.1f
            CastorSwitchPosition.UUUU -> 1.8f
        }
        val upperMidTrimDb = when (switchPos) {
            CastorSwitchPosition.DDUD, CastorSwitchPosition.UUUU -> -1.6f
            else -> -1.1f
        }
        val trebleSmoothingDb = if (isBlackBass) -1.2f else -1.5f

        return listOf(
            // 1. Clean sub-22 Hz rumble filter to maximize 10mm bass driver excursion headroom
            ParametricBand(freqHz = 22f, gainDb = 0f, q = 0.707f, type = FilterType.HIGH_PASS),
            // 2. Dedicated 10mm Bass Driver linear sub-bass shelf (20–250 Hz)
            ParametricBand(freqHz = 95f, gainDb = subShelfDb, q = 0.75f, type = FilterType.LOW_SHELF),
            // 3. Crossover & Lower-Mid Fill (300 Hz–1 kHz) countering Castor Pro dip
            ParametricBand(freqHz = 520f, gainDb = lowerMidFillDb, q = 1.1f, type = FilterType.PEAKING),
            // 4. 10mm Mid-High Driver 2.5 kHz pinna-gain precision smoothing
            ParametricBand(freqHz = 2500f, gainDb = upperMidTrimDb, q = 2.6f, type = FilterType.PEAKING),
            // 5. 8.8 kHz anti-sibilance narrow-Q dip preserving airy 12 kHz micro-detail
            ParametricBand(freqHz = 8800f, gainDb = trebleSmoothingDb, q = 3.2f, type = FilterType.PEAKING),
            // 6. Gentle 13.5 kHz air shelf for open IEM soundstage
            ParametricBand(freqHz = 13500f, gainDb = 1.0f, q = 0.8f, type = FilterType.HIGH_SHELF),
        )
    }
}
