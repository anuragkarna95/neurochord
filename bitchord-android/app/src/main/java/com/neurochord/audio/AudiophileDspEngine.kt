package com.neurochord.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * 32-bit floating-point Audiophile DSP pipeline with:
 * - Zero-pop per-buffer parameter ramping
 * - 10-Band Biquad Parametric EQ + Hardware Dual-Driver Crossover Overlay (e.g. KZ Castor Pro)
 * - Harmonic Exciter & Clarity Enhancer (upper-harmonic air restoration for Opus/AAC)
 * - Analog Tape Warmth waveshaper, Sub-Bass Punch, Stereo Width, Schroeder/Freeverb Reverb
 * - 3D Virtual Atmos HRTF binaural spatializer + early-reflection height virtualizer
 * - Smooth True-Peak Limiter (-0.3 dBFS) + TPDF Dithering helper for PCM16 export
 * - Lock-free, 60fps-throttled 32-band FFT magnitude publisher for `FadedGlassEqualizer`
 */
class AudiophileDspEngine {

    private var sampleRate: Int = 48_000
    private var config: AudiophileDspConfig = AudiophileDspConfig()

    // 10-band EQ biquads + up to 6 hardware dual-driver crossover overlay biquads
    private val eqBiquads = Array(10) { StereoBiquad() }
    private val hwBiquads = Array(6) { StereoBiquad() }
    private var activeHwCount: Int = 0
    private val subPunchBiquad = StereoBiquad()
    private val clarityBiquad = StereoBiquad()

    // Exciter high-pass filter state
    private var excLpL = 0f
    private var excLpR = 0f
    private var excAlpha = 0.35f

    // 4-comb Schroeder/Freeverb stereo reverb + 3D Virtual Atmos early reflections
    private val combL1 = FloatArray(1557)
    private val combR1 = FloatArray(1617)
    private val combL2 = FloatArray(1116)
    private val combR2 = FloatArray(1188)
    private var pL1 = 0
    private var pR1 = 0
    private var pL2 = 0
    private var pR2 = 0

    // HRTF / ITD crossfeed delay line for 3D Virtual Atmos (max ~1.2 ms at 48 kHz = 64 samples)
    private val hrtfDelayL = FloatArray(96)
    private val hrtfDelayR = FloatArray(96)
    private var hrtfPos = 0

    // Smoothed per-sample parameters (eliminates zipper noise)
    private var curPreGain = 1.0f
    private var curWidth = 1.0f
    private var curReverbWet = 0.0f
    private var limiterEnv = 1.0f

    // Lock-free 60fps-throttled 256-point Radix-2 FFT tap
    private val fftSize = 256
    private val fftRing = FloatArray(fftSize)
    private var fftWriteIdx = 0
    private val fftRe = FloatArray(fftSize)
    private val fftIm = FloatArray(fftSize)
    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val smoothedBands = FloatArray(32)
    private var lastFftPublishNs = 0L

    private val _fftSpectrum = MutableStateFlow(FftSpectrumFrame())
    val fftSpectrum: StateFlow<FftSpectrumFrame> = _fftSpectrum.asStateFlow()

    // TPDF dither RNG (audio-thread local)
    private val ditherRng = Random(0x5EED_CAFE)

    fun configure(sampleRateHz: Int) {
        sampleRate = sampleRateHz.coerceAtLeast(8_000)
        excAlpha = (1.0 - exp(-2.0 * PI * 3600.0 / sampleRate.toDouble())).toFloat()
        rebuildCoefficients()
        reset()
    }

    fun updateConfig(newConfig: AudiophileDspConfig) {
        config = newConfig
        rebuildCoefficients()
    }

    fun currentConfig(): AudiophileDspConfig = config

    fun reset() {
        eqBiquads.forEach { it.reset() }
        hwBiquads.forEach { it.reset() }
        subPunchBiquad.reset()
        clarityBiquad.reset()
        excLpL = 0f
        excLpR = 0f
        combL1.fill(0f)
        combR1.fill(0f)
        combL2.fill(0f)
        combR2.fill(0f)
        hrtfDelayL.fill(0f)
        hrtfDelayR.fill(0f)
        pL1 = 0
        pR1 = 0
        pL2 = 0
        pR2 = 0
        hrtfPos = 0
        limiterEnv = 1.0f
        fftRing.fill(0f)
        fftWriteIdx = 0
    }

    /**
     * Runs the 32-bit float audiophile chain in-place on interleaved stereo PCM.
     * Always taps the lock-free 60fps FFT visualizer even in Bit-Perfect Direct mode
     * (read-only tap, zero sample mutation in Direct mode).
     */
    fun processStereoInPlace(samples: FloatArray, frameCount: Int) {
        if (frameCount <= 0) return
        val cfg = config

        if (cfg.bitPerfectDirect || !cfg.isAnyStageActive) {
            tapFft(samples, frameCount)
            return
        }

        val targetPreGain = dbToLinear(cfg.preAmpHeadroomDb + cfg.replayGainDb)
        val targetWidth = cfg.stereoWidth.coerceIn(0.5f, 2.0f)
        val targetWet = cfg.reverbWet.coerceIn(0.0f, 0.85f)
        val excAmount = cfg.harmonicExciterAmount.coerceIn(0.0f, 1.0f)
        val tapeAmount = cfg.analogTapeWarmth.coerceIn(0.0f, 1.0f)
        val satDrive = 1.0f + tapeAmount * 2.4f
        val satNorm = if (tapeAmount > 0.01f) 1.0f / tanh(satDrive.toDouble()).toFloat() else 1.0f
        val ceiling = dbToLinear(cfg.truePeakCeilingDb.coerceIn(-3.0f, -0.1f))
        val eqOn = cfg.eqEnabled
        val hwCount = activeHwCount
        val subOn = abs(cfg.subBassPunchDb) > 0.05f
        val clarityOn = abs(cfg.clarityEnhancerDb) > 0.05f
        val atmosMode = cfg.virtualAtmosMode

        val slew = 0.002f
        val itDelaySamples = when (atmosMode) {
            VirtualAtmosMode.STUDIO -> (sampleRate * 0.00028f).toInt().coerceIn(4, 48)
            VirtualAtmosMode.CONCERT_HALL -> (sampleRate * 0.00055f).toInt().coerceIn(8, 64)
            VirtualAtmosMode.INTIMATE_ROOM -> (sampleRate * 0.00018f).toInt().coerceIn(2, 32)
            VirtualAtmosMode.OFF -> 0
        }
        val atmosReflectWet = when (atmosMode) {
            VirtualAtmosMode.STUDIO -> 0.14f
            VirtualAtmosMode.CONCERT_HALL -> 0.28f
            VirtualAtmosMode.INTIMATE_ROOM -> 0.10f
            VirtualAtmosMode.OFF -> 0.0f
        }

        for (i in 0 until frameCount) {
            curPreGain += (targetPreGain - curPreGain) * slew
            curWidth += (targetWidth - curWidth) * slew
            curReverbWet += (targetWet - curReverbWet) * slew

            val idxL = i shl 1
            val idxR = idxL + 1
            var l = samples[idxL] * curPreGain
            var r = samples[idxR] * curPreGain

            // 1. 10-Band Parametric EQ
            if (eqOn) {
                for (b in 0 until 10) {
                    val bq = eqBiquads[b]
                    if (bq.active) {
                        l = bq.processL(l)
                        r = bq.processR(r)
                    }
                }
            }

            // 2. Hardware Dual-Driver Crossover Overlay (e.g. KZ Castor Pro)
            for (h in 0 until hwCount) {
                val bq = hwBiquads[h]
                if (bq.active) {
                    l = bq.processL(l)
                    r = bq.processR(r)
                }
            }

            // 3. Sub-Bass Punch & Clarity Enhancer
            if (subOn) {
                l = subPunchBiquad.processL(l)
                r = subPunchBiquad.processR(r)
            }
            if (clarityOn) {
                l = clarityBiquad.processL(l)
                r = clarityBiquad.processR(r)
            }

            // 4. Harmonic Exciter (even/odd harmonic air synthesis on >3.6 kHz band)
            if (excAmount > 0.01f) {
                excLpL += excAlpha * (l - excLpL)
                excLpR += excAlpha * (r - excLpR)
                val hiL = l - excLpL
                val hiR = r - excLpR
                val harmL = tanh((hiL * 2.5f).toDouble()).toFloat() - hiL * 0.5f
                val harmR = tanh((hiR * 2.5f).toDouble()).toFloat() - hiR * 0.5f
                l += harmL * excAmount * 0.35f
                r += harmR * excAmount * 0.35f
            }

            // 5. Analog Tape Warmth Waveshaper
            if (tapeAmount > 0.01f) {
                l = tanh((l * satDrive).toDouble()).toFloat() * satNorm
                r = tanh((r * satDrive).toDouble()).toFloat() * satNorm
            }

            // 6. Mid/Side Stereo Width Expander
            if (abs(curWidth - 1.0f) > 0.005f) {
                val mid = 0.5f * (l + r)
                val side = 0.5f * (l - r) * curWidth
                l = mid + side
                r = mid - side
            }

            // 7. 3D Virtual Atmos (HRTF interaural delay crossfeed + height reflections)
            if (atmosMode != VirtualAtmosMode.OFF) {
                val readIdx = (hrtfPos - itDelaySamples + hrtfDelayL.size) % hrtfDelayL.size
                val delayedL = hrtfDelayL[readIdx]
                val delayedR = hrtfDelayR[readIdx]
                hrtfDelayL[hrtfPos] = l
                hrtfDelayR[hrtfPos] = r
                hrtfPos = (hrtfPos + 1) % hrtfDelayL.size

                // Subtle opposing-ear HRTF pinna/ITD crossfeed + widened side spatial cues
                val sideDiff = (l - r) * 0.18f
                l = l * (1.0f - atmosReflectWet * 0.25f) + delayedR * (atmosReflectWet * 0.45f) + sideDiff
                r = r * (1.0f - atmosReflectWet * 0.25f) + delayedL * (atmosReflectWet * 0.45f) - sideDiff
            }

            // 8. Dual-Comb Schroeder/Freeverb Room Reverb (also feeds Atmos early reflections)
            val effectiveWet = (curReverbWet + atmosReflectWet * 0.45f).coerceAtMost(0.85f)
            if (effectiveWet > 0.01f) {
                val c1L = combL1[pL1]
                val c1R = combR1[pR1]
                val c2L = combL2[pL2]
                val c2R = combR2[pR2]

                combL1[pL1] = l + c1R * 0.42f
                combR1[pR1] = r + c1L * 0.42f
                combL2[pL2] = l + c2L * 0.34f
                combR2[pR2] = r + c2R * 0.34f

                pL1 = (pL1 + 1) % combL1.size
                pR1 = (pR1 + 1) % combR1.size
                pL2 = (pL2 + 1) % combL2.size
                pR2 = (pR2 + 1) % combR2.size

                val revL = 0.5f * (c1L + c2L)
                val revR = 0.5f * (c1R + c2R)
                val dry = 1.0f - effectiveWet * 0.30f
                l = l * dry + revL * effectiveWet
                r = r * dry + revR * effectiveWet
            }

            // 9. True-Peak Limiter with smooth attack/release envelope
            val peak = maxOf(abs(l), abs(r))
            val desiredGain = if (peak > ceiling) ceiling / peak else 1.0f
            val envCoeff = if (desiredGain < limiterEnv) 0.25f else 0.0008f
            limiterEnv += (desiredGain - limiterEnv) * envCoeff
            l *= limiterEnv
            r *= limiterEnv

            samples[idxL] = l.coerceIn(-1.0f, 1.0f)
            samples[idxR] = r.coerceIn(-1.0f, 1.0f)
        }

        tapFft(samples, frameCount)
    }

    /**
     * Converts a 32-bit float sample in `[-1.0, 1.0]` to 16-bit PCM with optional TPDF dithering
     * (triangular probability density function noise at ±1 LSB to eliminate quantization distortion).
     */
    fun floatToPcm16(sample: Float): Short {
        val scaled = sample.coerceIn(-1.0f, 1.0f) * 32767.0f
        val dithered = if (config.tpdfDitherEnabled && !config.bitPerfectDirect) {
            val r1 = ditherRng.nextFloat() - 0.5f
            val r2 = ditherRng.nextFloat() - 0.5f
            scaled + (r1 + r2)
        } else {
            scaled
        }
        return dithered.coerceIn(-32768.0f, 32767.0f).toInt().toShort()
    }

    private fun tapFft(samples: FloatArray, frameCount: Int) {
        for (i in 0 until frameCount) {
            val idxL = i shl 1
            val mono = 0.5f * (samples[idxL] + samples[idxL + 1])
            fftRing[fftWriteIdx] = mono
            fftWriteIdx = (fftWriteIdx + 1) % fftSize
        }

        val nowNs = System.nanoTime()
        // Throttle UI spectrum emissions to ~60fps (16.6 ms)
        if (nowNs - lastFftPublishNs < 16_000_000L && lastFftPublishNs != 0L) return
        lastFftPublishNs = nowNs

        // Copy ring in chronological order with Hann window
        for (i in 0 until fftSize) {
            val src = (fftWriteIdx + i) % fftSize
            fftRe[i] = fftRing[src] * hannWindow[i]
            fftIm[i] = 0f
        }
        radix2Fft(fftRe, fftIm)

        // Aggregate 128 positive frequency bins into 32 logarithmically spaced bands
        var peak = 0f
        val outList = ArrayList<Float>(32)
        val half = fftSize / 2
        for (band in 0 until 32) {
            val startBin = ((band.toFloat() / 32f).pow(1.6f) * (half - 2)).toInt().coerceIn(1, half - 1)
            val endBin = (((band + 1).toFloat() / 32f).pow(1.6f) * (half - 1)).toInt()
                .coerceIn(startBin + 1, half)
            var sum = 0f
            for (k in startBin until endBin) {
                val mag = sqrt(fftRe[k] * fftRe[k] + fftIm[k] * fftIm[k]) / (fftSize * 0.25f)
                sum += mag
            }
            val avg = sum / (endBin - startBin).coerceAtLeast(1)
            // Log-compressed visual scaling in [0, 1]
            val norm = (ln(1.0 + avg * 14.0) / ln(15.0)).toFloat().coerceIn(0f, 1f)
            // Damped spring-like smoothing
            val smooth = smoothedBands[band] * 0.65f + norm * 0.35f
            smoothedBands[band] = smooth
            if (smooth > peak) peak = smooth
            outList.add(smooth)
        }

        _fftSpectrum.value = FftSpectrumFrame(
            bands = outList,
            peakEnergy = peak,
            timestampMs = nowNs / 1_000_000L,
        )
    }

    private fun rebuildCoefficients() {
        val sr = sampleRate.toDouble()
        val cfg = config
        val gains = cfg.eq10GainsDb
        for (i in 0 until 10) {
            val g = gains.getOrElse(i) { 0f }
            eqBiquads[i].setPeaking(sr, AudiophileDspConfig.EQ_10_FREQS_HZ[i].toDouble(), 1.41, g.toDouble())
        }
        val overlay = cfg.hardwareOverlayBands
        activeHwCount = minOf(overlay.size, hwBiquads.size)
        for (i in 0 until activeHwCount) {
            val b = overlay[i]
            when (b.type) {
                FilterType.PEAKING -> hwBiquads[i].setPeaking(sr, b.freqHz.toDouble(), b.q.toDouble(), b.gainDb.toDouble())
                FilterType.LOW_SHELF -> hwBiquads[i].setLowShelf(sr, b.freqHz.toDouble(), b.q.toDouble(), b.gainDb.toDouble())
                FilterType.HIGH_SHELF -> hwBiquads[i].setHighShelf(sr, b.freqHz.toDouble(), b.q.toDouble(), b.gainDb.toDouble())
                FilterType.HIGH_PASS -> hwBiquads[i].setHighPass(sr, b.freqHz.toDouble(), b.q.toDouble())
            }
        }
        subPunchBiquad.setLowShelf(sr, 60.0, 0.85, cfg.subBassPunchDb.toDouble())
        clarityBiquad.setHighShelf(sr, 6500.0, 0.707, cfg.clarityEnhancerDb.toDouble())
    }

    private class StereoBiquad {
        var active = false
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1L = 0f
        private var z2L = 0f
        private var z1R = 0f
        private var z2R = 0f

        fun reset() {
            z1L = 0f; z2L = 0f; z1R = 0f; z2R = 0f
        }

        fun setPeaking(sr: Double, freq: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.05) {
                active = false
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq.coerceIn(20.0, sr * 0.45) / sr
            val alpha = sin(w0) / (2.0 * q.coerceIn(0.3, 12.0))
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = ((-2.0 * cosW0) / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
            active = true
        }

        fun setLowShelf(sr: Double, freq: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.05) {
                active = false
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq.coerceIn(20.0, sr * 0.45) / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceIn(0.3, 4.0))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = ((a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0).toFloat()
            b1 = ((2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0).toFloat()
            b2 = ((a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0).toFloat()
            a1 = ((-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0).toFloat()
            a2 = (((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            active = true
        }

        fun setHighShelf(sr: Double, freq: Double, q: Double, gainDb: Double) {
            if (abs(gainDb) < 0.05) {
                active = false
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq.coerceIn(100.0, sr * 0.45) / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceIn(0.3, 4.0))
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
            b0 = ((a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0).toFloat()
            b1 = ((-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0).toFloat()
            b2 = ((a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0).toFloat()
            a1 = ((2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0).toFloat()
            a2 = (((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0).toFloat()
            active = true
        }

        fun setHighPass(sr: Double, freq: Double, q: Double) {
            val w0 = 2.0 * PI * freq.coerceIn(10.0, sr * 0.45) / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q.coerceIn(0.3, 4.0))
            val a0 = 1.0 + alpha
            b0 = (((1.0 + cosW0) / 2.0) / a0).toFloat()
            b1 = ((-(1.0 + cosW0)) / a0).toFloat()
            b2 = (((1.0 + cosW0) / 2.0) / a0).toFloat()
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
            active = true
        }

        fun processL(x: Float): Float {
            val y = b0 * x + z1L
            z1L = b1 * x - a1 * y + z2L
            z2L = b2 * x - a2 * y
            return y
        }

        fun processR(x: Float): Float {
            val y = b0 * x + z1R
            z1R = b1 * x - a1 * y + z2R
            z2R = b2 * x - a2 * y
            return y
        }
    }

    companion object {
        private fun dbToLinear(db: Float): Float = 10.0.pow(db / 20.0).toFloat()

        /** In-place iterative Radix-2 Cooley-Tukey FFT (n must be power of 2). */
        internal fun radix2Fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while ((j and bit) != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = re[i]; re[i] = re[j]; re[j] = tr
                    val ti = im[i]; im[i] = im[j]; im[j] = ti
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2.0 * PI / len
                val wLenRe = cos(ang).toFloat()
                val wLenIm = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var wRe = 1f
                    var wIm = 0f
                    val half = len shr 1
                    for (k in 0 until half) {
                        val uRe = re[i + k]
                        val uIm = im[i + k]
                        val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                        val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                        re[i + k] = uRe + vRe
                        im[i + k] = uIm + vIm
                        re[i + k + half] = uRe - vRe
                        im[i + k + half] = uIm - vIm
                        val nextRe = wRe * wLenRe - wIm * wLenIm
                        wIm = wRe * wLenIm + wIm * wLenRe
                        wRe = nextRe
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
