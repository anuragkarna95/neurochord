package com.neurochord.ui.neuroforge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.neurochord.audio.hardware.HardwareAudioDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

@Immutable
data class ForgedTrackUi(
    val trackId: String,
    val title: String,
    val vibeSeed: String,
    val bpm: Int,
    val musicalKey: String,
    val brainwaveBand: String,
    val regimeId: Int,
    val tasteMatchPct: Float,
    val cachedLocally: Boolean = true,
)

@Immutable
data class NeuroForgeUiState(
    val isForging: Boolean = false,
    val tracks: List<ForgedTrackUi> = defaultForgedTracks(),
) {
    companion object {
        fun defaultForgedTracks(): List<ForgedTrackUi> = listOf(
            ForgedTrackUi(
                trackId = "nf_seed_1",
                title = "NeuroForge • Lucid Castor Drift",
                vibeSeed = "Lucid Nostalgia",
                bpm = 86,
                musicalKey = "D minor",
                brainwaveBand = "Theta 6 Hz",
                regimeId = 7,
                tasteMatchPct = 94.2f,
            ),
            ForgedTrackUi(
                trackId = "nf_seed_2",
                title = "NeuroForge • Horizon Hyper-Flow",
                vibeSeed = "Hyper-Flow",
                bpm = 122,
                musicalKey = "F# minor",
                brainwaveBand = "Gamma 38 Hz",
                regimeId = 19,
                tasteMatchPct = 91.6f,
            ),
        )
    }
}

object NeuroForgeController {
    private val _state = MutableStateFlow(NeuroForgeUiState())
    val state: StateFlow<NeuroForgeUiState> = _state.asStateFlow()

    private var counter = 3

    fun forgeSimilar(seed: ForgedTrackUi) {
        val nextId = "nf_gen_${counter++}"
        val forged = seed.copy(
            trackId = nextId,
            title = "NeuroForge • ${seed.vibeSeed} #${counter - 1}",
            bpm = (seed.bpm + 2).coerceIn(66, 138),
            tasteMatchPct = (seed.tasteMatchPct + 0.8f).coerceAtMost(98.4f),
        )
        _state.update { it.copy(tracks = listOf(forged) + it.tracks) }
    }

    fun mutateVibe(seed: ForgedTrackUi) {
        val nextId = "nf_mut_${counter++}"
        val nextRegime = (seed.regimeId + 5) % 32
        val mutated = ForgedTrackUi(
            trackId = nextId,
            title = "NeuroForge • Regime #$nextRegime",
            vibeSeed = "Cosmic Awe",
            bpm = (seed.bpm + 10).coerceIn(72, 136),
            musicalKey = "A Dorian",
            brainwaveBand = "Gamma 40 Hz",
            regimeId = nextRegime,
            tasteMatchPct = 89.5f,
        )
        _state.update { it.copy(tracks = listOf(mutated) + it.tracks) }
    }
}

/**
 * Native MaterialTheme NeuroForge section displaying Best-of-N Taste-Optimized synthetic tracks.
 */
@Composable
fun NeuroForgeScreen(
    onBack: () -> Unit,
    onOpenDeepAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by NeuroForgeController.state.collectAsState()
    val hw by HardwareAudioDetector.activeProfile.collectAsState()

    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("NeuroForge", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Mastered for ${hw.dacName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenDeepAnalysis) { Text("Intelligence") }
                    OutlinedButton(onClick = onBack) { Text("Done") }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(uiState.tracks, key = { it.trackId }) { track ->
                    ForgedTrackCard(
                        track = track,
                        onForgeSimilar = { NeuroForgeController.forgeSimilar(track) },
                        onMutateVibe = { NeuroForgeController.mutateVibe(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ForgedTrackCard(
    track: ForgedTrackUi,
    onForgeSimilar: () -> Unit,
    onMutateVibe: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProceduralVqVaeArt(
                    regimeId = track.regimeId,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(MaterialTheme.shapes.medium),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${track.bpm} BPM • ${track.musicalKey} • ${track.brainwaveBand}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${track.tasteMatchPct.roundToInt()}% Taste Match" +
                            if (track.cachedLocally) " • Cached" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = onForgeSimilar, modifier = Modifier.weight(1f)) {
                    Text("Forge Similar")
                }
                OutlinedButton(onClick = onMutateVibe, modifier = Modifier.weight(1f)) {
                    Text("Mutate Vibe")
                }
            }
        }
    }
}

@Composable
private fun ProceduralVqVaeArt(
    regimeId: Int,
    modifier: Modifier = Modifier,
) {
    val c1 = MaterialTheme.colorScheme.primary
    val c2 = MaterialTheme.colorScheme.tertiary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Canvas(modifier = modifier) {
        drawRect(Brush.linearGradient(listOf(c1, c2)))
        val offsetFactor = ((regimeId % 5) * 0.12f) + 0.25f
        drawCircle(
            color = onPrimary.copy(alpha = 0.22f),
            radius = size.minDimension * 0.30f,
            center = Offset(size.width * offsetFactor, size.height * 0.38f),
        )
    }
}
