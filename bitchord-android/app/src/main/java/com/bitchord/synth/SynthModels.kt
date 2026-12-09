package com.bitchord.synth

/**
 * Real-time AI Music Synthesis feel presets matching NeuroChord's backend rubric.
 */
enum class SynthPreset(
    val displayName: String,
    val defaultStemGains: StemGains,
    val lowShelfDb: Float,
    val midPresenceDb: Float,
    val highShelfDb: Float,
    val reverbWet: Float,
    val tapeSaturation: Float,
    val stereoWidth: Float,
    val defaultEntrainmentHz: Float,
) {
    ORIGINAL(
        displayName = "Original Master",
        defaultStemGains = StemGains(1.0f, 1.0f, 1.0f, 1.0f),
        lowShelfDb = 0.0f,
        midPresenceDb = 0.0f,
        highShelfDb = 0.0f,
        reverbWet = 0.0f,
        tapeSaturation = 0.0f,
        stereoWidth = 1.0f,
        defaultEntrainmentHz = 0.0f,
    ),
    STUDIO_CLARITY(
        displayName = "Studio Clarity",
        defaultStemGains = StemGains(vocals = 1.12f, drums = 1.05f, bass = 1.04f, other = 1.10f),
        lowShelfDb = 0.8f,
        midPresenceDb = 1.5f,
        highShelfDb = 2.4f,
        reverbWet = 0.08f,
        tapeSaturation = 0.04f,
        stereoWidth = 1.12f,
        defaultEntrainmentHz = 10.0f,
    ),
    ORCHESTRAL_EPIC(
        displayName = "Orchestral Epic",
        defaultStemGains = StemGains(vocals = 0.95f, drums = 1.10f, bass = 1.20f, other = 1.35f),
        lowShelfDb = 2.5f,
        midPresenceDb = 1.0f,
        highShelfDb = 2.0f,
        reverbWet = 0.38f,
        tapeSaturation = 0.08f,
        stereoWidth = 1.35f,
        defaultEntrainmentHz = 40.0f,
    ),
    ACOUSTIC_UNPLUGGED(
        displayName = "Acoustic Unplugged",
        defaultStemGains = StemGains(vocals = 1.20f, drums = 0.65f, bass = 0.80f, other = 1.25f),
        lowShelfDb = -1.0f,
        midPresenceDb = 2.0f,
        highShelfDb = 1.0f,
        reverbWet = 0.20f,
        tapeSaturation = 0.10f,
        stereoWidth = 1.05f,
        defaultEntrainmentHz = 10.0f,
    ),
    CYBERPUNK_SYNTH(
        displayName = "Cyberpunk Synth",
        defaultStemGains = StemGains(vocals = 0.95f, drums = 1.25f, bass = 1.35f, other = 1.20f),
        lowShelfDb = 3.5f,
        midPresenceDb = 0.5f,
        highShelfDb = 3.5f,
        reverbWet = 0.22f,
        tapeSaturation = 0.28f,
        stereoWidth = 1.40f,
        defaultEntrainmentHz = 18.0f,
    ),
    LOFI_WARM_TAPE(
        displayName = "Lo-Fi Warm Tape",
        defaultStemGains = StemGains(vocals = 0.90f, drums = 0.85f, bass = 1.10f, other = 1.15f),
        lowShelfDb = 3.0f,
        midPresenceDb = -0.5f,
        highShelfDb = -4.5f,
        reverbWet = 0.28f,
        tapeSaturation = 0.55f,
        stereoWidth = 0.92f,
        defaultEntrainmentHz = 6.0f,
    ),
    DARK_MINOR_SHIFT(
        displayName = "Dark Minor Shift",
        defaultStemGains = StemGains(vocals = 1.05f, drums = 0.95f, bass = 1.30f, other = 1.15f),
        lowShelfDb = 3.5f,
        midPresenceDb = -1.0f,
        highShelfDb = -2.5f,
        reverbWet = 0.42f,
        tapeSaturation = 0.20f,
        stereoWidth = 1.20f,
        defaultEntrainmentHz = 3.0f,
    ),
    HIGH_FOCUS_BINAURAL(
        displayName = "Hyper-Flow",
        defaultStemGains = StemGains(vocals = 0.45f, drums = 0.85f, bass = 0.95f, other = 1.15f),
        lowShelfDb = 0.5f,
        midPresenceDb = -0.5f,
        highShelfDb = 0.5f,
        reverbWet = 0.12f,
        tapeSaturation = 0.0f,
        stereoWidth = 1.10f,
        defaultEntrainmentHz = 38.0f,
    );

    companion object {
        fun fromName(name: String?): SynthPreset {
            if (name.equals("Original", ignoreCase = true)) return ORIGINAL
            if (name.equals("High-Focus Binaural", ignoreCase = true)) return HIGH_FOCUS_BINAURAL
            return entries.firstOrNull {
                it.displayName.equals(name, ignoreCase = true) ||
                    it.name.equals(name, ignoreCase = true)
            } ?: ORIGINAL
        }
    }
}

data class StemGains(
    val vocals: Float = 1.0f,
    val drums: Float = 1.0f,
    val bass: Float = 1.0f,
    val other: Float = 1.0f,
) {
    fun isUnity(): Boolean =
        vocals == 1.0f && drums == 1.0f && bass == 1.0f && other == 1.0f

    fun coerced(): StemGains = StemGains(
        vocals = vocals.coerceIn(0.0f, 2.0f),
        drums = drums.coerceIn(0.0f, 2.0f),
        bass = bass.coerceIn(0.0f, 2.0f),
        other = other.coerceIn(0.0f, 2.0f),
    )
}

enum class UniqueFeelTarget(
    val displayName: String,
    val subtitle: String,
    val defaultHz: Float,
    val preferredPreset: SynthPreset,
) {
    LUCID_NOSTALGIA("Lucid Nostalgia", "Theta 6 Hz • Warm Reverie", 6.0f, SynthPreset.LOFI_WARM_TAPE),
    COSMIC_AWE("Cosmic Awe", "Gamma 40 Hz • Expansive Scale", 40.0f, SynthPreset.ORCHESTRAL_EPIC),
    TWILIGHT_FOCUS("Twilight Focus", "Alpha-Theta 8.5 Hz • Deep Flow", 8.5f, SynthPreset.HIGH_FOCUS_BINAURAL),
    ELECTRIC_CATHARSIS("Electric Catharsis", "Beta 18 Hz • High Contrast", 18.0f, SynthPreset.CYBERPUNK_SYNTH),
    HYPER_FLOW("Hyper-Flow", "Gamma 38 Hz • Precision Drive", 38.0f, SynthPreset.HIGH_FOCUS_BINAURAL),
    SURPRISE_ME("Surprise Me", "Autonomous Iso-Principle", 10.0f, SynthPreset.ORIGINAL),
}

enum class EntrainmentOutputMode {
    BINAURAL,
    ISOCHRONIC,
}

data class SynthEngineState(
    val preset: SynthPreset = SynthPreset.ORIGINAL,
    val stemGains: StemGains = StemGains(),
    val entrainmentEnabled: Boolean = false,
    val entrainmentHz: Float = 10.0f,
    val entrainmentMixDb: Float = -21.0f,
    val headphonesConnected: Boolean = true,
    val moodPilotEnabled: Boolean = false,
    val targetFeel: UniqueFeelTarget = UniqueFeelTarget.LUCID_NOSTALGIA,
    val qnnNpuActive: Boolean = false,
    val qnnBackendLabel: String = "DSP 4-Band Fallback",
) {
    val entrainmentMode: EntrainmentOutputMode
        get() = if (headphonesConnected) EntrainmentOutputMode.BINAURAL else EntrainmentOutputMode.ISOCHRONIC

    val isProcessingActive: Boolean
        get() = preset != SynthPreset.ORIGINAL || !stemGains.isUnity() || entrainmentEnabled
}
