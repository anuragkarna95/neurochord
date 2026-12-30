package com.neurochord.bandit

import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.bitchord.neuro.NeuroSettings
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Thin testable facade over Media3 [Player] queue mutation methods so both live
 * `MediaController`/`ExoPlayer` and JVM unit tests exercise identical `replaceMediaItem` logic.
 */
interface PlayNextQueueMutator {
    val currentMediaItemIndex: Int
    val mediaItemCount: Int
    fun replaceMediaItem(index: Int, mediaItem: MediaItem)
    fun addMediaItem(index: Int, mediaItem: MediaItem)
}

class Media3PlayerQueueMutator(private val player: Player) : PlayNextQueueMutator {
    override val currentMediaItemIndex: Int get() = player.currentMediaItemIndex
    override val mediaItemCount: Int get() = player.mediaItemCount
    override fun replaceMediaItem(index: Int, mediaItem: MediaItem) = player.replaceMediaItem(index, mediaItem)
    override fun addMediaItem(index: Int, mediaItem: MediaItem) = player.addMediaItem(index, mediaItem)
}

@Immutable
data class PlayNextCard(
    val cardIndex: Int,
    val videoId: String,
    val title: String,
    val artist: String,
    val poolSource: String,
    val genreLabel: String,
    val vibeTag: String,
    val query: String,
    val predictedAcceptance: Float,
    val targetBpm: Float,
    val recommendedPreset: SynthPreset,
    val entrainmentHz: Float,
    val tPlus2Lookahead: String,
    val sourceMediaItem: MediaItem? = null,
) {
    fun toMediaItem(): MediaItem =
        sourceMediaItem ?: MediaItem.Builder()
            .setMediaId(videoId)
            .setUri("bitchord://$videoId")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .build(),
            )
            .build()
}

@Immutable
data class PlayNextDeckState(
    val cards: List<PlayNextCard> = defaultCards(),
    val selectedIndex: Int = 0,
    val swipesForCurrentSlot: Int = 0,
    val lockedTPlus1Title: String = defaultCards().first().title,
    val lockedTPlus1Artist: String = defaultCards().first().artist,
    val lockedTPlus1Query: String = defaultCards().first().query,
    val tPlus2LookaheadQuery: String = defaultCards().first().tPlus2Lookahead,
    val mode: String = "EXPLOIT",
    val avgSwipesToAccept: Float = 0.0f,
) {
    companion object {
        fun defaultCards(): List<PlayNextCard> = listOf(
            PlayNextCard(
                cardIndex = 0,
                videoId = "neuro_pick_0",
                title = "NeuroStream Primary Pick",
                artist = "Optimal Flow",
                poolSource = "anchor_pool",
                genreLabel = "Harmonic Match",
                vibeTag = "Harmonic Match • Next",
                query = "atmospheric melodic electronic warm clarity 104 bpm",
                predictedAcceptance = 0.91f,
                targetBpm = 104f,
                recommendedPreset = SynthPreset.STUDIO_CLARITY,
                entrainmentHz = 10.0f,
                tPlus2Lookahead = "smooth progressive electronic continuation 100 bpm",
            ),
            PlayNextCard(
                cardIndex = 1,
                videoId = "neuro_pick_1",
                title = "Indie Acoustic Session",
                artist = "Warm Unplugged",
                poolSource = "anchor_pool",
                genreLabel = "Fresh Twist",
                vibeTag = "Fresh Twist • Next",
                query = "indie acoustic warm vocals 88 bpm",
                predictedAcceptance = 0.83f,
                targetBpm = 88f,
                recommendedPreset = SynthPreset.ACOUSTIC_UNPLUGGED,
                entrainmentHz = 8.5f,
                tPlus2Lookahead = "acoustic fingerstyle indie chill continuation",
            ),
            PlayNextCard(
                cardIndex = 2,
                videoId = "neuro_pick_2",
                title = "Dark Synthwave Pulse",
                artist = "Deep Focus",
                poolSource = "trajectory_pool",
                genreLabel = "Comfort Anchor",
                vibeTag = "Comfort Anchor • Next",
                query = "dark synthwave melodic focus 118 bpm",
                predictedAcceptance = 0.79f,
                targetBpm = 118f,
                recommendedPreset = SynthPreset.CYBERPUNK_SYNTH,
                entrainmentHz = 18.0f,
                tPlus2Lookahead = "retrowave instrumental deep focus bridge",
            ),
            PlayNextCard(
                cardIndex = 3,
                videoId = "neuro_pick_3",
                title = "Melodic Lo-Fi Drift",
                artist = "Midnight Nostalgia",
                poolSource = "trajectory_pool",
                genreLabel = "Tempo Lift",
                vibeTag = "Tempo Lift • Next",
                query = "melodic indie lo-fi nostalgia 82 bpm",
                predictedAcceptance = 0.76f,
                targetBpm = 82f,
                recommendedPreset = SynthPreset.LOFI_WARM_TAPE,
                entrainmentHz = 6.0f,
                tPlus2Lookahead = "warm acoustic midnight chill",
            ),
            PlayNextCard(
                cardIndex = 4,
                videoId = "neuro_pick_4",
                title = "Cosmic Horizon",
                artist = "Active Probe",
                poolSource = "probe_pool",
                genreLabel = "Discovery",
                vibeTag = "Discovery • Next",
                query = "cinematic orchestral electronic cosmic awe 110 bpm",
                predictedAcceptance = 0.70f,
                targetBpm = 110f,
                recommendedPreset = SynthPreset.ORCHESTRAL_EPIC,
                entrainmentHz = 40.0f,
                tPlus2Lookahead = "expansive cosmic ambient neoclassical bridge",
            ),
        )
    }
}

/**
 * Coordinates the 5-card Horizontal Play-Next Sifter with:
 * - Guaranteed 5-card population (backend `/v1/neuro/next-deck` with 1.5s timeout + mandatory
 *   local fallback from the active Media3 queue grouped by distinct artists/vibes).
 * - Direct live Media3 queue mutation (`replaceMediaItem(currentIndex + 1, ...)` / `addMediaItem`).
 * - Non-blocking async `swipes_to_accept` logging + `PersonalNeuroBandit` LinUCB updates.
 */
object PlayNextDeckController {

    val bandit = PersonalNeuroBandit()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fastHttp = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .build()

    private val _state = MutableStateFlow(PlayNextDeckState())
    val state: StateFlow<PlayNextDeckState> = _state.asStateFlow()

    private var totalAcceptedTracks = 0
    private var cumulativeSwipes = 0

    /**
     * Populates a guaranteed 5-card deck from the live Media3 queue (distinct upcoming tracks)
     * whenever the backend is offline or unreachable within 1.5s.
     */
    fun populateFromLocalQueueFallback(queueItems: List<MediaItem>, currentIndex: Int) {
        val upcoming = queueItems.drop((currentIndex + 1).coerceAtLeast(0))
        val distinctByArtist = linkedMapOf<String, MediaItem>()
        for (item in upcoming) {
            val artistKey = item.mediaMetadata.artist?.toString().orEmpty().ifBlank { item.mediaId }
            if (!distinctByArtist.containsKey(artistKey)) {
                distinctByArtist[artistKey] = item
            }
            if (distinctByArtist.size >= 5) break
        }
        // Fill remaining slots from any remaining upcoming items before falling back to defaults
        if (distinctByArtist.size < 5) {
            for (item in upcoming) {
                if (distinctByArtist.values.none { it.mediaId == item.mediaId }) {
                    distinctByArtist[item.mediaId] = item
                }
                if (distinctByArtist.size >= 5) break
            }
        }

        val defaults = PlayNextDeckState.defaultCards()
        val built = (0 until 5).map { idx ->
            val realItem = distinctByArtist.values.elementAtOrNull(idx)
            val fallback = defaults[idx]
            if (realItem != null) {
                val title = realItem.mediaMetadata.title?.toString()?.ifBlank { fallback.title } ?: fallback.title
                val artist = realItem.mediaMetadata.artist?.toString()?.ifBlank { fallback.artist } ?: fallback.artist
                fallback.copy(
                    cardIndex = idx,
                    videoId = realItem.mediaId.ifBlank { fallback.videoId },
                    title = title,
                    artist = artist,
                    vibeTag = "${fallback.genreLabel} • Next",
                    query = "$title $artist",
                    sourceMediaItem = realItem,
                )
            } else {
                fallback
            }
        }

        _state.update {
            it.copy(
                cards = built,
                selectedIndex = 0,
                swipesForCurrentSlot = 0,
                lockedTPlus1Title = built[0].title,
                lockedTPlus1Artist = built[0].artist,
                lockedTPlus1Query = built[0].query,
                tPlus2LookaheadQuery = built[0].tPlus2Lookahead,
            )
        }
    }

    /**
     * Called strictly from `snapshotFlow { pagerState.settledPage }.distinctUntilChanged()`
     * (ignoring initial composition). Immediately mutates the live Media3 queue at
     * `currentMediaItemIndex + 1` and logs `swipes_to_accept` asynchronously.
     */
    fun onSettledPageChanged(
        settledPage: Int,
        queueMutator: PlayNextQueueMutator? = null,
    ) {
        val current = _state.value
        val clamped = settledPage.coerceIn(0, (current.cards.size - 1).coerceAtLeast(0))
        val picked = current.cards[clamped]
        val swipes = if (clamped != current.selectedIndex) {
            current.swipesForCurrentSlot + 1
        } else {
            current.swipesForCurrentSlot
        }

        // Direct Media3 queue mutation at t+1
        if (queueMutator != null) {
            val nextIndex = (queueMutator.currentMediaItemIndex + 1).coerceAtLeast(0)
            val mediaItem = picked.toMediaItem()
            if (nextIndex < queueMutator.mediaItemCount) {
                queueMutator.replaceMediaItem(nextIndex, mediaItem)
            } else {
                queueMutator.addMediaItem(nextIndex, mediaItem)
            }
        }

        _state.update {
            it.copy(
                selectedIndex = clamped,
                swipesForCurrentSlot = swipes,
                lockedTPlus1Title = picked.title,
                lockedTPlus1Artist = picked.artist,
                lockedTPlus1Query = picked.query,
                tPlus2LookaheadQuery = picked.tPlus2Lookahead,
            )
        }

        if (NeuroSynthController.state.value.moodPilotEnabled) {
            NeuroSynthController.applyIsoSteeringDirective(
                preset = picked.recommendedPreset,
                entrainmentHz = picked.entrainmentHz,
                entrainmentMixDb = -20.5f,
            )
        }

        // Non-blocking async replan to backend for t+2
        scope.launch {
            val base = NeuroSettings.config.value.backendBaseUrl.trimEnd('/')
            val body = """{"skipped_track_id":"${picked.videoId}","skip_latency_ms":4500,"current_bpm":${picked.targetBpm}}"""
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            runCatching {
                fastHttp.newCall(Request.Builder().url("$base/v1/neuro/replan").post(body).build())
                    .execute()
                    .close()
            }
        }
    }

    fun selectCard(index: Int, queueMutator: PlayNextQueueMutator? = null) {
        onSettledPageChanged(index, queueMutator)
    }

    fun confirmTrackAccepted(
        completionRatio: Float = 0.9f,
        skipLatencyMs: Long? = null,
        context: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0, 0.8, 0.0, 0.0),
    ) {
        val current = _state.value
        val picked = current.cards.getOrNull(current.selectedIndex) ?: return
        val swipes = current.swipesForCurrentSlot
        bandit.recordOutcome(
            armId = picked.genreLabel,
            context = context,
            completionRatio = completionRatio,
            swipesToAccept = swipes,
            skipLatencyMs = skipLatencyMs,
        )
        totalAcceptedTracks++
        cumulativeSwipes += swipes
        val avg = cumulativeSwipes.toFloat() / totalAcceptedTracks.coerceAtLeast(1)
        _state.update {
            it.copy(
                swipesForCurrentSlot = 0,
                avgSwipesToAccept = avg,
            )
        }
    }

    fun steerDeckToGenreOrMood(genreOrMood: String, queueMutator: PlayNextQueueMutator? = null) {
        val current = _state.value
        val matchIdx = current.cards.indexOfFirst {
            it.genreLabel.contains(genreOrMood, ignoreCase = true) ||
                it.vibeTag.contains(genreOrMood, ignoreCase = true)
        }
        if (matchIdx >= 0) {
            onSettledPageChanged(matchIdx, queueMutator)
        } else {
            val customCard = PlayNextCard(
                cardIndex = 0,
                videoId = "neuro_steer_${genreOrMood.hashCode()}",
                title = "$genreOrMood Mix",
                artist = "NeuroStream Pick",
                poolSource = "neuro_steer",
                genreLabel = genreOrMood,
                vibeTag = "$genreOrMood • Next",
                query = "$genreOrMood high clarity music",
                predictedAcceptance = 0.94f,
                targetBpm = 104f,
                recommendedPreset = SynthPreset.STUDIO_CLARITY,
                entrainmentHz = 10.0f,
                tPlus2Lookahead = "$genreOrMood smooth continuation",
            )
            val reindexed = (listOf(customCard) + current.cards.take(4)).mapIndexed { idx, c ->
                c.copy(cardIndex = idx)
            }
            _state.update {
                it.copy(
                    cards = reindexed,
                    selectedIndex = 0,
                    lockedTPlus1Title = customCard.title,
                    lockedTPlus1Artist = customCard.artist,
                    lockedTPlus1Query = customCard.query,
                    tPlus2LookaheadQuery = customCard.tPlus2Lookahead,
                )
            }
            if (queueMutator != null) {
                val nextIndex = (queueMutator.currentMediaItemIndex + 1).coerceAtLeast(0)
                if (nextIndex < queueMutator.mediaItemCount) {
                    queueMutator.replaceMediaItem(nextIndex, customCard.toMediaItem())
                } else {
                    queueMutator.addMediaItem(nextIndex, customCard.toMediaItem())
                }
            }
        }
    }
}
