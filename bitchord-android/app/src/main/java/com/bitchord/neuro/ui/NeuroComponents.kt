package com.bitchord.neuro.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchord.neuro.BrainwaveVectorDto
import com.bitchord.neuro.NeuroHub
import com.bitchord.neuro.SentimentResponseDto
import com.bitchord.synth.EntrainmentOutputMode
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.StemGains
import com.bitchord.synth.SynthPreset
import com.bitchord.synth.UniqueFeelTarget
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeChild
import kotlin.math.roundToInt

private val NeuroAccent = Color(0xFF7C6CFF)
private val NeuroCyan = Color(0xFF3CE3D6)
private val NeuroAmber = Color(0xFFFFB547)
private val NeuroGlassBg = Color(0xCC121420)
private val NeuroBorder = Color(0x33FFFFFF)

/**
 * Subtle frosted-glass Sentiment Pill for the Now Playing header, showing the fused
 * multimodal emotion (e.g. Cathartic, Euphoric, Bittersweet) and lyric/sound dissonance dot.
 */
@Composable
fun NeuroSentimentPill(
    sentiment: SentimentResponseDto?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val label = sentiment?.pillLabel ?: "NeuroSynth"
    val dissonance = sentiment?.dissonanceScore ?: 0f
    val highDissonance = dissonance >= 0.50f

    val baseMod = modifier
        .clip(RoundedCornerShape(50))
        .let { m -> if (hazeState != null) m.hazeChild(state = hazeState) else m }
        .background(Color(0x66161826))
        .border(1.dp, if (highDissonance) NeuroAmber.copy(alpha = 0.7f) else NeuroBorder, RoundedCornerShape(50))
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp)

    Row(
        modifier = baseMod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (highDissonance) NeuroAmber else NeuroCyan),
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (highDissonance) {
            Text(
                text = "⚡ ${(dissonance * 100).roundToInt()}%",
                color = NeuroAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * Animated 5-Band Brainwave Visualizer (Delta -> Gamma) comparing Estimated Current State
 * vs. Target State from the Iso-Principle controller.
 */
@Composable
fun BrainwaveVisualizer5Band(
    current: BrainwaveVectorDto,
    target: BrainwaveVectorDto,
    estimationMode: String,
    modifier: Modifier = Modifier,
) {
    val bands = listOf(
        Triple("Delta", current.delta, target.delta),
        Triple("Theta", current.theta, target.theta),
        Triple("Alpha", current.alpha, target.alpha),
        Triple("Beta", current.beta, target.beta),
        Triple("Gamma", current.gamma, target.gamma),
    )
    val colors = listOf(
        Color(0xFF5B6BFF),
        Color(0xFF9B6BFF),
        Color(0xFF3CE3D6),
        Color(0xFFFFB547),
        Color(0xFFFF5E99),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x55181B2C))
            .border(1.dp, NeuroBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Cortical State vs. Target",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = estimationMode,
                color = NeuroCyan,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom,
        ) {
            bands.forEachIndexed { idx, (name, curVal, tgtVal) ->
                val animCur by animateFloatAsState(
                    targetValue = curVal.coerceIn(0.04f, 1f),
                    animationSpec = tween(durationMillis = 450),
                    label = "cur_$name",
                )
                val animTgt by animateFloatAsState(
                    targetValue = tgtVal.coerceIn(0.04f, 1f),
                    animationSpec = tween(durationMillis = 450),
                    label = "tgt_$name",
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.height(58.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height((animCur * 56f).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(colors[idx]),
                        )
                        Box(
                            modifier = Modifier
                                .width(6.dp)
                                .height((animTgt * 56f).dp)
                                .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                .background(Color.White.copy(alpha = 0.40f)),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = name,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                    )
                }
            }
        }
    }
}

/**
 * Haze frosted-glass AI Synth & Mood Pilot Bottom Sheet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiSynthMoodPilotBottomSheet(
    trackId: String,
    trackTitle: String,
    trackArtist: String,
    onDismiss: () -> Unit,
    onOpenTasteLab: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val synthState by NeuroSynthController.state.collectAsState()
    val sentiment by NeuroHub.currentSentiment.collectAsState()
    val brainwave by NeuroHub.brainwaveState.collectAsState()
    val targetBands by NeuroHub.targetBands.collectAsState()
    val remixStatus by NeuroHub.cloudRemixStatus.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NeuroGlassBg,
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "NeuroChord AI Synth & Pilot",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${synthState.qnnBackendLabel} • ${
                            if (synthState.entrainmentMode == EntrainmentOutputMode.BINAURAL) "Binaural Headphones"
                            else "Isochronic Speaker"
                        }",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                    )
                }
                OutlinedButton(onClick = {
                    onDismiss()
                    onOpenTasteLab()
                }) {
                    Text("Taste Lab", fontSize = 12.sp, color = NeuroCyan)
                }
            }

            // 5-Band Brainwave Visualizer
            BrainwaveVisualizer5Band(
                current = brainwave.bands,
                target = targetBands,
                estimationMode = brainwave.estimationMode,
            )

            // AI Synth Mode Preset Chips
            Text("AI Synth Preset", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SynthPreset.entries.forEach { preset ->
                    val selected = synthState.preset == preset
                    FilterChip(
                        selected = selected,
                        onClick = { NeuroSynthController.selectPreset(preset) },
                        label = { Text(preset.displayName, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeuroAccent,
                            selectedLabelColor = Color.White,
                            containerColor = Color(0x4422253A),
                            labelColor = Color.White.copy(alpha = 0.85f),
                        ),
                    )
                }
            }

            // 4-Stem Gain Sliders
            Text("4-Stem Matrix (QNN / DSP)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            val stems = synthState.stemGains
            StemSliderRow("Vocals", stems.vocals) { NeuroSynthController.setStemGains(stems.copy(vocals = it)) }
            StemSliderRow("Drums", stems.drums) { NeuroSynthController.setStemGains(stems.copy(drums = it)) }
            StemSliderRow("Bass", stems.bass) { NeuroSynthController.setStemGains(stems.copy(bass = it)) }
            StemSliderRow("Other", stems.other) { NeuroSynthController.setStemGains(stems.copy(other = it)) }

            // Feel Something Unique Dial
            Text("Feel Something Unique", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UniqueFeelTarget.entries.forEach { feel ->
                    val active = synthState.targetFeel == feel
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (active) {
                                    Brush.linearGradient(listOf(NeuroAccent, Color(0xFF4F46E5)))
                                } else {
                                    Brush.linearGradient(listOf(Color(0x44242840), Color(0x441B1E30)))
                                },
                            )
                            .border(1.dp, if (active) NeuroCyan else NeuroBorder, RoundedCornerShape(14.dp))
                            .clickable { NeuroHub.onTargetFeelChanged(feel) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(feel.displayName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(feel.subtitle, color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp)
                    }
                }
            }

            // Autonomous Mood Pilot Toggle + Entrainment Hz
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x44202438))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Autonomous Mood Pilot", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Steers next track at 70% completion (${synthState.entrainmentHz} Hz @ ${synthState.entrainmentMixDb} dB)",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                    )
                }
                Switch(
                    checked = synthState.moodPilotEnabled,
                    onCheckedChange = { enabled ->
                        NeuroSynthController.setMoodPilotEnabled(enabled)
                        if (enabled) {
                            NeuroSynthController.setEntrainment(enabled = true)
                        }
                    },
                )
            }

            // One-tap Cloud Re-Instrument
            Button(
                onClick = { NeuroHub.triggerCloudRemix(trackId, trackTitle, trackArtist) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NeuroAccent),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Cloud Re-Instrument (HTDemucs + MusicGen)", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            if (!remixStatus.isNullOrBlank()) {
                Text(
                    text = remixStatus ?: "",
                    color = NeuroCyan,
                    fontSize = 12.sp,
                )
            }
            if (sentiment != null) {
                Text(
                    text = "Sentiment: ${sentiment!!.pillLabel} • ${sentiment!!.inferredUserMood}",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun StemSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            modifier = Modifier.width(56.dp),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = 0.0f..2.0f,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = NeuroCyan,
                activeTrackColor = NeuroAccent,
                inactiveTrackColor = Color.White.copy(alpha = 0.2f),
            ),
        )
        Text(
            text = "${(value * 100).roundToInt()}%",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 11.sp,
            modifier = Modifier.width(40.dp),
        )
    }
}
