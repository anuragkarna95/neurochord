package com.music.bitchord.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NeuroChord v2.1 — "Frosted Acoustic Minimalism" Design System Tokens.
 *
 * Obsidian dark surface (#131315), muted steel-blue primary (#B9C7E4), warm acoustic gold
 * tertiary (#E0C294), hardware-lock emerald (#6FCF97), frosted glass (#1F1F21 @ 78%) with
 * 1.dp specular rim (#E4E2E4 @ 10%), and tabular-numeral mono typography for audio telemetry.
 */
object NeuroChordTokens {
    // Semantic Status & Glass Rim
    val Success = Color(0xFF6FCF97) // hardware lock / bit-perfect indicator dot
    val Warning = Color(0xFFE0B468)
    val Error = Color(0xFFFFB4AB)
    val GlassSurface = Color(0xC71F1F21) // #1F1F21 @ 78% opacity
    val GlassSpecularRim = Color(0x1AE4E2E4) // #E4E2E4 @ 10% alpha

    // Spacing & Layout Rhythm
    val PageMargin = 20.dp
    val SpaceXs = 4.dp
    val SpaceSm = 8.dp
    val SpaceMd = 12.dp
    val SpaceLg = 16.dp
    val SpaceXl = 24.dp
    val SectionGap = 32.dp

    // Motion
    const val FastDurationMs = 120
    const val SheetEnterDurationMs = 280
    const val SheetExitDurationMs = 180
    val SheetEnterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val SheetExitEasing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    // Tabular-numeral Mono Telemetry Styles (bit-depth, sample rates, EQ Hz, BPM, key, % Match)
    val MonoSm = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
    val MonoXs = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum",
    )

    val SheetTopShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

val NeuroChordDarkColorScheme = darkColorScheme(
    primary = Color(0xFFB9C7E4),
    onPrimary = Color(0xFF233147),
    primaryContainer = Color(0xFF39475F),
    onPrimaryContainer = Color(0xFFECF1FF),
    secondary = Color(0xFFC2C6D3),
    onSecondary = Color(0xFF2B313A),
    secondaryContainer = Color(0xFF2B313A),
    onSecondaryContainer = Color(0xFFDEE2EF),
    tertiary = Color(0xFFE0C294),
    onTertiary = Color(0xFF402D0B),
    tertiaryContainer = Color(0xFF584320),
    onTertiaryContainer = Color(0xFFFFEED9),
    background = Color(0xFF131315),
    onBackground = Color(0xFFE4E2E4),
    surface = Color(0xFF131315),
    onSurface = Color(0xFFE4E2E4),
    surfaceVariant = Color(0xFF1F1F21),
    onSurfaceVariant = Color(0xFFC5C6CD),
    surfaceContainerLowest = Color(0xFF0E0E10),
    surfaceContainerLow = Color(0xFF1B1B1D),
    surfaceContainer = Color(0xFF1F1F21),
    surfaceContainerHigh = Color(0xFF2A2A2C),
    surfaceContainerHighest = Color(0xFF343536),
    outline = Color(0xFF8F9097),
    outlineVariant = Color(0xFF3A3B40),
    error = Color(0xFFFFB4AB),
)

val NeuroChordLightColorScheme = lightColorScheme(
    primary = Color(0xFF4F5C75),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFFBF9FB),
    onBackground = Color(0xFF1B1B1D),
    surface = Color(0xFFFBF9FB),
    onSurface = Color(0xFF1B1B1D),
    surfaceContainer = Color(0xFFEFEDEF),
    onSurfaceVariant = Color(0xFF44474D),
)

val NeuroChordShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

val NeuroChordTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.5).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
    ),
)


/**
 * Shared 120–165Hz Spring Physics Tokens & Tactile Press-Bounce Modifier.
 */
object NeuroChordMotion {
    /** Bouncy Tap: tactile press-and-release bounce. */
    fun <T> springTap(): androidx.compose.animation.core.SpringSpec<T> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioLowBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
        )

    /** Buoyant Sheet: soft, natural settle without jarring overshoot. */
    fun <T> sheetEnter(): androidx.compose.animation.core.SpringSpec<T> =
        androidx.compose.animation.core.spring(
            dampingRatio = 0.72f,
            stiffness = 320f,
        )

    /** Inertial Glide: smooth horizontal swipes, scrubber drags, and card settlements. */
    fun <T> carouselGlide(): androidx.compose.animation.core.SpringSpec<T> =
        androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow,
        )
}

/**
 * Reusable GPU-only press-bounce modifier (`graphicsLayer` scale, zero layout shift):
 * - Transport & action icons: `0.90f`
 * - Hero cards, Up Next card, NeuroForge track rows: `0.985f`
 * - Filter pills, segmented tabs, DIP switch toggles: `0.95f`
 */
fun androidx.compose.ui.Modifier.bouncyPress(
    pressedScale: Float = 0.95f,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
): androidx.compose.ui.Modifier = composed {
    val src = interactionSource ?: androidx.compose.runtime.remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1.0f,
        animationSpec = NeuroChordMotion.springTap(),
        label = "bouncy_press_scale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
