package com.neurochord.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.neurochord.bandit.PlayNextDeckController

@Immutable
data class AgentInspectorRow(
    val name: String,
    val arch: String,
    val isPermanent: Boolean,
    val trainSteps: Int,
    val lastLoss: Float,
)

/**
 * Native MaterialTheme **Settings -> NeuroChord Intelligence** screen (Deep Analysis & PyTorch
 * Agent Inspector). Zero hardcoded colors; strictly inherits `MaterialTheme.colorScheme`.
 */
@Composable
fun DeepAnalysisInspectorScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val deckState by PlayNextDeckController.state.collectAsState()
    var agents by remember {
        mutableStateOf(
            listOf(
                AgentInspectorRow("skip_gru", "GRU", true, 42, 0.142f),
                AgentInspectorRow("eeg_cnn", "1D-CNN", true, 28, 0.089f),
                AgentInspectorRow("burnout_mlp", "ResidualMLP", true, 35, 0.114f),
                AgentInspectorRow("dsp_tuner_mlp", "ResidualMLP", true, 19, 0.097f),
                AgentInspectorRow("late_night_vibe", "Ephemeral MLP", false, 8, 0.181f),
            ),
        )
    }

    val primaryCol = MaterialTheme.colorScheme.primary
    val tertiaryCol = MaterialTheme.colorScheme.tertiary

    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("NeuroChord Intelligence", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Avg Swipes-to-Accept: ${"%.2f".format(deckState.avgSwipesToAccept)} • Mode: ${deckState.mode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onBack) { Text("Done") }
            }

            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("PyTorch Loss & Epistemic Uncertainty", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Canvas(modifier = Modifier.fillMaxWidth().height(86.dp)) {
                        val lossPts = listOf(0.52f, 0.41f, 0.33f, 0.27f, 0.21f, 0.16f, 0.14f)
                        val uncPts = listOf(0.28f, 0.24f, 0.18f, 0.15f, 0.11f, 0.08f, 0.06f)
                        val step = size.width / (lossPts.size - 1)
                        fun drawCurve(pts: List<Float>, col: Color) {
                            val path = Path()
                            pts.forEachIndexed { idx, v ->
                                val x = idx * step
                                val y = size.height * (1f - v.coerceIn(0.05f, 0.95f))
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path, color = col, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
                        }
                        drawCurve(lossPts, primaryCol)
                        drawCurve(uncPts, tertiaryCol)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Tri-Pool Mix: Anchor 45% • Trajectory 40% • Active Probe 15%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text("Neural Micro-Agents (${agents.size}/8)", style = MaterialTheme.typography.titleSmall)
            agents.forEach { ag ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${ag.name} (${ag.arch})", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Steps: ${ag.trainSteps} • Loss: ${"%.3f".format(ag.lastLoss)} • ${if (ag.isPermanent) "Permanent" else "Ephemeral"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = {
                                    agents = agents.map {
                                        if (it.name == ag.name) {
                                            it.copy(
                                                trainSteps = it.trainSteps + 1,
                                                lastLoss = (it.lastLoss * 0.92f).coerceAtLeast(0.02f),
                                            )
                                        } else {
                                            it
                                        }
                                    }
                                },
                            ) { Text("Retrain") }
                            if (!ag.isPermanent) {
                                OutlinedButton(onClick = { agents = agents.filterNot { it.name == ag.name } }) {
                                    Text("Dispose")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
