package com.hark.dan.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.dan.Phase
import com.hark.dan.R

/**
 * DAN's design system: a deep ink-navy canvas, layered surfaces, and one electric
 * blue-to-cyan brand gradient taken from the shield in the launcher icon. Status
 * colours are reserved for status (emerald = verified, amber = working, rose =
 * blocked/failed), so colour on screen always means something.
 */
object DanColors {
    val Ink = Color(0xFF060A13)
    val Canvas = Color(0xFF080D18)
    val Surface = Color(0xFF0E1524)
    val SurfaceHigh = Color(0xFF141D30)
    val SurfaceHighest = Color(0xFF1A2540)
    val Stroke = Color(0x1FFFFFFF)
    val StrokeStrong = Color(0x33FFFFFF)

    val Text = Color(0xFFF1F5FB)
    val TextSecondary = Color(0xFFC3CEE0)
    val Muted = Color(0xFF8593AD)
    val Faint = Color(0xFF5A6782)

    val Blue = Color(0xFF3B82F6)
    val BlueLight = Color(0xFF60A5FA)
    val Cyan = Color(0xFF22D3EE)
    val Emerald = Color(0xFF34D399)
    val EmeraldDeep = Color(0xFF059669)
    val Amber = Color(0xFFFBBF24)
    val Rose = Color(0xFFFB7185)
    val RoseDeep = Color(0xFFBE123C)

    val brand = Brush.linearGradient(listOf(Blue, Cyan))
    val background = Brush.verticalGradient(listOf(Color(0xFF0A1222), Canvas, Ink))
}

/** The colour that stands for a phase everywhere: the orb, the status pill, the tile. */
fun Phase.tint(): Color = when (this) {
    Phase.IDLE -> DanColors.BlueLight
    Phase.STARTING, Phase.RECONNECTING -> DanColors.Amber
    Phase.CONNECTED -> DanColors.Emerald
    Phase.BLOCKED, Phase.FAILED -> DanColors.Rose
    Phase.STOPPING -> DanColors.Muted
}

val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_bold, FontWeight.SemiBold),
)

private fun style(size: Int, weight: FontWeight, line: Int, spacing: Float = 0f) = TextStyle(
    fontFamily = Vazirmatn, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
)

private val DanTypography = Typography(
    displaySmall = style(34, FontWeight.Bold, 44),
    headlineMedium = style(26, FontWeight.Bold, 36),
    headlineSmall = style(22, FontWeight.Bold, 32),
    titleLarge = style(19, FontWeight.Bold, 28),
    titleMedium = style(16, FontWeight.Bold, 24),
    titleSmall = style(14, FontWeight.Medium, 22),
    bodyLarge = style(15, FontWeight.Normal, 25),
    bodyMedium = style(14, FontWeight.Normal, 23),
    bodySmall = style(12, FontWeight.Normal, 20),
    labelLarge = style(14, FontWeight.Medium, 20),
    labelMedium = style(12, FontWeight.Medium, 18),
    labelSmall = style(11, FontWeight.Medium, 16),
)

private val DanShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val DanScheme = darkColorScheme(
    primary = DanColors.BlueLight,
    onPrimary = Color(0xFF06112A),
    primaryContainer = Color(0xFF16305C),
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = DanColors.Cyan,
    onSecondary = Color(0xFF00222A),
    secondaryContainer = Color(0xFF15304A),
    onSecondaryContainer = Color(0xFFD6F4FF),
    tertiary = DanColors.Emerald,
    background = DanColors.Canvas,
    onBackground = DanColors.Text,
    surface = DanColors.Surface,
    onSurface = DanColors.Text,
    surfaceVariant = DanColors.SurfaceHigh,
    onSurfaceVariant = DanColors.Muted,
    surfaceContainerLowest = DanColors.Ink,
    surfaceContainerLow = DanColors.Surface,
    surfaceContainer = DanColors.Surface,
    surfaceContainerHigh = DanColors.SurfaceHigh,
    surfaceContainerHighest = DanColors.SurfaceHighest,
    outline = Color(0xFF34415C),
    outlineVariant = Color(0xFF222C44),
    error = DanColors.Rose,
    onError = Color(0xFF2A0610),
    errorContainer = Color(0xFF4A1020),
    onErrorContainer = Color(0xFFFFD9DF),
    scrim = Color(0xCC000000),
)

/** Spacing scale, so every screen breathes the same way. */
@Immutable
data class Spacing(val xs: Int = 4, val s: Int = 8, val m: Int = 12, val l: Int = 16, val xl: Int = 20, val xxl: Int = 28)

val LocalSpacing = staticCompositionLocalOf { Spacing() }

@Composable
fun DanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DanScheme, typography = DanTypography, shapes = DanShapes, content = content)
}
