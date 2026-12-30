package com.neurochord.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.music.bitchord.ui.theme.NeuroChordMotion
import com.music.bitchord.ui.theme.bouncyPress
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bitchord.neuro.NeuroHub
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import com.bitchord.synth.UniqueFeelTarget
import com.music.bitchord.ui.theme.NeuroChordTokens
import androidx.compose.foundation.BorderStroke
import com.neurochord.audio.VirtualAtmosMode
import com.neurochord.audio.hardware.CastorSwitchPosition
import com.neurochord.audio.hardware.CastorVariant
import com.neurochord.audio.hardware.HardwareAudioDetector
import com.neurochord.audio.hardware.HardwareOutputType
import com.neurochord.audio.hardware.HardwareProfile
import com.neurochord.audio.hardware.IemModel
import com.neurochord.audio.spatial.DolbyAtmosController
import com.neurochord.bandit.PlayNextDeckController
import com.neurochord.bandit.PlayNextQueueMutator
import com.neurochord.customize.HelloUiCustomizeStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlin.math.roundToInt

/**
 * Ultra-subtle (max 8% alpha), zero-recomposition 30fps background equalizer drawn via
 * `Modifier.drawWithCache` behind the Now Playing backdrop. Strictly inherits
 * `MaterialTheme.colorScheme.primary` with zero per-frame allocations.
 */
@Composable
fun FadedBackgroundEqualizer(
    modifier: Modifier = Modifier,
) {
    val themeCfg by HelloUiCustomizeStore.config.collectAsState()
    if (!themeCfg.equalizerEnabled) return

    val accent by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.primary,
        animationSpec = tween(durationMillis = 500),
        label = "eq_ambient_glow",
    )
    val maxAlpha = themeCfg.equalizerOpacity.coerceIn(0.03f, 0.08f)
    val lerped = remember { FloatArray(32) { 0.04f } }
    val frameTick = remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        while (true) {
            val bands = NeuroSynthController.latestFftFrame().bands
            for (i in 0 until minOf(32, bands.size)) {
                lerped[i] = lerped[i] * 0.72f + bands[i].coerceIn(0.03f, 1.0f) * 0.28f
            }
            frameTick.longValue = frameTick.longValue + 1L
            delay(33L) // 30fps smooth throttle; only invalidates draw phase
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val brush = Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = maxAlpha), Color.Transparent),
                    startY = size.height * 0.62f,
                    endY = size.height,
                )
                onDrawBehind {
                    // Read tick strictly inside draw scope so Compose never recomposes the tree
                    frameTick.longValue
                    val count = 32
                    val gap = 4.dp.toPx()
                    val barW = ((size.width - gap * (count + 1)) / count).coerceAtLeast(2f)
                    val maxH = size.height * 0.34f
                    val radius = CornerRadius(barW * 0.5f, barW * 0.5f)
                    for (i in 0 until count) {
                        val barH = maxH * lerped[i]
                        val x = gap + i * (barW + gap)
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = radius,
                        )
                    }
                }
            },
    )
}

/**
 * Single clean native metadata line matching the Hi-Res badge aesthetic (e.g. `USB DAC • 32-bit`
 * or `Dolby Atmos`). Tapping opens the unified Audio, Synth & Hardware Sheet.
 */
@Composable
fun NativeHardwareMetadataLine(
    profile: HardwareProfile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val atmos by DolbyAtmosController.status.collectAsState()
    val audioCfg by NeuroSynthController.audiophileConfig.collectAsState()
    val iemShort = if (profile.iemModel == IemModel.KZ_CASTOR_PRO) " • Castor Pro" else ""
    val label = when {
        profile.outputType == HardwareOutputType.USB_DAC ->
            "Audiocular DAC • ${profile.bitDepth}-bit$iemShort"
        atmos.spatializerEnabled || atmos.virtualAtmosMode != VirtualAtmosMode.OFF ->
            "Dolby Atmos"
        else -> "${profile.outputType.label}$iemShort"
    }
    Surface(
        shape = CircleShape,
        color = NeuroChordTokens.GlassSurface,
        border = BorderStroke(1.dp, NeuroChordTokens.GlassSpecularRim),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (audioCfg.bitPerfectDirect) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(NeuroChordTokens.Success),
                )
            }
            Text(
                text = label,
                style = NeuroChordTokens.MonoSm,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/**
 * Subtle native **Up Next** Horizontal Play-Next Sifter row.
 * Uses `HorizontalPager(userScrollEnabled = true)` with `snapshotFlow { settledPage }`
 * directly mutating the live Media3 queue at `currentMediaItemIndex + 1` via [queueMutator].
 */
@Composable
fun NativeUpNextSifterRow(
    queueMutator: PlayNextQueueMutator?,
    modifier: Modifier = Modifier,
) {
    val deckState by PlayNextDeckController.state.collectAsState()
    val haptic = LocalHapticFeedback.current
    val pagerState = rememberPagerState(
        initialPage = deckState.selectedIndex.coerceIn(0, (deckState.cards.size - 1).coerceAtLeast(0)),
        pageCount = { deckState.cards.size },
    )

    // Strictly ignore initial composition via drop(1); mutate live Media3 queue on swipe settle
    LaunchedEffect(pagerState, queueMutator) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .drop(1)
            .collect { settled ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                PlayNextDeckController.onSettledPageChanged(settled, queueMutator)
            }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = NeuroChordTokens.GlassSurface,
        border = BorderStroke(1.dp, NeuroChordTokens.GlassSpecularRim),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = true,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val card = deckState.cards[page]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = card.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "${card.genreLabel} • Next",
                            style = NeuroChordTokens.MonoXs,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // Morphing 6dp circle -> 12dp pill page indicator dots (springTap)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(deckState.cards.size) { idx ->
                    val active = idx == pagerState.currentPage
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 12.dp else 6.dp,
                        animationSpec = NeuroChordMotion.springTap(),
                        label = "pager_dot_$idx",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(dotWidth)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                },
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Single unified native `ModalBottomSheet` for **Sound & EQ**, **Hardware**, and **AI Mood**,
 * strictly inheriting `MaterialTheme.colorScheme` and `MaterialTheme.typography`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UnifiedAudioHardwareSheet(
    trackId: String,
    trackTitle: String,
    trackArtist: String,
    onDismiss: () -> Unit,
    onOpenTasteLab: () -> Unit,
    onOpenPersonalize: () -> Unit,
    onOpenNeuroForge: () -> Unit,
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Sound", "Hardware", "Mood")

    val hw by HardwareAudioDetector.activeProfile.collectAsState()
    val atmos by DolbyAtmosController.status.collectAsState()
    val synth by NeuroSynthController.state.collectAsState()
    val audioCfg by NeuroSynthController.audiophileConfig.collectAsState()
    val remixStatus by NeuroHub.cloudRemixStatus.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = NeuroChordTokens.SheetTopShape,
        containerColor = NeuroChordTokens.GlassSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = NeuroChordTokens.PageMargin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { idx, title ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(title, style = MaterialTheme.typography.labelLarge) },
                    )
                }
            }

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    (fadeIn(NeuroChordMotion.springTap()) + slideInVertically(NeuroChordMotion.springTap()) { it / 12 }) togetherWith
                        fadeOut(tween(durationMillis = 120))
                },
                label = "audio_hw_tab_content",
            ) { tab ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (tab) {
                // Tab 0: Sound (Reference Bypass ON by default + EQ + NeuroSing + Clarity/Warmth)
                0 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Reference Bypass (Bit-Exact)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Zero-copy Media3 PCM passthrough when ON",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = audioCfg.bitPerfectDirect,
                            onCheckedChange = { direct ->
                                HardwareAudioDetector.updateCurrentDeviceBinding(bitPerfectDirect = direct)
                                NeuroSynthController.updateAudiophileConfig { it.copy(bitPerfectDirect = direct) }
                            },
                        )
                    }

                    Text("Curated Feel Presets", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SynthPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = synth.preset == preset,
                                onClick = { NeuroSynthController.selectPreset(preset) },
                                label = { Text(preset.displayName, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }

                    NativeSliderRow(
                        label = "NeuroSing Vocals",
                        value = synth.stemGains.vocals,
                        range = 0.0f..1.5f,
                        readout = "${(synth.stemGains.vocals * 100).roundToInt()}%",
                    ) { v -> NeuroSynthController.setStemGains(synth.stemGains.copy(vocals = v)) }

                    NativeSliderRow(
                        label = "Clarity Enhancer",
                        value = audioCfg.clarityEnhancerDb,
                        range = -3.0f..6.0f,
                        readout = "${"%.1f".format(audioCfg.clarityEnhancerDb)} dB",
                    ) { v -> NeuroSynthController.updateAudiophileConfig { it.copy(clarityEnhancerDb = v) } }

                    NativeSliderRow(
                        label = "Analog Tape Warmth",
                        value = audioCfg.analogTapeWarmth,
                        range = 0.0f..1.0f,
                        readout = "${(audioCfg.analogTapeWarmth * 100).roundToInt()}%",
                    ) { v -> NeuroSynthController.updateAudiophileConfig { it.copy(analogTapeWarmth = v) } }

                    NativeSliderRow(
                        label = "Sub-Bass Punch",
                        value = audioCfg.subBassPunchDb,
                        range = -3.0f..6.0f,
                        readout = "${"%.1f".format(audioCfg.subBassPunchDb)} dB",
                    ) { v -> NeuroSynthController.updateAudiophileConfig { it.copy(subBassPunchDb = v) } }
                }

                // Tab 1: Hardware (USB DAC, KZ Castor Pro, Bit-Perfect, Dolby Atmos)
                1 -> {
                    Text(hw.dacName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${hw.chipsetLabel} • ${hw.bitDepth}-bit/${hw.sampleRateHz / 1000} kHz • Headroom ${hw.preAmpHeadroomDb} dB",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bit-Perfect / Direct Mode", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Bypasses Android resampling & in-app DSP",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hw.bitPerfectDirect,
                            onCheckedChange = { HardwareAudioDetector.updateCurrentDeviceBinding(bitPerfectDirect = it) },
                        )
                    }

                    Text("Paired IEM / Headphone", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IemModel.entries.forEach { iem ->
                            FilterChip(
                                selected = hw.iemModel == iem,
                                onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(iemModel = iem) },
                                label = { Text(iem.displayName, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    if (hw.iemModel == IemModel.KZ_CASTOR_PRO) {
                        Text("KZ Castor Pro Variant & Switches", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CastorVariant.entries.forEach { variant ->
                                FilterChip(
                                    selected = hw.castorVariant == variant,
                                    onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(castorVariant = variant) },
                                    label = { Text(variant.displayName, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CastorSwitchPosition.entries.forEach { sw ->
                                FilterChip(
                                    selected = hw.castorSwitch == sw,
                                    onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(castorSwitch = sw) },
                                    label = { Text(sw.code, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }

                    Text("3D Virtual Atmos & Spatial", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VirtualAtmosMode.entries.forEach { mode ->
                            FilterChip(
                                selected = audioCfg.virtualAtmosMode == mode,
                                onClick = {
                                    DolbyAtmosController.setVirtualAtmosMode(mode)
                                    NeuroSynthController.updateAudiophileConfig { it.copy(virtualAtmosMode = mode) }
                                },
                                label = { Text(mode.displayName, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { runCatching { ctx.startActivity(DolbyAtmosController.createSystemDolbyIntent(ctx)) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (atmos.motorolaDolbyInstalled) "Open Motorola Dolby Atmos" else "Open System Audio Effects")
                    }
                }

                // Tab 2: AI Mood & Entrainment
                2 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Autonomous Mood Pilot", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Iso-Principle steering (${synth.entrainmentHz} Hz @ ${synth.entrainmentMixDb} dB)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = synth.moodPilotEnabled,
                            onCheckedChange = { enabled ->
                                NeuroSynthController.setMoodPilotEnabled(enabled)
                                if (enabled) NeuroSynthController.setEntrainment(enabled = true)
                            },
                        )
                    }

                    Text("Target Feel", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UniqueFeelTarget.entries.forEach { feel ->
                            FilterChip(
                                selected = synth.targetFeel == feel,
                                onClick = { NeuroHub.onTargetFeelChanged(feel) },
                                label = { Text(feel.displayName, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }

                    Button(
                        onClick = { NeuroHub.triggerCloudRemix(trackId, trackTitle, trackArtist) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Cloud Re-Instrument")
                    }
                    if (!remixStatus.isNullOrBlank()) {
                        Text(
                            text = remixStatus ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenNeuroForge() },
                            modifier = Modifier.weight(1f),
                        ) { Text("NeuroForge") }
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenTasteLab() },
                            modifier = Modifier.weight(1f),
                        ) { Text("Taste Lab") }
                        OutlinedButton(
                            onClick = { onDismiss(); onOpenPersonalize() },
                            modifier = Modifier.weight(1f),
                        ) { Text("Appearance") }
                    }
                }
            }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun NativeSliderRow(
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
