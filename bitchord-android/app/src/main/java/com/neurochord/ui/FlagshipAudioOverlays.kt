package com.neurochord.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchord.synth.NeuroSynthController
import com.neurochord.audio.FftSpectrumFrame
import com.neurochord.audio.VirtualAtmosMode
import com.neurochord.audio.hardware.CastorSwitchPosition
import com.neurochord.audio.hardware.CastorVariant
import com.neurochord.audio.hardware.HardwareAudioDetector
import com.neurochord.audio.hardware.HardwareProfile
import com.neurochord.audio.hardware.IemModel
import com.neurochord.audio.spatial.DolbyAtmosController
import com.neurochord.bandit.PlayNextDeckController
import com.neurochord.customize.HelloUiCustomizeStore
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Silky, low-opacity (8–18% alpha) 60fps Canvas-drawn spectrum equalizer behind Now Playing
 * and Mini-Player, driven by `AiSynthAudioProcessor`'s lock-free 32-band FFT tap.
 */
@Composable
fun FadedGlassEqualizer(
    tintColor: Color = Color(0xFF3CE3D6),
    modifier: Modifier = Modifier,
) {
    val themeCfg by HelloUiCustomizeStore.config.collectAsState()
    if (!themeCfg.equalizerEnabled) return

    var frame by remember { mutableStateOf(FftSpectrumFrame()) }
    LaunchedEffect(Unit) {
        while (true) {
            frame = NeuroSynthController.latestFftFrame()
            delay(16L) // 60fps UI poll synchronized with lock-free FFT publisher
        }
    }

    val alpha = themeCfg.equalizerOpacity.coerceIn(0.06f, 0.22f)
    Canvas(modifier = modifier.fillMaxSize()) {
        val bands = frame.bands
        if (bands.isEmpty()) return@Canvas
        val count = bands.size
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count + 1)) / count).coerceAtLeast(2f)
        val maxHeight = size.height * 0.42f
        val brush = Brush.verticalGradient(
            colors = listOf(
                tintColor.copy(alpha = alpha),
                Color(0xFF7C6CFF).copy(alpha = alpha * 0.65f),
                Color.Transparent,
            ),
            startY = size.height - maxHeight,
            endY = size.height,
        )
        for (i in 0 until count) {
            val mag = bands[i].coerceIn(0.03f, 1.0f)
            val barH = maxHeight * mag
            val x = gap + i * (barWidth + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, size.height - barH),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f),
            )
        }
    }
}

/**
 * Live Hardware Pill on Now Playing (e.g. `Audiocular CX31993 • 32-bit/384kHz • Castor Pro [UUDD]`).
 */
@Composable
fun LiveHardwarePill(
    profile: HardwareProfile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x77141827))
            .border(1.dp, Color(0x443CE3D6), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("⚡", color = Color(0xFF3CE3D6), fontSize = 11.sp)
        Text(
            text = profile.pillLabel(),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * Phase 4: Horizontal Swipe-to-Sift "Play Next" 5-Card Candidate Deck with haptic ticks.
 */
@Composable
fun HorizontalPlayNextSifter(
    modifier: Modifier = Modifier,
) {
    val deckState by PlayNextDeckController.state.collectAsState()
    val haptic = LocalHapticFeedback.current
    val pagerState = rememberPagerState(
        initialPage = deckState.selectedIndex.coerceIn(0, (deckState.cards.size - 1).coerceAtLeast(0)),
        pageCount = { deckState.cards.size },
    )

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != deckState.selectedIndex) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            PlayNextDeckController.selectCard(pagerState.currentPage)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "UP NEXT • SWIPE TO SIFT (${deckState.selectedIndex + 1}/${deckState.cards.size})",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Swipes: ${deckState.swipesForCurrentSlot}",
                color = Color(0xFF3CE3D6),
                fontSize = 10.sp,
            )
        }

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val card = deckState.cards[page]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x66161B2E))
                    .border(
                        1.dp,
                        if (page == deckState.selectedIndex) Color(0x883CE3D6) else Color(0x28FFFFFF),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.vibeTag,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "${card.targetBpm.roundToInt()} BPM • ${card.recommendedPreset.displayName} • ${card.entrainmentHz} Hz",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "${(card.predictedAcceptance * 100).roundToInt()}%",
                    color = Color(0xFF3CE3D6),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * Hardware Profile, KZ Castor Pro Dual-Driver Switch Selector, Dolby Atmos & NeuroSing Sheet.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HardwareProfileSheet(
    onDismiss: () -> Unit,
    onOpenPersonalize: () -> Unit,
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hw by HardwareAudioDetector.activeProfile.collectAsState()
    val atmos by DolbyAtmosController.status.collectAsState()
    val synth by NeuroSynthController.state.collectAsState()
    val audioCfg by NeuroSynthController.audiophileConfig.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xE8121422),
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(hw.dacName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${hw.chipsetLabel} • ${hw.bitDepth}-bit / ${hw.sampleRateHz / 1000} kHz • Headroom ${hw.preAmpHeadroomDb} dB",
                        color = Color(0xFF3CE3D6),
                        fontSize = 11.sp,
                    )
                }
                Text(
                    text = "Hello UI",
                    color = Color(0xFF7C6CFF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        onDismiss()
                        onOpenPersonalize()
                    },
                )
            }

            // Bit-Perfect Direct Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Bit-Perfect / Direct Mode", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Bypasses Android resampling & in-app DSP", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
                }
                Switch(
                    checked = hw.bitPerfectDirect,
                    onCheckedChange = { direct ->
                        HardwareAudioDetector.updateCurrentDeviceBinding(bitPerfectDirect = direct)
                    },
                )
            }

            // Bound IEM Selector
            Text("Paired IEM / Headphone", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IemModel.entries.forEach { iem ->
                    FilterChip(
                        selected = hw.iemModel == iem,
                        onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(iemModel = iem) },
                        label = { Text(iem.displayName, fontSize = 11.sp) },
                    )
                }
            }

            // KZ Castor Pro Dual-Driver Switch & Variant Controls
            if (hw.iemModel == IemModel.KZ_CASTOR_PRO) {
                Text("KZ Castor Pro Variant & Switch Position", color = Color(0xFF3CE3D6), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CastorVariant.entries.forEach { variant ->
                        FilterChip(
                            selected = hw.castorVariant == variant,
                            onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(castorVariant = variant) },
                            label = { Text(variant.displayName, fontSize = 11.sp) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CastorSwitchPosition.entries.forEach { sw ->
                        FilterChip(
                            selected = hw.castorSwitch == sw,
                            onClick = { HardwareAudioDetector.updateCurrentDeviceBinding(castorSwitch = sw) },
                            label = { Text(sw.code, fontSize = 11.sp) },
                        )
                    }
                }
            }

            // 3D Virtual Atmos & Motorola System Dolby Atmos
            Text("3D Virtual Atmos & Spatial Audio", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VirtualAtmosMode.entries.forEach { mode ->
                    FilterChip(
                        selected = audioCfg.virtualAtmosMode == mode,
                        onClick = {
                            DolbyAtmosController.setVirtualAtmosMode(mode)
                            NeuroSynthController.updateAudiophileConfig { it.copy(virtualAtmosMode = mode) }
                        },
                        label = { Text(mode.displayName, fontSize = 11.sp) },
                    )
                }
            }
            Button(
                onClick = { runCatching { ctx.startActivity(DolbyAtmosController.createSystemDolbyIntent(ctx)) } },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF262A44)),
            ) {
                Text(
                    text = if (atmos.motorolaDolbyInstalled) "Open Motorola Dolby Atmos" else "Open System Audio Effects",
                    color = Color.White,
                    fontSize = 12.sp,
                )
            }

            // NeuroSing 1-Tap Vocal Attenuation Slider
            Text(
                text = "NeuroSing Vocal Level (${(synth.stemGains.vocals * 100).roundToInt()}%)",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Slider(
                value = synth.stemGains.vocals,
                onValueChange = { v -> NeuroSynthController.setStemGains(synth.stemGains.copy(vocals = v)) },
                valueRange = 0.0f..1.5f,
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}
