package com.bitchord.synth.entrainment

import com.bitchord.synth.EntrainmentOutputMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Real-time stereo PCM brainwave entrainment generator mixed beneath music at -24 dB to -18 dB.
 *
 * - **Headphones (`BINAURAL`)**: Generates pure stereo sine carriers at `carrierHz` (Left) and
 *   `carrierHz + beatHz` (Right) so the superior olivary complex locks onto `beatHz` (0.5–40 Hz)
 *   with zero click artifacts and smooth phase continuity across buffers.
 * - **Phone Speakers (`ISOCHRONIC`)**: Acoustic crosstalk cancels binaural beats on speakers,
 *   so this automatically switches to gentle cosine-enveloped amplitude modulation at `beatHz`
 *   scaled cleanly to the -24 dB..-18 dB modulation depth range.
 */
class BrainwaveEntrainmentGenerator(
    private val carrierHz: Double = 200.0,
) {
    private var sampleRate: Double = 48_000.0
    private var phaseLeft: Double = 0.0
    private var phaseRight: Double = 0.0
    private var phaseIso: Double = 0.0

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var targetFrequencyHz: Float = 10.0f
        set(value) {
            field = value.coerceIn(MIN_HZ, MAX_HZ)
        }

    @Volatile
    var mixDb: Float = -21.0f
        set(value) {
            field = value.coerceIn(MIN_MIX_DB, MAX_MIX_DB)
        }

    @Volatile
    var mode: EntrainmentOutputMode = EntrainmentOutputMode.BINAURAL

    private var smoothedHz: Double = 10.0
    private var smoothedGain: Double = dbToLinear(-21.0)

    fun configure(sampleRateHz: Int) {
        if (sampleRateHz > 0) {
            sampleRate = sampleRateHz.toDouble()
        }
    }

    fun reset() {
        phaseLeft = 0.0
        phaseRight = 0.0
        phaseIso = 0.0
    }

    /**
     * Mixes brainwave entrainment into interleaved Float32 PCM samples in-place.
     * Supports stereo (2 channels) or mono (1 channel; forces isochronic if mono).
     */
    fun processInPlace(samples: FloatArray, frameCount: Int, channelCount: Int) {
        if (!enabled || frameCount <= 0 || channelCount <= 0) return

        val effectiveMode = if (channelCount < 2) EntrainmentOutputMode.ISOCHRONIC else mode
        val targetHz = targetFrequencyHz.coerceIn(MIN_HZ, MAX_HZ).toDouble()
        val targetLin = dbToLinear(mixDb.coerceIn(MIN_MIX_DB, MAX_MIX_DB).toDouble())
        val twoPiOverSr = (2.0 * PI) / sampleRate
        val slew = 0.0015 // click-free parameter smoothing

        if (effectiveMode == EntrainmentOutputMode.BINAURAL) {
            for (i in 0 until frameCount) {
                smoothedHz += (targetHz - smoothedHz) * slew
                smoothedGain += (targetLin - smoothedGain) * slew

                val incL = carrierHz * twoPiOverSr
                val incR = (carrierHz + smoothedHz) * twoPiOverSr

                val toneL = (sin(phaseLeft) * smoothedGain).toFloat()
                val toneR = (sin(phaseRight) * smoothedGain).toFloat()

                phaseLeft += incL
                if (phaseLeft >= TWO_PI) phaseLeft -= TWO_PI
                phaseRight += incR
                if (phaseRight >= TWO_PI) phaseRight -= TWO_PI

                val base = i * channelCount
                samples[base] = (samples[base] + toneL).coerceIn(-1.0f, 1.0f)
                samples[base + 1] = (samples[base + 1] + toneR).coerceIn(-1.0f, 1.0f)
            }
        } else {
            // Gentle cosine-windowed isochronic amplitude modulation for phone speakers
            for (i in 0 until frameCount) {
                smoothedHz += (targetHz - smoothedHz) * slew
                smoothedGain += (targetLin - smoothedGain) * slew

                // Depth scales smoothly between ~6.3% (-24 dB) and ~12.6% (-18 dB)
                val envelope = 0.5 * (1.0 + cos(phaseIso))
                val modGain = (1.0 - smoothedGain * (1.0 - envelope)).toFloat()

                phaseIso += smoothedHz * twoPiOverSr
                if (phaseIso >= TWO_PI) phaseIso -= TWO_PI

                val base = i * channelCount
                for (ch in 0 until channelCount) {
                    samples[base + ch] = (samples[base + ch] * modGain).coerceIn(-1.0f, 1.0f)
                }
            }
        }
    }

    companion object {
        const val MIN_HZ = 0.5f
        const val MAX_HZ = 40.0f
        const val MIN_MIX_DB = -24.0f
        const val MAX_MIX_DB = -18.0f
        private const val TWO_PI = 2.0 * PI

        fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)
    }
}
