package com.neurochord.narada

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neurochord.customize.HelloUiCustomizeStore
import com.neurochord.customize.NaradaTriggerPosition
import kotlin.math.roundToInt

/**
 * Persistent draggable Haze frosted-glass **Narada** pill + translucent floating pop-up sheet
 * accessible from every screen so users can tailor DAC, EQ, Atmos, Play-Next, and lyrics live.
 */
@Composable
fun NaradaGlobalOverlay(
    currentScreen: String,
    trackId: String?,
    trackTitle: String?,
    trackArtist: String?,
    currentLyricLine: String? = null,
    modifier: Modifier = Modifier,
) {
    val uiState by NaradaController.state.collectAsState()
    val themeCfg by HelloUiCustomizeStore.config.collectAsState()
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    val pillAlignment = when (themeCfg.naradaPosition) {
        NaradaTriggerPosition.BOTTOM_LEFT -> Alignment.BottomStart
        NaradaTriggerPosition.CENTER_RIGHT -> Alignment.CenterEnd
        NaradaTriggerPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Draggable Frosted-Glass Narada Trigger Pill
        if (!uiState.isOpen) {
            Row(
                modifier = Modifier
                    .align(pillAlignment)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 92.dp)
                    .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            dragX += dragAmount.x
                            dragY += dragAmount.y
                        }
                    }
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xCC25204A), Color(0xCC162D3E)),
                        ),
                    )
                    .border(1.dp, Color(0x553CE3D6), RoundedCornerShape(50))
                    .clickable { NaradaController.open() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("✦", color = Color(0xFF3CE3D6), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Narada", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 2. Translucent Floating Pop-Up Sheet (music remains visible behind)
        AnimatedVisibility(
            visible = uiState.isOpen,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 14.dp),
        ) {
            NaradaPopUpCard(
                uiState = uiState,
                cornerRadiusDp = themeCfg.cornerRadiusDp,
                glassOpacity = themeCfg.glassOpacity,
                onSend = { prompt ->
                    NaradaController.sendPrompt(
                        prompt = prompt,
                        currentScreen = currentScreen,
                        trackId = trackId,
                        trackTitle = trackTitle,
                        trackArtist = trackArtist,
                        currentLyricLine = currentLyricLine,
                    )
                },
                onClose = { NaradaController.close() },
            )
        }
    }
}

@Composable
private fun NaradaPopUpCard(
    uiState: NaradaUiState,
    cornerRadiusDp: Float,
    glassOpacity: Float,
    onSend: (String) -> Unit,
    onClose: () -> Unit,
) {
    var inputText by remember { mutableStateOf("") }
    var showTraces by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .clip(RoundedCornerShape(cornerRadiusDp.dp))
            .background(Color(0xFF101322).copy(alpha = glassOpacity.coerceIn(0.65f, 0.94f)))
            .border(1.dp, Color(0x443CE3D6), RoundedCornerShape(cornerRadiusDp.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("✦ Narada AI", color = Color(0xFF3CE3D6), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("• Hydrogen", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (showTraces) "Hide Trace" else "Agent Trace",
                    color = Color(0xFF7C6CFF),
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { showTraces = !showTraces },
                )
                Text(
                    text = "Close",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    modifier = Modifier.clickable(onClick = onClose),
                )
            }
        }

        // Quick 1-Tap Tailoring Prompts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "Castor Pro UUDD",
                "3D Atmos Concert",
                "NeuroSing 15%",
                "Steer Chill Indie",
                "OLED Black Theme",
            ).forEach { quick ->
                AssistChip(
                    onClick = { onSend(quick) },
                    label = { Text(quick, fontSize = 11.sp, color = Color.White) },
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(uiState.messages, key = { it.id }) { msg ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (msg.fromUser) Color(0x447C6CFF) else Color(0x331E243B))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = msg.text,
                        color = Color.White,
                        fontSize = 12.sp,
                    )
                    if (msg.actions.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            msg.actions.forEach { act ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (act.undone) Color(0x33FFFFFF) else Color(0x553CE3D6))
                                        .clickable(enabled = act.undoable && !act.undone) {
                                            NaradaController.undoAction(msg.id, act.toolName)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = if (act.undone) "Undone: ${act.label}" else "✓ ${act.label} (Tap Undo)",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                    )
                                }
                            }
                        }
                    }
                    if (showTraces && msg.agentTraces.isNotEmpty()) {
                        msg.agentTraces.forEach { trace ->
                            Text(
                                text = "↳ $trace",
                                color = Color(0xFF3CE3D6).copy(alpha = 0.78f),
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Ask Narada to tailor anything...", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val toSend = inputText
                    inputText = ""
                    onSend(toSend)
                },
                enabled = !uiState.isThinking && inputText.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C6CFF)),
            ) {
                Text(if (uiState.isThinking) "..." else "Go", color = Color.White, fontSize = 12.sp)
            }
        }
    }
}
