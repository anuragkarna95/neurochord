package com.bitchord.synth

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.bitchord.synth.entrainment.BrainwaveEntrainmentGenerator
import com.music.bitchord.playback.audio.AudioBlock
import com.neurochord.audio.AudiophileDspConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AiSynthAudioProcessorTest {

    @Test
    fun referenceModeIsDefaultAndReturnsIsActiveFalseForZeroCopyPassthrough() {
        val processor = AiSynthAudioProcessor()
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        processor.configure(format)
        processor.flush()

        // Reference Bypass is ON by default -> isActive() MUST be false for zero-copy passthrough
        assertFalse("Expected Reference Bypass ON by default -> isActive() == false", processor.isActive())

        // Disabling Reference Bypass + enabling preset activates processing
        processor.updateAudiophileConfig(AudiophileDspConfig(bitPerfectDirect = false))
        processor.updateState(SynthEngineState(preset = SynthPreset.STUDIO_CLARITY))
        assertTrue("Expected isActive() == true when DSP explicitly engaged", processor.isActive())
    }

    @Test
    fun bypassesAudioBitIdenticallyWhenOriginalAndEntrainmentOff() {
        val processor = AiSynthAudioProcessor()
        processor.configure(48_000, 2)
        processor.updateAudiophileConfig(AudiophileDspConfig(bitPerfectDirect = true))
        processor.updateState(SynthEngineState(preset = SynthPreset.ORIGINAL, entrainmentEnabled = false))

        assertFalse(processor.isEngaged)
        val block = AudioBlock(channelCount = 2, capacityFrames = 256)
        block.setFrameCount(256)
        for (i in 0 until 512) {
            block.samples[i] = sin(2.0 * PI * 440.0 * (i / 2) / 48_000.0).toFloat() * 0.5f
        }
        val expected = block.samples.copyOf()

        processor.process(block)

        for (i in 0 until 512) {
            assertEquals(expected[i], block.samples[i], 0.0f)
        }
    }

    @Test
    fun binauralEntrainmentProducesDistinctStereoChannelsWithinSafeBounds() {
        val processor = AiSynthAudioProcessor()
        processor.configure(48_000, 2)
        processor.updateAudiophileConfig(AudiophileDspConfig(bitPerfectDirect = false))
        processor.updateState(
            SynthEngineState(
                preset = SynthPreset.ORIGINAL,
                entrainmentEnabled = true,
                entrainmentHz = 10.0f,
                entrainmentMixDb = -20.0f,
                headphonesConnected = true,
            ),
        )

        assertTrue(processor.isEngaged)
        // Silent input so we observe pure entrainment carrier output
        val block = AudioBlock(channelCount = 2, capacityFrames = 2048)
        block.setFrameCount(2048)
        processor.process(block)

        var maxAmp = 0.0f
        var diffSum = 0.0f
        for (i in 0 until 2048) {
            val l = block.samples[i * 2]
            val r = block.samples[i * 2 + 1]
            maxAmp = maxOf(maxAmp, abs(l), abs(r))
            diffSum += abs(l - r)
        }
        // -20 dB = 0.1 linear; verify signal is present and safely below -18 dB (~0.13)
        assertTrue("Expected audible binaural signal > 0.01, got $maxAmp", maxAmp > 0.01f)
        assertTrue("Expected binaural signal <= 0.15, got $maxAmp", maxAmp <= 0.15f)
        assertTrue("Expected L/R binaural beat phase divergence > 1.0, got $diffSum", diffSum > 1.0f)
    }

    @Test
    fun speakerFallbackUsesIsochronicAmplitudeModulation() {
        val gen = BrainwaveEntrainmentGenerator()
        gen.configure(48_000)
        gen.enabled = true
        gen.targetFrequencyHz = 18.0f
        gen.mixDb = -18.0f
        gen.mode = EntrainmentOutputMode.ISOCHRONIC

        val samples = FloatArray(4096) { 0.5f }
        gen.processInPlace(samples, frameCount = 2048, channelCount = 2)

        var minVal = 1.0f
        var maxVal = 0.0f
        for (i in 0 until 2048) {
            val l = samples[i * 2]
            val r = samples[i * 2 + 1]
            // Isochronic preserves L == R symmetry for constant stereo input
            assertEquals(l, r, 1e-6f)
            minVal = minOf(minVal, l)
            maxVal = maxOf(maxVal, l)
        }
        assertTrue("Expected gentle amplitude modulation depth", maxVal > minVal + 0.01f)
        assertTrue("Expected non-clipping modulation", maxVal <= 0.501f)
    }

    @Test
    fun media3BaseAudioProcessorPcm16PathProcessesPresetAndStems() {
        val processor = AiSynthAudioProcessor()
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        processor.configure(format)
        processor.flush()
        processor.updateAudiophileConfig(AudiophileDspConfig(bitPerfectDirect = false))
        processor.updateState(
            SynthEngineState(
                preset = SynthPreset.LOFI_WARM_TAPE,
                stemGains = StemGains(vocals = 1.2f, drums = 0.7f, bass = 1.3f, other = 1.1f),
                entrainmentEnabled = true,
                entrainmentHz = 6.0f,
                entrainmentMixDb = -21.0f,
                headphonesConnected = true,
            ),
        )

        val frames = 512
        val inputBuf = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 300.0 * i / 44_100.0) * 14000.0).toInt().toShort()
            inputBuf.putShort(s)
            inputBuf.putShort(s)
        }
        inputBuf.flip()

        processor.queueInput(inputBuf)
        val outputBuf = processor.output
        assertEquals(frames * 2 * 2, outputBuf.remaining())

        var nonZero = 0
        var changed = 0
        inputBuf.rewind()
        while (outputBuf.hasRemaining()) {
            val orig = inputBuf.short
            val proc = outputBuf.short
            if (proc.toInt() != 0) nonZero++
            if (orig != proc) changed++
        }
        assertTrue(nonZero > 100)
        assertNotEquals(0, changed)
    }
}
