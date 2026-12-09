package com.neurochord.bandit

import androidx.compose.runtime.Immutable
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Immutable
data class PlayNextCard(
    val cardIndex: Int,
    val poolSource: String,
    val genreLabel: String,
    val vibeTag: String,
    val query: String,
    val predictedAcceptance: Float,
    val targetBpm: Float,
    val recommendedPreset: SynthPreset,
    val entrainmentHz: Float,
    val tPlus2Lookahead: String,
)

@Immutable
data class PlayNextDeckState(
    val cards: List<PlayNextCard> = defaultCards(),
    val selectedIndex: Int = 0,
    val swipesForCurrentSlot: Int = 0,
    val lockedTPlus1Query: String = defaultCards().first().query,
    val tPlus2LookaheadQuery: String = defaultCards().first().tPlus2Lookahead,
    val mode: String = "EXPLOIT",
    val avgSwipesToAccept: Float = 0.0f,
) {
    companion object {
        fun defaultCards(): List<PlayNextCard> = listOf(
            PlayNextCard(
                cardIndex = 0,
                poolSource = "anchor_pool",
                genreLabel = "Primary Pick",
                vibeTag = "NeuroStream • Optimal Flow",
                query = "atmospheric melodic electronic warm clarity 104 bpm",
                predictedAcceptance = 0.91f,
                targetBpm = 104f,
                recommendedPreset = SynthPreset.STUDIO_CLARITY,
                entrainmentHz = 10.0f,
                tPlus2Lookahead = "smooth progressive electronic continuation 100 bpm",
            ),
            PlayNextCard(
                cardIndex = 1,
                poolSource = "anchor_pool",
                genreLabel = "Indie Acoustic",
                vibeTag = "Indie Acoustic • Warm",
                query = "indie acoustic warm vocals 88 bpm",
                predictedAcceptance = 0.83f,
                targetBpm = 88f,
                recommendedPreset = SynthPreset.ACOUSTIC_UNPLUGGED,
                entrainmentHz = 8.5f,
                tPlus2Lookahead = "acoustic fingerstyle indie chill continuation",
            ),
            PlayNextCard(
                cardIndex = 2,
                poolSource = "trajectory_pool",
                genreLabel = "Dark Synthwave",
                vibeTag = "Dark Synthwave • Focus",
                query = "dark synthwave melodic focus 118 bpm",
                predictedAcceptance = 0.79f,
                targetBpm = 118f,
                recommendedPreset = SynthPreset.CYBERPUNK_SYNTH,
                entrainmentHz = 18.0f,
                tPlus2Lookahead = "retrowave instrumental deep focus bridge",
            ),
            PlayNextCard(
                cardIndex = 3,
                poolSource = "trajectory_pool",
                genreLabel = "Hindi/Melodic",
                vibeTag = "Hindi/Melodic • Nostalgia",
                query = "melodic hindi indie lo-fi nostalgia 82 bpm",
                predictedAcceptance = 0.76f,
                targetBpm = 82f,
                recommendedPreset = SynthPreset.LOFI_WARM_TAPE,
                entrainmentHz = 6.0f,
                tPlus2Lookahead = "warm acoustic hindi indie midnight chill",
            ),
            PlayNextCard(
                cardIndex = 4,
                poolSource = "probe_pool",
                genreLabel = "Active Probe",
                vibeTag = "Active Probe • Discovery",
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
 * Coordinates the 5-card Horizontal Play-Next Sifter + on-device [PersonalNeuroBandit] LinUCB.
 * Stopping on a card locks it as `t+1`, updates `t+2` lookahead, and tracks `swipes_to_accept`.
 */
object PlayNextDeckController {

    val bandit = PersonalNeuroBandit()

    private val _state = MutableStateFlow(PlayNextDeckState())
    val state: StateFlow<PlayNextDeckState> = _state.asStateFlow()

    private var totalAcceptedTracks = 0
    private var cumulativeSwipes = 0

    fun selectCard(index: Int, context: DoubleArray = doubleArrayOf(0.0, 0.0, 0.0, 0.8, 0.0, 0.0)) {
        val current = _state.value
        val clamped = index.coerceIn(0, (current.cards.size - 1).coerceAtLeast(0))
        val swipes = if (clamped != current.selectedIndex) current.swipesForCurrentSlot + 1 else current.swipesForCurrentSlot
        val picked = current.cards[clamped]

        _state.update {
            it.copy(
                selectedIndex = clamped,
                swipesForCurrentSlot = swipes,
                lockedTPlus1Query = picked.query,
                tPlus2LookaheadQuery = picked.tPlus2Lookahead,
            )
        }
        // Pre-align entrainment Hz softly when Mood Pilot is active
        if (NeuroSynthController.state.value.moodPilotEnabled) {
            NeuroSynthController.applyIsoSteeringDirective(
                preset = picked.recommendedPreset,
                entrainmentHz = picked.entrainmentHz,
                entrainmentMixDb = -20.5f,
            )
        }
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

    fun steerDeckToGenreOrMood(genreOrMood: String) {
        val current = _state.value
        val matchIdx = current.cards.indexOfFirst {
            it.genreLabel.contains(genreOrMood, ignoreCase = true) ||
                it.vibeTag.contains(genreOrMood, ignoreCase = true)
        }
        if (matchIdx >= 0) {
            selectCard(matchIdx)
        } else {
            val customCard = PlayNextCard(
                cardIndex = 0,
                poolSource = "narada_steer",
                genreLabel = genreOrMood,
                vibeTag = "$genreOrMood • Narada Pick",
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
                    lockedTPlus1Query = customCard.query,
                    tPlus2LookaheadQuery = customCard.tPlus2Lookahead,
                )
            }
        }
    }
}
