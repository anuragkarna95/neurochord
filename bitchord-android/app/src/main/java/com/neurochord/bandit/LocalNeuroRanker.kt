package com.neurochord.bandit

import kotlin.math.abs
import kotlin.math.exp

/**
 * Acoustic & harmonic candidate descriptor for on-device Neuroacoustic Ranking.
 */
data class AcousticCandidate(
    val videoId: String,
    val title: String,
    val artist: String,
    val bpm: Float = 104f,
    val camelotCode: String = "8A", // e.g. "8A", "8B", "9A"
    val vocalDensity: Float = 0.5f, // 0.0 instrumental .. 1.0 dense vocals
    val spectralCentroidNorm: Float = 0.5f, // 0.0 warm/dark .. 1.0 bright/crisp
    val familiarity: Float = 0.5f, // 0.0 unseen .. 1.0 deeply familiar
)

data class RecentTrackMotif(
    val bpm: Float,
    val camelotCode: String,
    val artist: String,
    val vocalDensity: Float = 0.5f,
    val spectralCentroidNorm: Float = 0.5f,
)

data class RankedCandidate(
    val candidate: AcousticCandidate,
    val slotLabel: String,
    val totalScore: Float,
    val camelotScore: Float,
    val noveltyScore: Float,
    val habituationPenalty: Float,
)

/**
 * On-device Neuroacoustic Next-List Ranker (100% offline-capable):
 * 1. **Iso-Principle & Camelot Wheel Bridge:** Penalizes >18% BPM jumps; rewards same key,
 *    ±1 adjacent Camelot step, or relative major/minor (A <-> B).
 * 2. **Berlyne Inverted-U Optimal Novelty (RPE):** Peaks at moderate acoustic distance (~0.35),
 *    penalizing both dead-zone repetition and jarring dissonance.
 * 3. **Auditory Habituation & Motif Decay Gate:** Tracks last 6 played tracks and applies
 *    exponential habituation decay to repeated artist/key/BPM motifs.
 * 4. **Circadian Cognitive Load Weighting:** Late-night windows favor lower vocal density &
 *    warmer transients; daytime focus windows favor steady pulse & lower vocal distraction.
 */
object LocalNeuroRanker {

    fun rankForFiveCardDeck(
        currentBpm: Float,
        currentCamelot: String,
        candidates: List<AcousticCandidate>,
        recentWindow: List<RecentTrackMotif> = emptyList(),
        localHour: Int = 20,
        banditScores: Map<String, Float> = emptyMap(),
    ): List<RankedCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val last6 = recentWindow.takeLast(6)

        val scored = candidates.map { cand ->
            val bpmDeltaRatio = abs(cand.bpm - currentBpm) / currentBpm.coerceAtLeast(40f)
            val isoBpmScore = when {
                bpmDeltaRatio <= 0.12f -> 1.0f - (bpmDeltaRatio * 1.5f)
                bpmDeltaRatio <= 0.18f -> 0.72f - ((bpmDeltaRatio - 0.12f) * 3.0f)
                else -> (0.35f - (bpmDeltaRatio - 0.18f) * 1.8f).coerceAtLeast(-0.5f)
            }

            val camelotScore = camelotCompatibility(currentCamelot, cand.camelotCode)

            // Berlyne Inverted-U Optimal Novelty centered at acoustic distance ~0.35
            val acousticDist = computeAcousticDistance(currentBpm, currentCamelot, cand)
            val noveltyScore = exp(-((acousticDist - 0.35f) * (acousticDist - 0.35f)) / 0.08f)

            // Auditory Habituation & Motif Decay Gate over last 6 tracks
            var habituationPenalty = 0f
            last6.reversed().forEachIndexed { recencyIdx, prev ->
                val decay = exp(-0.45f * recencyIdx)
                val sameArtist = prev.artist.equals(cand.artist, ignoreCase = true)
                val sameKey = prev.camelotCode.equals(cand.camelotCode, ignoreCase = true)
                val sameBpmBand = abs(prev.bpm - cand.bpm) <= 4f
                if (sameArtist) habituationPenalty += 0.55f * decay
                if (sameKey && sameBpmBand) habituationPenalty += 0.35f * decay
            }

            // Circadian & Ultradian Cognitive Load Weighting
            val isLateNight = localHour >= 22 || localHour <= 4
            val isFocusDay = localHour in 9..17
            val circadianBonus = when {
                isLateNight -> (1.0f - cand.vocalDensity) * 0.18f + (1.0f - cand.spectralCentroidNorm) * 0.12f
                isFocusDay -> (1.0f - cand.vocalDensity) * 0.12f + (if (cand.bpm in 95f..128f) 0.10f else 0f)
                else -> 0.08f
            }

            val banditBonus = (banditScores[cand.videoId] ?: 0.5f) * 0.25f

            val total = (0.32f * isoBpmScore) +
                (0.28f * camelotScore) +
                (0.22f * noveltyScore) +
                circadianBonus +
                banditBonus -
                habituationPenalty

            RankedCandidate(
                candidate = cand,
                slotLabel = "Harmonic Match • Next",
                totalScore = total,
                camelotScore = camelotScore,
                noveltyScore = noveltyScore,
                habituationPenalty = habituationPenalty,
            )
        }

        // Order exact 5-card slots:
        // Card 0: Primary Equilibrium (highest combined score)
        // Card 1: Controlled Surprise (same key/BPM band + peak novelty)
        // Card 2: Deep Anchor / Comfort (highest familiarity + harmonic match)
        // Card 3: State Shift / Pivot (deliberate tempo/energy lift)
        // Card 4: Active Probe / Discovery (lowest familiarity / unseen exploration)
        val remaining = scored.sortedByDescending { it.totalScore }.toMutableList()
        val deck = mutableListOf<RankedCandidate>()

        fun popAndTag(selector: (List<RankedCandidate>) -> RankedCandidate, label: String) {
            if (remaining.isEmpty()) return
            val picked = selector(remaining)
            remaining.remove(picked)
            deck.add(picked.copy(slotLabel = label))
        }

        popAndTag({ it.first() }, "Harmonic Match • Next")
        popAndTag({ list -> list.maxBy { it.noveltyScore + it.camelotScore * 0.5f - it.habituationPenalty } }, "Fresh Twist • Next")
        popAndTag({ list -> list.maxBy { it.candidate.familiarity + it.camelotScore * 0.5f } }, "Comfort Anchor • Next")
        popAndTag({ list -> list.maxBy { abs(it.candidate.bpm - currentBpm) } }, "Tempo Lift • Next")
        popAndTag({ list -> list.minBy { it.candidate.familiarity } }, "Discovery • Next")

        return deck
    }

    /**
     * Camelot Wheel harmonic compatibility in `[0.0, 1.0]`:
     * - Same key (e.g. 8A == 8A): 1.0
     * - Adjacent ±1 step (e.g. 8A -> 9A / 7A) or Relative Major/Minor (8A <-> 8B): 0.88
     * - Energy leap ±2 steps: 0.58
     * - Distant key: 0.20
     */
    fun camelotCompatibility(a: String, b: String): Float {
        val pa = parseCamelot(a) ?: return 0.5f
        val pb = parseCamelot(b) ?: return 0.5f
        if (pa == pb) return 1.0f
        val rawDiff = abs(pa.first - pb.first)
        val ringDist = minOf(rawDiff, 12 - rawDiff)
        return when {
            ringDist == 0 && pa.second != pb.second -> 0.88f // Relative major/minor
            ringDist == 1 && pa.second == pb.second -> 0.88f // Adjacent fifth/fourth
            ringDist == 1 && pa.second != pb.second -> 0.65f
            ringDist == 2 && pa.second == pb.second -> 0.58f
            else -> 0.20f
        }
    }

    private fun parseCamelot(code: String): Pair<Int, Char>? {
        val trimmed = code.trim().uppercase()
        if (trimmed.length < 2) return null
        val letter = trimmed.last()
        if (letter != 'A' && letter != 'B') return null
        val num = trimmed.dropLast(1).toIntOrNull() ?: return null
        if (num !in 1..12) return null
        return num to letter
    }

    private fun computeAcousticDistance(currentBpm: Float, currentCamelot: String, cand: AcousticCandidate): Float {
        val bpmDist = (abs(cand.bpm - currentBpm) / 50f).coerceIn(0f, 1f)
        val keyDist = 1.0f - camelotCompatibility(currentCamelot, cand.camelotCode)
        val noveltyComponent = 1.0f - cand.familiarity
        return (0.40f * bpmDist + 0.35f * keyDist + 0.25f * noveltyComponent).coerceIn(0f, 1f)
    }
}
