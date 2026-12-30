package com.neurochord

import com.neurochord.audio.AudiophileDspConfig
import com.neurochord.audio.AudiophileDspEngine
import com.neurochord.audio.VirtualAtmosMode
import com.neurochord.audio.hardware.CastorSwitchPosition
import com.neurochord.audio.hardware.CastorVariant
import com.neurochord.audio.hardware.HardwareAudioDetector
import com.neurochord.audio.hardware.IemModel
import com.neurochord.audio.hardware.KzCastorProOptimizer
import com.neurochord.bandit.AcousticCandidate
import com.neurochord.bandit.LocalNeuroRanker
import com.neurochord.bandit.PersonalNeuroBandit
import com.neurochord.bandit.PlayNextDeckController
import com.neurochord.bandit.PlayNextQueueMutator
import com.neurochord.bandit.RecentTrackMotif
import com.neurochord.deeplink.DeepLinkRouter
import com.neurochord.deeplink.NeuroDeepLink
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class NeuroChordV2UnitTest {

    @Test
    fun audiophile32BitFloatDspAndFftTapProduceValidSpectrum() {
        val engine = AudiophileDspEngine()
        engine.configure(48_000)
        engine.updateConfig(
            AudiophileDspConfig(
                bitPerfectDirect = false,
                eqEnabled = true,
                eq10GainsDb = listOf(2f, 1f, 0f, 0.5f, 1f, 0.5f, -0.5f, 1f, 0.5f, 1.5f),
                harmonicExciterAmount = 0.4f,
                clarityEnhancerDb = 2.0f,
                analogTapeWarmth = 0.3f,
                subBassPunchDb = 2.0f,
                stereoWidth = 1.2f,
                reverbWet = 0.2f,
                virtualAtmosMode = VirtualAtmosMode.CONCERT_HALL,
                hardwareOverlayBands = KzCastorProOptimizer.buildDualDriverOverlay(
                    CastorVariant.IMPROVED_BASS_BLACK,
                    CastorSwitchPosition.UUDD,
                ),
            ),
        )

        val frames = 1024
        val stereo = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            (sin(2.0 * PI * 440.0 * f / 48_000.0) * 0.6).toFloat()
        }
        val orig = stereo.copyOf()
        engine.processStereoInPlace(stereo, frames)

        var maxPeak = 0f
        var diffCount = 0
        for (i in stereo.indices) {
            maxPeak = maxOf(maxPeak, abs(stereo[i]))
            if (abs(stereo[i] - orig[i]) > 1e-4f) diffCount++
        }
        assertTrue("Expected DSP to shape audio", diffCount > 500)
        assertTrue("True-peak limiter must hold <= 1.0", maxPeak <= 1.0f)

        val spectrum = engine.fftSpectrum.value
        assertEquals(32, spectrum.bands.size)
        assertTrue("Expected live FFT energy > 0", spectrum.peakEnergy > 0.01f)
    }

    @Test
    fun usbDacDetectorRecognizesAudiocularCx31993AndCastorProOverlay() {
        val dacByVidPid = HardwareAudioDetector.identifyUsbDac(0x3302, 0x336C, "USB Audio")
        assertEquals("Audiocular CX31993", dacByVidPid.displayName)
        assertEquals(384_000, dacByVidPid.maxSampleRateHz)
        assertEquals(IemModel.KZ_CASTOR_PRO, dacByVidPid.defaultIem)

        val dacByName = HardwareAudioDetector.identifyUsbDac(null, null, "KM-HIFI CX31993")
        assertEquals("Audiocular CX31993", dacByName.displayName)

        val bands = KzCastorProOptimizer.buildDualDriverOverlay(
            CastorVariant.HARMAN_SILVER,
            CastorSwitchPosition.UDDD,
        )
        assertEquals(6, bands.size)
        assertEquals(22f, bands[0].freqHz, 0.1f) // 22 Hz rumble HPF
    }

    @Test
    fun linUcbBanditPenalizesMultiSwipeFrustrationAndPrefersZeroSwipeArm() {
        val bandit = PersonalNeuroBandit()
        val ctx = doubleArrayOf(0.2, 0.3, 0.4, 0.85, 1.0, 0.1)

        repeat(4) {
            bandit.recordOutcome("Indie Acoustic", ctx, completionRatio = 0.95f, swipesToAccept = 0)
            bandit.recordOutcome("Aggressive Metal", ctx, completionRatio = 0.15f, swipesToAccept = 3, skipLatencyMs = 4000L)
        }
        val ranked = bandit.rankArms(listOf("Aggressive Metal", "Indie Acoustic"), ctx)
        assertEquals("Indie Acoustic", ranked.first().first)
    }

    @Test
    fun localNeuroRankerPrioritizesHarmonicNonHabituatedTrackOnCard0() {
        val recentWindow = listOf(
            RecentTrackMotif(bpm = 100f, camelotCode = "8A", artist = "Repeated Artist"),
            RecentTrackMotif(bpm = 101f, camelotCode = "8A", artist = "Repeated Artist"),
        )
        val harmonicFresh = AcousticCandidate(
            videoId = "cand_harmonic",
            title = "Harmonic Equilibrium",
            artist = "Fresh Artist",
            bpm = 106f, // +6% BPM (within ±12%)
            camelotCode = "9A", // +1 Camelot compatible
            familiarity = 0.65f,
        )
        val jarringJump = AcousticCandidate(
            videoId = "cand_jarring",
            title = "Jarring Jump",
            artist = "Random Loud",
            bpm = 165f, // +65% BPM jump
            camelotCode = "3B", // Distant key
            familiarity = 0.10f,
        )
        val habituatedRepeat = AcousticCandidate(
            videoId = "cand_repeat",
            title = "Fatigued Repeat",
            artist = "Repeated Artist",
            bpm = 100f,
            camelotCode = "8A",
            familiarity = 0.95f,
        )
        val deck = LocalNeuroRanker.rankForFiveCardDeck(
            currentBpm = 100f,
            currentCamelot = "8A",
            candidates = listOf(jarringJump, habituatedRepeat, harmonicFresh),
            recentWindow = recentWindow,
            localHour = 22,
        )
        assertEquals("cand_harmonic", deck[0].candidate.videoId)
        assertEquals("Harmonic Match • Next", deck[0].slotLabel)
        assertTrue(deck[0].totalScore > deck[1].totalScore)
    }

    @Test
    fun playNextDeckSettledPageMutatesLiveMedia3QueueAtCurrentIndexPlusOne() {
        val queue = MutableList(6) { idx ->
            MediaItem.Builder()
                .setMediaId("track_$idx")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Song $idx")
                        .setArtist("Artist $idx")
                        .build(),
                )
                .build()
        }
        var replacedIndex = -1
        var replacedItem: MediaItem? = null
        val fakeMutator = object : PlayNextQueueMutator {
            override val currentMediaItemIndex: Int = 1
            override val mediaItemCount: Int get() = queue.size
            override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {
                replacedIndex = index
                replacedItem = mediaItem
                queue[index] = mediaItem
            }
            override fun addMediaItem(index: Int, mediaItem: MediaItem) {
                queue.add(index, mediaItem)
            }
        }

        // Offline fallback populates 5 real playable tracks from queue
        PlayNextDeckController.populateFromLocalQueueFallback(queue, currentIndex = 0)
        assertEquals(5, PlayNextDeckController.state.value.cards.size)

        // Swiping settledPage from 0 -> 2 invokes replaceMediaItem(currentIndex + 1, deck[2])
        val expectedCard2 = PlayNextDeckController.state.value.cards[2]
        PlayNextDeckController.onSettledPageChanged(settledPage = 2, queueMutator = fakeMutator)

        assertEquals(2, replacedIndex) // currentMediaItemIndex (1) + 1
        assertEquals(expectedCard2.videoId, replacedItem?.mediaId)
        assertEquals(2, PlayNextDeckController.state.value.selectedIndex)
        assertEquals(expectedCard2.title, PlayNextDeckController.state.value.lockedTPlus1Title)
        assertTrue(PlayNextDeckController.state.value.swipesForCurrentSlot >= 1)
    }

    @Test
    fun deepLinkRouterParsesYoutubeAndCustomNeuroChordSchemes() {
        val ytm = DeepLinkRouter.parseUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        assertEquals(NeuroDeepLink.Track("dQw4w9WgXcQ"), ytm)

        val shortUrl = DeepLinkRouter.parseUrl("Check this out: https://youtu.be/abc123XYZ99")
        assertEquals(NeuroDeepLink.Track("abc123XYZ99"), shortUrl)

        val customTrack = DeepLinkRouter.parseUrl("neurochord://track/track77777")
        assertEquals(NeuroDeepLink.Track("track77777"), customTrack)

        val customPl = DeepLinkRouter.parseUrl("neurochord://playlist/PL12345678")
        assertEquals(NeuroDeepLink.Playlist("PL12345678"), customPl)

        assertEquals("https://music.youtube.com/watch?v=vid123", DeepLinkRouter.buildShareUrl("vid123", false))
        assertEquals("neurochord://track/vid123", DeepLinkRouter.buildShareUrl("vid123", true))
        assertNotEquals(
            DeepLinkRouter.buildShareUrl("vid123", false),
            DeepLinkRouter.buildShareUrl("vid123", true),
        )
    }
}
