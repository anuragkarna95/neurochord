package com.bitchord.neuro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchord.neuro.NeuroHub
import com.bitchord.neuro.NeuroSettings
import com.bitchord.neuro.NeuroTasteVectorDto
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val LabBg = Color(0xFF0D0F18)
private val LabCard = Color(0xCC171A2B)
private val LabAccent = Color(0xFF7C6CFF)
private val LabCyan = Color(0xFF3CE3D6)
private val LabAmber = Color(0xFFFFB547)

/**
 * Neuro-Taste Lab screen displaying:
 * 1. Psychoacoustic Circumplex / MUSIC Radar Chart
 * 2. Daily/Weekly Emotional Trajectory Timeline
 * 3. Dopamine Peak & Hedonic Satiation Burnout Feed with one-tap "Refresh with AI Synth"
 * 4. Encrypted Settings for Backend Base URL, Colab Remix URL, and Gemini API Key.
 */
@Composable
fun NeuroTasteLabScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile by NeuroHub.tasteProfile.collectAsState()
    val brainwave by NeuroHub.brainwaveState.collectAsState()
    val targetBands by NeuroHub.targetBands.collectAsState()
    val config by NeuroSettings.config.collectAsState()

    var backendUrl by remember(config.backendBaseUrl) { mutableStateOf(config.backendBaseUrl) }
    var colabUrl by remember(config.colabRemixUrl) { mutableStateOf(config.colabRemixUrl) }
    var apiKey by remember(config.geminiApiKey) { mutableStateOf(config.geminiApiKey) }
    var savedBanner by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        NeuroHub.refreshTasteProfileNow()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LabBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "Neuro-Taste Lab",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = profile.circadianSummary.ifBlank { "Huron ITPRA & MUSIC Psychoacoustic Profile" },
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 12.sp,
                )
            }
            OutlinedButton(onClick = onBack) {
                Text("Done", color = LabCyan, fontSize = 12.sp)
            }
        }

        // 1. Psychoacoustic Radar Chart
        LabCardContainer(title = "Psychoacoustic MUSIC Radar") {
            PsychoacousticRadarChart(
                vector = profile.neuroTasteVector,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Arousal: ${(profile.neuroTasteVector.arousalPreference * 100).roundToInt()}%",
                    color = LabCyan,
                    fontSize = 11.sp,
                )
                Text(
                    "Valence: ${(profile.neuroTasteVector.valencePreference * 100).roundToInt()}%",
                    color = LabAccent,
                    fontSize = 11.sp,
                )
                Text(
                    "Novelty: ${(profile.neuroTasteVector.noveltySeeking * 100).roundToInt()}%",
                    color = LabAmber,
                    fontSize = 11.sp,
                )
            }
        }

        // 2. Emotional Trajectory & Cortical Band State
        LabCardContainer(title = "Emotional Trajectory (7-Day Arousal / Valence)") {
            EmotionalTrajectoryChart(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
            )
            Spacer(Modifier.height(10.dp))
            BrainwaveVisualizer5Band(
                current = brainwave.bands,
                target = targetBands,
                estimationMode = brainwave.estimationMode,
            )
        }

        // 3. Dopamine Peaks & Hedonic Satiation Burnout Feed
        LabCardContainer(title = "Dopamine & Burnout Feed") {
            if (profile.dopaminePeakTrackIds.isNotEmpty()) {
                Text(
                    text = "Peak Reward Tracks: ${profile.dopaminePeakTrackIds.joinToString(", ")}",
                    color = LabCyan,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (profile.burnoutAlerts.isEmpty()) {
                Text(
                    text = "No hedonic satiation alerts yet. Play velocity and skip latency are tracked silently as you listen.",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                )
            } else {
                profile.burnoutAlerts.forEach { alert ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33FFB547))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${alert.title} — ${alert.artist}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Satiation ${(alert.satiationScore * 100).roundToInt()}% • ${alert.reason}",
                                color = LabAmber,
                                fontSize = 11.sp,
                            )
                        }
                        Button(
                            onClick = {
                                NeuroSynthController.selectPreset(
                                    SynthPreset.fromName(alert.recommendedRefreshMode),
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LabAccent),
                        ) {
                            Text("Refresh with AI Synth", fontSize = 11.sp, color = Color.White)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 4. Encrypted Settings
        LabCardContainer(title = "NeuroChord Backend & Keys (Encrypted)") {
            OutlinedTextField(
                value = backendUrl,
                onValueChange = { backendUrl = it; savedBanner = false },
                label = { Text("Backend Base URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = colabUrl,
                onValueChange = { colabUrl = it; savedBanner = false },
                label = { Text("Optional Colab Remix Worker URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it; savedBanner = false },
                label = { Text("Gemini API Key (EncryptedSharedPreferences)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    NeuroSettings.update(backendUrl, colabUrl, apiKey)
                    savedBanner = true
                    NeuroHub.refreshTasteProfileNow()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = LabAccent),
            ) {
                Text("Save Encrypted Settings", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            if (savedBanner) {
                Spacer(Modifier.height(6.dp))
                Text("Saved securely to EncryptedSharedPreferences.", color = LabCyan, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LabCardContainer(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(LabCard)
            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun PsychoacousticRadarChart(
    vector: NeuroTasteVectorDto,
    modifier: Modifier = Modifier,
) {
    val axes = listOf(
        vector.mellow,
        vector.unpretentious,
        vector.sophisticated,
        vector.intense,
        vector.contemporary,
        vector.depth,
    )
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = min(cx, cy) * 0.80f
        val count = axes.size

        // Concentric grid rings
        for (ring in 1..4) {
            val r = radius * (ring / 4f)
            val ringPath = Path()
            for (i in 0 until count) {
                val angle = (2.0 * PI * i / count) - PI / 2.0
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
            }
            ringPath.close()
            drawPath(ringPath, color = Color.White.copy(alpha = 0.14f), style = Stroke(width = 1.2f))
        }

        // Spokes
        for (i in 0 until count) {
            val angle = (2.0 * PI * i / count) - PI / 2.0
            drawLine(
                color = Color.White.copy(alpha = 0.16f),
                start = Offset(cx, cy),
                end = Offset(cx + (radius * cos(angle)).toFloat(), cy + (radius * sin(angle)).toFloat()),
                strokeWidth = 1.2f,
            )
        }

        // Data polygon
        val dataPath = Path()
        for (i in 0 until count) {
            val v = axes[i].coerceIn(0.05f, 1.0f)
            val angle = (2.0 * PI * i / count) - PI / 2.0
            val x = cx + (radius * v * cos(angle)).toFloat()
            val y = cy + (radius * v * sin(angle)).toFloat()
            if (i == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
        }
        dataPath.close()
        drawPath(dataPath, color = LabAccent.copy(alpha = 0.35f))
        drawPath(dataPath, color = LabCyan, style = Stroke(width = 3f))
    }
}

@Composable
private fun EmotionalTrajectoryChart(
    modifier: Modifier = Modifier,
) {
    val arousalPoints = listOf(0.35f, 0.52f, 0.78f, 0.64f, 0.45f, 0.72f, 0.58f)
    val valencePoints = listOf(0.55f, 0.48f, 0.62f, 0.80f, 0.74f, 0.66f, 0.82f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stepX = w / (arousalPoints.size - 1).coerceAtLeast(1)

        fun drawCurve(pts: List<Float>, color: Color) {
            val path = Path()
            pts.forEachIndexed { idx, v ->
                val x = idx * stepX
                val y = h * (1f - v.coerceIn(0.05f, 0.95f))
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = color, style = Stroke(width = 4f, cap = StrokeCap.Round))
        }

        drawCurve(arousalPoints, LabAmber)
        drawCurve(valencePoints, LabCyan)
    }
}
