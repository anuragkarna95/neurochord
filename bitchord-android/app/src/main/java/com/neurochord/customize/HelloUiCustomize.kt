package com.neurochord.customize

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
data class HomeSectionSlot(
    val id: String,
    val title: String,
    val visible: Boolean = true,
)

@Immutable
data class HelloUiThemeConfig(
    val colorEngine: HelloColorEngine = HelloColorEngine.DYNAMIC_ALBUM_ART,
    val hazeBlurDp: Float = 20f,
    val cornerRadiusDp: Float = 18f,
    val equalizerEnabled: Boolean = true,
    val equalizerOpacity: Float = 0.06f,
    val homeSections: List<HomeSectionSlot> = defaultHomeSections(),
) {
    companion object {
        fun defaultHomeSections(): List<HomeSectionSlot> = listOf(
            HomeSectionSlot("neurostream", "NeuroStream Daylist", true),
            HomeSectionSlot("neuroforge", "Forged For You (NeuroForge)", true),
            HomeSectionSlot("continue_listening", "Continue Listening", true),
            HomeSectionSlot("pinned_playlists", "Pinned Playlists", true),
        )
    }
}

object HelloUiCustomizeStore {
    private val _config = MutableStateFlow(HelloUiThemeConfig())
    val config: StateFlow<HelloUiThemeConfig> = _config.asStateFlow()

    fun update(transform: (HelloUiThemeConfig) -> HelloUiThemeConfig) {
        _config.update(transform)
    }

    fun moveSectionUp(id: String) {
        _config.update { cfg ->
            val list = cfg.homeSections.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx > 0) {
                val item = list.removeAt(idx)
                list.add(idx - 1, item)
            }
            cfg.copy(homeSections = list)
        }
    }

    fun toggleSectionVisibility(id: String) {
        _config.update { cfg ->
            cfg.copy(
                homeSections = cfg.homeSections.map {
                    if (it.id == id) it.copy(visible = !it.visible) else it
                },
            )
        }
    }
}

/**
 * Clean native Appearance & Personalization sheet (no jiggle overlays, strictly MaterialTheme).
 */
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Appearance & Home Layout", style = MaterialTheme.typography.titleMedium)

            Text("Accent Source", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HelloColorEngine.entries.forEach { engine ->
                    FilterChip(
                        selected = cfg.colorEngine == engine,
                        onClick = { HelloUiCustomizeStore.update { it.copy(colorEngine = engine) } },
                        label = { Text(engine.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            PersonalizeSlider("Haze Blur Intensity", cfg.hazeBlurDp, 8f..32f, "${cfg.hazeBlurDp.roundToInt()} dp") { v ->
                HelloUiCustomizeStore.update { it.copy(hazeBlurDp = v) }
            }
            PersonalizeSlider("Corner Radius", cfg.cornerRadiusDp, 10f..28f, "${cfg.cornerRadiusDp.roundToInt()} dp") { v ->
                HelloUiCustomizeStore.update { it.copy(cornerRadiusDp = v) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Subtle Background Equalizer", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = cfg.equalizerEnabled,
                    onCheckedChange = { on -> HelloUiCustomizeStore.update { it.copy(equalizerEnabled = on) } },
                )
            }
            if (cfg.equalizerEnabled) {
                PersonalizeSlider(
                    "Equalizer Opacity (max 8%)",
                    cfg.equalizerOpacity,
                    0.03f..0.08f,
                    "${(cfg.equalizerOpacity * 100).roundToInt()}%",
                ) { v ->
                    HelloUiCustomizeStore.update { it.copy(equalizerOpacity = v) }
                }
            }

            Text("Home Sections (Order & Visibility)", style = MaterialTheme.typography.titleSmall)
            cfg.homeSections.forEach { slot ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(slot.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { HelloUiCustomizeStore.moveSectionUp(slot.id) }) {
                            Text("Up", style = MaterialTheme.typography.labelMedium)
                        }
                        Switch(
                            checked = slot.visible,
                            onCheckedChange = { HelloUiCustomizeStore.toggleSectionVisibility(slot.id) },
                        )
                    }
                }
            }

            Button(
                onClick = {
                    runCatching { ctx.startActivity(DeepLinkRouter.createOpenByDefaultSettingsIntent(ctx)) }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Default Link Handler (Open YouTube Music Links)")
            }
            Spacer(Modifier.height(14.dp))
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
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(readout, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
