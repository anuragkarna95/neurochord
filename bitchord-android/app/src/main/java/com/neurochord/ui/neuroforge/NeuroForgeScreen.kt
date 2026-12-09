package com.neurochord.ui.neuroforge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
            title = "NeuroForge • Mutated Regime #$nextRegime",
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
 * Major NeuroForge section displaying Best-of-N Taste-Optimized synthetic tracks with
 * procedural VQ-VAE-tinted artwork, `% Taste Match` pills, acoustic tags, and Forge/Mutate buttons.
 */
@Composable
fun NeuroForgeScreen(
    onBack: () -> Unit,
    onOpenDeepAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by NeuroForgeController.state.collectAsState()
    val hw by HardwareAudioDetector.activeProfile.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0C0E17))
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("NeuroForge", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Best-of-N Synthetic Music • Mastered for ${hw.dacName}",
                    color = Color(0xFF3CE3D6),
                    fontSize = 11.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenDeepAnalysis) {
                    Text("Agents", color = Color(0xFF7C6CFF), fontSize = 11.sp)
                }
                OutlinedButton(onClick = onBack) {
                    Text("Done", color = Color(0xFF3CE3D6), fontSize = 11.sp)
                }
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

@Composable
private fun ForgedTrackCard(
    track: ForgedTrackUi,
    onForgeSimilar: () -> Unit,
    onMutateVibe: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xCC161A2C))
            .border(1.dp, Color(0x333CE3D6), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Procedural VQ-VAE-tinted album artwork
            ProceduralVqVaeArt(
                regimeId = track.regimeId,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "${track.bpm} BPM • ${track.musicalKey} • ${track.brainwaveBand} • Regime #${track.regimeId}",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x443CE3D6))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "${track.tasteMatchPct.roundToInt()}% Taste Match",
                            color = Color(0xFF3CE3D6),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (track.cachedLocally) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x337C6CFF))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("FLAC/Opus Cached", color = Color.White, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onForgeSimilar,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C6CFF)),
            ) {
                Text("Forge Similar", color = Color.White, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onMutateVibe,
                modifier = Modifier.weight(1f),
            ) {
                Text("Mutate Vibe", color = Color(0xFF3CE3D6), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ProceduralVqVaeArt(
    regimeId: Int,
    modifier: Modifier = Modifier,
) {
    val hueShift = (regimeId * 37) % 360
    val c1 = Color.hsl(hueShift.toFloat(), 0.72f, 0.45f)
    val c2 = Color.hsl(((hueShift + 110) % 360).toFloat(), 0.78f, 0.35f)
    Canvas(modifier = modifier) {
        drawRect(Brush.linearGradient(listOf(c1, c2)))
        drawCircle(
            color = Color.White.copy(alpha = 0.25f),
            radius = size.minDimension * 0.32f,
            center = Offset(size.width * 0.65f, size.height * 0.35f),
        )
    }
}
