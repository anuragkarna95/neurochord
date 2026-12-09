package com.neurochord.customize

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neurochord.deeplink.DeepLinkRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

@Immutable
enum class HelloColorEngine(val label: String) {
    DYNAMIC_ALBUM_ART("Dynamic Album Art"),
    MATERIAL_YOU("Material You"),
    OLED_PITCH_BLACK("OLED Pitch-Black"),
}

@Immutable
enum class NaradaTriggerPosition(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    CENTER_RIGHT("Mid-Right Edge"),
}

@Immutable
data class HomeWidgetSlot(
    val id: String,
    val title: String,
    val visible: Boolean = true,
    val spanWide: Boolean = true,
)

@Immutable
data class HelloUiThemeConfig(
    val colorEngine: HelloColorEngine = HelloColorEngine.DYNAMIC_ALBUM_ART,
    val hazeBlurDp: Float = 22f,
    val cornerRadiusDp: Float = 20f,
    val glassOpacity: Float = 0.72f,
    val equalizerEnabled: Boolean = true,
    val equalizerOpacity: Float = 0.14f,
    val naradaPosition: NaradaTriggerPosition = NaradaTriggerPosition.BOTTOM_RIGHT,
    val homeWidgets: List<HomeWidgetSlot> = defaultHomeWidgets(),
) {
    companion object {
        fun defaultHomeWidgets(): List<HomeWidgetSlot> = listOf(
            HomeWidgetSlot("daylist", "NeuroStream Daylist", true, true),
            HomeWidgetSlot("forged_for_you", "Forged For You (NeuroForge)", true, true),
            HomeWidgetSlot("mood_pilot", "Mood Pilot Dial", true, false),
            HomeWidgetSlot("audio_fx_dac", "Audio FX, DAC & Atmos Quick-Bar", true, true),
            HomeWidgetSlot("neural_strip", "Neural Agents & Deep Analysis Strip", true, true),
            HomeWidgetSlot("continue_listening", "Continue Listening", true, false),
            HomeWidgetSlot("pinned_playlists", "Pinned Playlists", true, true),
        )
    }
}

object HelloUiCustomizeStore {
    private val _config = MutableStateFlow(HelloUiThemeConfig())
    val config: StateFlow<HelloUiThemeConfig> = _config.asStateFlow()

    fun update(transform: (HelloUiThemeConfig) -> HelloUiThemeConfig) {
        _config.update(transform)
    }

    fun moveWidgetUp(id: String) {
        _config.update { cfg ->
            val list = cfg.homeWidgets.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx > 0) {
                val item = list.removeAt(idx)
                list.add(idx - 1, item)
            }
            cfg.copy(homeWidgets = list)
        }
    }

    fun toggleWidgetVisibility(id: String) {
        _config.update { cfg ->
            cfg.copy(
                homeWidgets = cfg.homeWidgets.map {
                    if (it.id == id) it.copy(visible = !it.visible) else it
                },
            )
        }
    }

    fun toggleWidgetSize(id: String) {
        _config.update { cfg ->
            cfg.copy(
                homeWidgets = cfg.homeWidgets.map {
                    if (it.id == id) it.copy(spanWide = !it.spanWide) else it
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HelloUiPersonalizeSheet(
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cfg by HelloUiCustomizeStore.config.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (cfg.colorEngine == HelloColorEngine.OLED_PITCH_BLACK) {
            Color(0xF2000000)
        } else {
            Color(0xE6121420)
        },
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Personalize NeuroChord (Hello UI)",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )

            // Color Engine
            Text("Color Engine", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HelloColorEngine.entries.forEach { engine ->
                    FilterChip(
                        selected = cfg.colorEngine == engine,
                        onClick = { HelloUiCustomizeStore.update { it.copy(colorEngine = engine) } },
                        label = { Text(engine.label, fontSize = 12.sp) },
                    )
                }
            }

            // Sliders: Haze Blur, Corner Radius, Glass Opacity, Equalizer Opacity
            PersonalizeSlider("Haze Blur", cfg.hazeBlurDp, 4f..40f, "${cfg.hazeBlurDp.roundToInt()} dp") { v ->
                HelloUiCustomizeStore.update { it.copy(hazeBlurDp = v) }
            }
            PersonalizeSlider("Corner Radius", cfg.cornerRadiusDp, 8f..32f, "${cfg.cornerRadiusDp.roundToInt()} dp") { v ->
                HelloUiCustomizeStore.update { it.copy(cornerRadiusDp = v) }
            }
            PersonalizeSlider("Glass Opacity", cfg.glassOpacity, 0.35f..0.95f, "${(cfg.glassOpacity * 100).roundToInt()}%") { v ->
                HelloUiCustomizeStore.update { it.copy(glassOpacity = v) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Faded Background Equalizer", color = Color.White, fontSize = 13.sp)
                Switch(
                    checked = cfg.equalizerEnabled,
                    onCheckedChange = { on -> HelloUiCustomizeStore.update { it.copy(equalizerEnabled = on) } },
                )
            }
            if (cfg.equalizerEnabled) {
                PersonalizeSlider(
                    "Equalizer Opacity",
                    cfg.equalizerOpacity,
                    0.06f..0.22f,
                    "${(cfg.equalizerOpacity * 100).roundToInt()}%",
                ) { v ->
                    HelloUiCustomizeStore.update { it.copy(equalizerOpacity = v) }
                }
            }

            // Narada Trigger Position
            Text("Narada Pill Position", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NaradaTriggerPosition.entries.forEach { pos ->
                    FilterChip(
                        selected = cfg.naradaPosition == pos,
                        onClick = { HelloUiCustomizeStore.update { it.copy(naradaPosition = pos) } },
                        label = { Text(pos.label, fontSize = 12.sp) },
                    )
                }
            }

            // Home Widgets Layout Editor
            Text("Home Widgets (Reorder / Resize)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            cfg.homeWidgets.forEach { slot ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x3324283D))
                        .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(slot.title, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { HelloUiCustomizeStore.toggleWidgetSize(slot.id) }) {
                        Text(if (slot.spanWide) "2x" else "1x", fontSize = 11.sp, color = Color(0xFF3CE3D6))
                    }
                    Switch(
                        checked = slot.visible,
                        onCheckedChange = { HelloUiCustomizeStore.toggleWidgetVisibility(slot.id) },
                    )
                }
            }

            // Phase 5.5: 1-Tap Default Link Handler Button
            Button(
                onClick = {
                    runCatching { ctx.startActivity(DeepLinkRouter.createOpenByDefaultSettingsIntent(ctx)) }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C6CFF)),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Open Music Links in NeuroChord (Default Handler)", color = Color.White, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PersonalizeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
            Text(readout, color = Color(0xFF3CE3D6), fontSize = 12.sp)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
