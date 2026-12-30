package com.neurochord.audio

import androidx.compose.runtime.Immutable

@Immutable
enum class VirtualAtmosMode(val displayName: String) {
    OFF("Off"),
    STUDIO("Studio"),
    CONCERT_HALL("Concert Hall"),
    INTIMATE_ROOM("Intimate Room"),
}

@Immutable
enum class FilterType {
    PEAKING,
    LOW_SHELF,
    HIGH_SHELF,
    HIGH_PASS,
}

@Immutable
data class ParametricBand(
    val freqHz: Float,
    val gainDb: Float,
    val q: Float = 1.41f,
    val type: FilterType = FilterType.PEAKING,
)

@Immutable
data class AutoEqCurve(
    val id: String,
    val name: String,
    val preampDb: Float,
    val bands10Db: List<Float>,
)

@Immutable
data class FftSpectrumFrame(
    val bands: List<Float> = List(32) { 0f },
    val peakEnergy: Float = 0f,
    val timestampMs: Long = 0L,
)

@Immutable
data class AudiophileDspConfig(
    val bitPerfectDirect: Boolean = true, // Reference Bypass ON by default for bit-exact passthrough
    val harmonicExciterAmount: Float = 0.0f,
    val clarityEnhancerDb: Float = 0.0f,
    val analogTapeWarmth: Float = 0.0f,
    val subBassPunchDb: Float = 0.0f,
    val stereoWidth: Float = 1.0f,
    val reverbWet: Float = 0.0f,
    val pitchShiftSemitones: Float = 0.0f,
    val tempoRatio: Float = 1.0f,
    val preAmpHeadroomDb: Float = -1.5f,
    val replayGainDb: Float = 0.0f,
    val truePeakCeilingDb: Float = -0.3f,
    val tpdfDitherEnabled: Boolean = true,
    val virtualAtmosMode: VirtualAtmosMode = VirtualAtmosMode.OFF,
    val eqEnabled: Boolean = false,
    val eq10GainsDb: List<Float> = List(10) { 0.0f },
    val autoEqProfileId: String = "flat_reference",
    val hardwareOverlayBands: List<ParametricBand> = emptyList(),
) {
    val isAnyStageActive: Boolean
        get() {
            if (bitPerfectDirect) return false
            return eqEnabled ||
                harmonicExciterAmount > 0.01f ||
                clarityEnhancerDb != 0.0f ||
                analogTapeWarmth > 0.01f ||
                subBassPunchDb != 0.0f ||
                stereoWidth != 1.0f ||
                reverbWet > 0.01f ||
                replayGainDb != 0.0f ||
                virtualAtmosMode != VirtualAtmosMode.OFF ||
                hardwareOverlayBands.isNotEmpty()
        }

    companion object {
        val EQ_10_FREQS_HZ: FloatArray = floatArrayOf(
            31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f,
        )
    }
}
