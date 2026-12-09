package com.neurochord.narada

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Native Material 3 `ModalBottomSheet` for **Narada** (invoked from the Now Playing monochrome
 * sparkle icon or lyric long-press). Strictly inherits `MaterialTheme.colorScheme` and
 * `MaterialTheme.typography` with zero floating pills or hardcoded colors.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NaradaModalSheet(
    currentScreen: String,
    trackId: String?,
    trackTitle: String?,
    trackArtist: String?,
    initialPrompt: String = "",
    currentLyricLine: String? = null,
    onDismiss: () -> Unit,
    onOpenIntelligence: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uiState by NaradaController.state.collectAsState()
    var inputText by remember(initialPrompt) { mutableStateOf(initialPrompt) }
    var showTraces by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Narada",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Audio, Hardware & Mood Copilot",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showTraces = !showTraces }) {
                        Text(
                            text = if (showTraces) "Hide Trace" else "Trace",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    IconButton(
                        onClick = {
                            onDismiss()
                            onOpenIntelligence()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "NeuroChord Intelligence",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Quick 1-Tap Native Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "Castor Pro UUDD",
                    "3D Atmos Studio",
                    "NeuroSing 15%",
                    "Steer Indie Acoustic",
                    "Explain this lyric",
                ).forEach { quick ->
                    AssistChip(
                        onClick = {
                            NaradaController.sendPrompt(
                                prompt = quick,
                                currentScreen = currentScreen,
                                trackId = trackId,
                                trackTitle = trackTitle,
                                trackArtist = trackArtist,
                                currentLyricLine = currentLyricLine,
                            )
                        },
                        label = { Text(quick, style = MaterialTheme.typography.labelMedium) },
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
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (msg.fromUser) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (msg.fromUser) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            if (msg.actions.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    msg.actions.forEach { act ->
                                        AssistChip(
                                            onClick = {
                                                if (act.undoable && !act.undone) {
                                                    NaradaController.undoAction(msg.id, act.toolName)
                                                }
                                            },
                                            label = {
                                                Text(
                                                    text = if (act.undone) "Undone: ${act.label}" else "${act.label} • Undo",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            if (showTraces && msg.agentTraces.isNotEmpty()) {
                                msg.agentTraces.forEach { trace ->
                                    Text(
                                        text = trace,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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
                    placeholder = { Text("Ask Narada...", style = MaterialTheme.typography.bodyMedium) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val toSend = inputText
                        inputText = ""
                        NaradaController.sendPrompt(
                            prompt = toSend,
                            currentScreen = currentScreen,
                            trackId = trackId,
                            trackTitle = trackTitle,
                            trackArtist = trackArtist,
                            currentLyricLine = currentLyricLine,
                        )
                    },
                    enabled = !uiState.isThinking && inputText.isNotBlank(),
                ) {
                    Text(if (uiState.isThinking) "..." else "Send")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
