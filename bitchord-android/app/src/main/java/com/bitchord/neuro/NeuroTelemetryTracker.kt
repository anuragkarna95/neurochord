package com.bitchord.neuro

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.bitchord.synth.NeuroSynthController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Abstract persistence sink for [NeuroTelemetryTracker] so Room persistence and JVM unit tests
 * share identical micro-behavioral logging semantics.
 */
fun interface TelemetrySink {
    fun record(event: TelemetryEventEntity)
}

/**
 * ExoPlayer [Player.Listener] silently logging micro-behavioral listening telemetry:
 * - `skipLatencyMs` (<5s aversive mismatch vs. pre-chorus failed tension payoff)
 * - `rewindCount` (5–20s scrub-backs signaling high frisson / dopamine spikes)
 * - `volumeSpikeDelta` (Peak-End arousal recruitment)
 * - `completionRatio`, `repeatTrigger`, `playbackSpeed`, `hourOfDay`, and `activeSynthMode`.
 */
class NeuroTelemetryTracker(
    private val sink: TelemetrySink,
    private val activeSynthModeProvider: () -> String = { NeuroSynthController.state.value.preset.displayName },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val hourProvider: () -> Int = { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) },
) : Player.Listener {

    private var currentTrackId: String? = null
    private var currentTitle: String = ""
    private var currentArtist: String = ""
    private var trackStartWallMs: Long = 0L
    private var trackDurationMs: Long = 0L
    private var maxPositionMs: Long = 0L
    private var rewindCount: Int = 0
    private var baselineVolume: Float = -1f
    private var maxVolumeSpikeDelta: Float = 0f
    private var repeatTriggered: Boolean = false
    private var playbackSpeed: Float = 1.0f

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val now = clockMs()
        val incomingId = mediaItem?.mediaId?.takeIf { it.isNotBlank() }

        // Detect immediate repeat of the same track
        if (incomingId != null && incomingId == currentTrackId) {
            repeatTriggered = true
            flushCurrentTrack(endedNaturally = (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO), now = now)
        } else if (currentTrackId != null) {
            flushCurrentTrack(
                endedNaturally = (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO),
                now = now,
            )
        }

        if (incomingId != null) {
            beginTrack(
                trackId = incomingId,
                title = mediaItem.mediaMetadata.title?.toString().orEmpty(),
                artist = mediaItem.mediaMetadata.artist?.toString().orEmpty(),
                now = now,
            )
        }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (currentTrackId == null) return
        if (oldPosition.positionMs > maxPositionMs) {
            maxPositionMs = oldPosition.positionMs
        }
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            val deltaMs = oldPosition.positionMs - newPosition.positionMs
            // Huron ITPRA frisson signal: 5–20 second scrub-back to re-trigger a peak
            if (deltaMs in 5_000L..20_000L) {
                rewindCount++
            }
        }
    }

    override fun onVolumeChanged(volume: Float) {
        if (currentTrackId == null) return
        if (baselineVolume < 0f) {
            baselineVolume = volume
            return
        }
        val delta = volume - baselineVolume
        if (delta > maxVolumeSpikeDelta) {
            maxVolumeSpikeDelta = delta
        }
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        playbackSpeed = playbackParameters.speed.coerceIn(0.25f, 3.0f)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && currentTrackId != null) {
            flushCurrentTrack(endedNaturally = true, now = clockMs())
        }
    }

    /** Called periodically by PlaybackService / observer with current track position and duration. */
    fun updateProgress(positionMs: Long, durationMs: Long) {
        if (durationMs > 0L) trackDurationMs = durationMs
        if (positionMs > maxPositionMs) maxPositionMs = positionMs
    }

    /** Manually record an external system volume change (e.g., AudioManager stream volume). */
    fun onSystemVolumeNormalized(normalizedVolume: Float) {
        onVolumeChanged(normalizedVolume.coerceIn(0f, 1f))
    }

    fun flushNow(endedNaturally: Boolean = false) {
        if (currentTrackId != null) {
            flushCurrentTrack(endedNaturally = endedNaturally, now = clockMs())
        }
    }

    private fun beginTrack(trackId: String, title: String, artist: String, now: Long) {
        currentTrackId = trackId
        currentTitle = title
        currentArtist = artist
        trackStartWallMs = now
        trackDurationMs = 0L
        maxPositionMs = 0L
        rewindCount = 0
        baselineVolume = -1f
        maxVolumeSpikeDelta = 0f
        repeatTriggered = false
    }

    private fun flushCurrentTrack(endedNaturally: Boolean, now: Long) {
        val trackId = currentTrackId ?: return
        val elapsedMs = (now - trackStartWallMs).coerceAtLeast(0L)
        val effectivePosMs = maxOf(maxPositionMs, elapsedMs)
        val completion = when {
            endedNaturally -> 1.0f
            trackDurationMs > 0L -> (effectivePosMs.toFloat() / trackDurationMs.toFloat()).coerceIn(0f, 1f)
            else -> (elapsedMs.toFloat() / 180_000f).coerceIn(0f, 1f)
        }
        val skipLatency: Long? = if (!endedNaturally && completion < 0.85f) elapsedMs else null

        val entity = TelemetryEventEntity(
            trackId = trackId,
            title = currentTitle,
            artist = currentArtist,
            timestamp = now,
            hourOfDay = hourProvider().coerceIn(0, 23),
            completionRatio = completion,
            skipLatencyMs = skipLatency,
            rewindCount = rewindCount,
            volumeSpikeDelta = maxVolumeSpikeDelta,
            repeatTrigger = repeatTriggered,
            playbackSpeed = playbackSpeed,
            activeSynthMode = activeSynthModeProvider(),
        )
        sink.record(entity)
        currentTrackId = null
    }

    companion object {
        fun withRoomDb(db: NeuroTelemetryDb): NeuroTelemetryTracker {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            return NeuroTelemetryTracker(
                sink = { event ->
                    scope.launch {
                        runCatching { db.dao().insertEvent(event) }
                    }
                },
            )
        }
    }
}
