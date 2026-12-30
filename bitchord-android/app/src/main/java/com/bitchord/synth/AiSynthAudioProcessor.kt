package com.bitchord.synth

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.bitchord.synth.entrainment.BrainwaveEntrainmentGenerator
import com.music.bitchord.playback.audio.AudioBlock
import com.music.bitchord.playback.audio.FloatAudioProcessor
import com.neurochord.audio.AudiophileDspConfig
import com.neurochord.audio.AudiophileDspEngine
import com.neurochord.audio.FftSpectrumFrame
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.tanh

/**
 * NeuroChord Media3 [BaseAudioProcessor] and BitChord [FloatAudioProcessor] stage.
 *
 * Performs real-time stereo PCM synthesis on-device:
 * 1. 4-stem gain scaling via [QnnStemEngine] (Snapdragon Hexagon NPU QNN with DSP fallback).
 * 2. Preset tone-shaping (low/high shelf EQ, analog tape soft-clip saturation, mid-side stereo
 *    width, and lightweight stereo Schroeder comb reverb).
 * 3. Brainwave entrainment mixing via [BrainwaveEntrainmentGenerator] (binaural on headphones,
 *    isochronic on phone speakers, strictly within -24 dB to -18 dB).
 *
 * Self-bypasses with zero sample mutation when [isEngaged] is false so BitChord's bit-exact
 * audio path remains untouched when AI Synth and Entrainment are both off.
 */
@UnstableApi
class AiSynthAudioProcessor(
    private val stemEngine: QnnStemEngine = QnnStemEngine(),
    val entrainment: BrainwaveEntrainmentGenerator = BrainwaveEntrainmentGenerator(),
    val audiophileEngine: AudiophileDspEngine = AudiophileDspEngine(),
) : BaseAudioProcessor(), FloatAudioProcessor {

    @Volatile
    private var state: SynthEngineState = SynthEngineState()

    val fftSpectrumFlow: StateFlow<FftSpectrumFrame>
        get() = audiophileEngine.fftSpectrum

    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2

    // Lightweight shelf & stereo reverb state
    private var lowLpL = 0f
    private var lowLpR = 0f
    private var highLpL = 0f
    private var highLpR = 0f
    private var lowAlpha = 0.04f
    private var highAlpha = 0.45f

    private var reverbBufL = FloatArray(2048)
    private var reverbBufR = FloatArray(2311)
    private var revPosL = 0
    private var revPosR = 0

    // Scratch buffer for Media3 BaseAudioProcessor ByteBuffer path
    private var scratchFloat = FloatArray(0)

    val isEngaged: Boolean
        get() = !audiophileEngine.currentConfig().bitPerfectDirect &&
            (state.isProcessingActive || audiophileEngine.currentConfig().isAnyStageActive)

    /**
     * Media3 zero-copy passthrough guarantee:
     * When Direct / Reference Mode is ON (default) OR all DSP/stem/entrainment stages are off,
     * `isActive()` returns `false` so Media3 bypasses this processor completely with zero copy,
     * zero headroom cut, zero Mid/Side crossover, and zero re-dithering.
     */
    override fun isActive(): Boolean = super.isActive() && isEngaged

    fun updateState(newState: SynthEngineState) {
        state = newState
        entrainment.enabled = newState.entrainmentEnabled
        entrainment.targetFrequencyHz = newState.entrainmentHz
        entrainment.mixDb = newState.entrainmentMixDb
        entrainment.mode = newState.entrainmentMode
    }

    fun updateAudiophileConfig(config: AudiophileDspConfig) {
        audiophileEngine.updateConfig(config)
    }

    fun currentState(): SynthEngineState = state

    // ------------------------------------------------------------------
    // BitChord FloatAudioProcessor (zero-copy DspChain integration)
    // ------------------------------------------------------------------

    override fun configure(sampleRate: Int, channelCount: Int) {
        this.sampleRate = sampleRate.coerceAtLeast(8_000)
        this.channelCount = channelCount.coerceAtLeast(1)
        val sr = this.sampleRate.toDouble()
        lowAlpha = (1.0 - exp(-2.0 * PI * 240.0 / sr)).toFloat()
        highAlpha = (1.0 - exp(-2.0 * PI * 4200.0 / sr)).toFloat()
        stemEngine.configure(this.sampleRate)
        entrainment.configure(this.sampleRate)
        audiophileEngine.configure(this.sampleRate)
        clearFilterStates()
    }

    override fun process(block: AudioBlock) {
        if (block.frameCount <= 0) return
        val current = state
        val audioCfg = audiophileEngine.currentConfig()
        if (audioCfg.bitPerfectDirect || (!current.isProcessingActive && !audioCfg.isAnyStageActive)) {
            if (block.channelCount == 2) {
                // Read-only FFT tap in Reference/Direct mode (zero sample mutation)
                audiophileEngine.processStereoInPlace(block.samples, block.frameCount)
            }
            return
        }
        processFloatInterleaved(block.samples, block.frameCount, block.channelCount, current)
    }

    // ------------------------------------------------------------------
    // Media3 BaseAudioProcessor (PCM16 / PCM_FLOAT standalone support)
    // ------------------------------------------------------------------

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        val current = state

        if (!current.isProcessingActive) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val sampleCount = remaining / 2
                val frameCount = sampleCount / ch
                ensureScratch(sampleCount)
                for (i in 0 until sampleCount) {
                    scratchFloat[i] = inputBuffer.short / 32768.0f
                }
                processFloatInterleaved(scratchFloat, frameCount, ch, current)
                for (i in 0 until sampleCount) {
                    out.putShort(audiophileEngine.floatToPcm16(scratchFloat[i]))
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val sampleCount = remaining / 4
                val frameCount = sampleCount / ch
                ensureScratch(sampleCount)
                for (i in 0 until sampleCount) {
                    scratchFloat[i] = inputBuffer.float
                }
                processFloatInterleaved(scratchFloat, frameCount, ch, current)
                for (i in 0 until sampleCount) {
                    out.putFloat(scratchFloat[i].coerceIn(-1.0f, 1.0f))
                }
            }
            else -> out.put(inputBuffer)
        }
        out.flip()
    }

    override fun onFlush() {
        clearFilterStates()
    }

    override fun onReset() {
        clearFilterStates()
        entrainment.reset()
        stemEngine.reset()
    }

    // ------------------------------------------------------------------
    // Core Float32 Stereo Synthesis Pipeline
    // ------------------------------------------------------------------

    private fun processFloatInterleaved(
        data: FloatArray,
        frameCount: Int,
        channels: Int,
        current: SynthEngineState,
    ) {
        // 1. 4-stem gain scaling
        if (channels == 2 && !current.stemGains.isUnity()) {
            stemEngine.applyStemGainsStereo(data, frameCount, current.stemGains)
        }

        // 2. Preset tone-shaping, saturation, stereo width, and subtle room reverb
        val preset = current.preset
        if (preset != SynthPreset.ORIGINAL && channels == 2) {
            val lowBoost = dbToLinear(preset.lowShelfDb) - 1.0f
            val highBoost = dbToLinear(preset.highShelfDb) - 1.0f
            val satDrive = 1.0f + preset.tapeSaturation * 2.2f
            val satNorm = 1.0f / tanh(satDrive.toDouble()).toFloat()
            val width = preset.stereoWidth
            val wet = preset.reverbWet
            val dry = 1.0f - wet * 0.35f

            for (i in 0 until frameCount) {
                val idxL = i shl 1
                val idxR = idxL + 1
                var l = data[idxL]
                var r = data[idxR]

                // Shelf EQ
                lowLpL += lowAlpha * (l - lowLpL)
                lowLpR += lowAlpha * (r - lowLpR)
                highLpL += highAlpha * (l - highLpL)
                highLpR += highAlpha * (r - highLpR)

                l += lowLpL * lowBoost + (l - highLpL) * highBoost
                r += lowLpR * lowBoost + (r - highLpR) * highBoost

                // Analog warm tape saturation
                if (preset.tapeSaturation > 0.01f) {
                    l = tanh((l * satDrive).toDouble()).toFloat() * satNorm
                    r = tanh((r * satDrive).toDouble()).toFloat() * satNorm
                }

                // Mid/Side stereo width
                if (width != 1.0f) {
                    val mid = 0.5f * (l + r)
                    val side = 0.5f * (l - r) * width
                    l = mid + side
                    r = mid - side
                }

                // Lightweight stereo comb reverb
                if (wet > 0.01f) {
                    val dL = reverbBufL[revPosL]
                    val dR = reverbBufR[revPosR]
                    reverbBufL[revPosL] = l + dR * 0.36f
                    reverbBufR[revPosR] = r + dL * 0.36f
                    revPosL = (revPosL + 1) % reverbBufL.size
                    revPosR = (revPosR + 1) % reverbBufR.size
                    l = l * dry + dL * wet
                    r = r * dry + dR * wet
                }

                data[idxL] = l.coerceIn(-1.0f, 1.0f)
                data[idxR] = r.coerceIn(-1.0f, 1.0f)
            }
        }

        // 2b. 32-bit Float Audiophile Stage (10-Band EQ, Dual-Driver Overlay, Exciter, Atmos, Limiter, FFT)
        if (channels == 2) {
            audiophileEngine.processStereoInPlace(data, frameCount)
        }

        // 3. Brainwave entrainment modulation (binaural on headphones / isochronic on speakers)
        if (current.entrainmentEnabled) {
            entrainment.enabled = true
            entrainment.targetFrequencyHz = current.entrainmentHz
            entrainment.mixDb = current.entrainmentMixDb
            entrainment.mode = current.entrainmentMode
            entrainment.processInPlace(data, frameCount, channels)
        }
    }

    private fun ensureScratch(size: Int) {
        if (scratchFloat.size < size) {
            scratchFloat = FloatArray(size)
        }
    }

    private fun clearFilterStates() {
        lowLpL = 0f
        lowLpR = 0f
        highLpL = 0f
        highLpR = 0f
        reverbBufL.fill(0f)
        reverbBufR.fill(0f)
        revPosL = 0
        revPosR = 0
    }

    companion object {
        private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
    }
}
