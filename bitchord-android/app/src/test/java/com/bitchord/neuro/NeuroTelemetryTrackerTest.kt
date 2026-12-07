package com.bitchord.neuro

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuroTelemetryTrackerTest {

    private fun mediaItem(id: String, title: String, artist: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .build(),
            )
            .build()

    private fun positionInfo(posMs: Long): Player.PositionInfo =
        Player.PositionInfo(
            null,
            0,
            null,
            null,
            0,
            posMs,
            posMs,
            -1,
            -1,
        )

    @Test
    fun logsFastSkipLatencyAndAversiveCompletionRatio() {
        var now = 1_000_000L
        val recorded = mutableListOf<TelemetryEventEntity>()
        val tracker = NeuroTelemetryTracker(
            sink = { recorded += it },
            activeSynthModeProvider = { "Cyberpunk Synth" },
            clockMs = { now },
            hourProvider = { 22 },
        )

        tracker.onMediaItemTransition(mediaItem("t1", "Intro Song", "Artist A"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        tracker.updateProgress(positionMs = 3_200L, durationMs = 200_000L)
        now += 3_200L

        // User skips at 3.2s (<5s aversive mismatch)
        tracker.onMediaItemTransition(mediaItem("t2", "Next Song", "Artist B"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)

        assertEquals(1, recorded.size)
        val ev = recorded[0]
        assertEquals("t1", ev.trackId)
        assertEquals(22, ev.hourOfDay)
        assertEquals("Cyberpunk Synth", ev.activeSynthMode)
        assertNotNull(ev.skipLatencyMs)
        assertEquals(3_200L, ev.skipLatencyMs)
        assertTrue(ev.completionRatio < 0.05f)
        assertFalse(ev.repeatTrigger)
    }

    @Test
    fun logsFrissonRewindsVolumeSpikeSpeedAndRepeatTrigger() {
        var now = 2_000_000L
        val recorded = mutableListOf<TelemetryEventEntity>()
        val tracker = NeuroTelemetryTracker(
            sink = { recorded += it },
            activeSynthModeProvider = { "Orchestral Epic" },
            clockMs = { now },
            hourProvider = { 23 },
        )

        val item = mediaItem("t_peak", "Frisson Climax", "M83")
        tracker.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        tracker.updateProgress(positionMs = 95_000L, durationMs = 180_000L)
        tracker.onVolumeChanged(0.55f)
        tracker.onVolumeChanged(0.75f) // +0.20 volume spike
        tracker.onPlaybackParametersChanged(PlaybackParameters(1.10f))

        // Two 10-second scrub-backs (within 5–20s frisson window) + one 2s scrub (ignored)
        tracker.onPositionDiscontinuity(positionInfo(95_000L), positionInfo(85_000L), Player.DISCONTINUITY_REASON_SEEK)
        tracker.onPositionDiscontinuity(positionInfo(96_000L), positionInfo(82_000L), Player.DISCONTINUITY_REASON_SEEK)
        tracker.onPositionDiscontinuity(positionInfo(90_000L), positionInfo(88_000L), Player.DISCONTINUITY_REASON_SEEK)

        now += 180_000L
        // Immediate repeat of the same track
        tracker.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)

        assertEquals(1, recorded.size)
        val ev = recorded[0]
        assertEquals("t_peak", ev.trackId)
        assertEquals(2, ev.rewindCount)
        assertEquals(0.20f, ev.volumeSpikeDelta, 0.001f)
        assertEquals(1.10f, ev.playbackSpeed, 0.001f)
        assertTrue(ev.repeatTrigger)
        assertEquals(1.0f, ev.completionRatio, 0.001f)
        assertNull(ev.skipLatencyMs)
    }
}
