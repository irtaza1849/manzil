package com.irtaza.manzil.ui.theme

// ONE place for the look of the app: colours, type, spacing, shapes and motion.
// When the final design arrives, change the values here; screens only read these tokens.

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.irtaza.manzil.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand colours from Manzil-plan.md. Gold is only for achievements and the destination. */
object Brand {
    val Green = Color(0xFF144D36)
    val GreenLight = Color(0xFF8CC7A8)
    val OffWhite = Color(0xFFF6F4EE)
    val Gold = Color(0xFFD9B253)
    val Ink = Color(0xFF1B1F1C)
    val NightBackground = Color(0xFF0E1713)
    val NightSurface = Color(0xFF16231D)
    val Correct = Color(0xFF2E7D4F)
    val Wrong = Color(0xFFB3432F)
}

private val LightColors = lightColorScheme(
    primary = Brand.Green,
    onPrimary = Brand.OffWhite,
    primaryContainer = Color(0xFFDCE8E0),
    onPrimaryContainer = Brand.Green,
    secondary = Color(0xFF4F6358),
    onSecondary = Brand.OffWhite,
    tertiary = Brand.Gold,
    onTertiary = Brand.Ink,
    background = Brand.OffWhite,
    onBackground = Brand.Ink,
    surface = Color(0xFFFFFDF8),
    onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFE9E6DC),
    onSurfaceVariant = Color(0xFF4A4F4B),
    outline = Color(0xFFC9C5B8),
    outlineVariant = Color(0xFFDCD8CB),
    secondaryContainer = Color(0xFFE3ECE6),
    onSecondaryContainer = Brand.Green,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF9F3),
    surfaceContainer = Color(0xFFF1EEE6),
    surfaceContainerHigh = Color(0xFFEBE8DF),
    surfaceContainerHighest = Color(0xFFE4E0D5),
    error = Brand.Wrong,
)

private val DarkColors = darkColorScheme(
    primary = Brand.GreenLight,
    onPrimary = Color(0xFF07291B),
    primaryContainer = Color(0xFF1F4A37),
    onPrimaryContainer = Color(0xFFD5EADD),
    secondary = Color(0xFFB4C9BC),
    onSecondary = Color(0xFF1F3329),
    tertiary = Brand.Gold,
    onTertiary = Brand.Ink,
    background = Brand.NightBackground,
    onBackground = Color(0xFFE6E3DA),
    surface = Brand.NightSurface,
    onSurface = Color(0xFFE6E3DA),
    surfaceVariant = Color(0xFF24332B),
    onSurfaceVariant = Color(0xFFBFC6C0),
    outline = Color(0xFF45534B),
    outlineVariant = Color(0xFF34423A),
    secondaryContainer = Color(0xFF24382E),
    onSecondaryContainer = Color(0xFFD5EADD),
    surfaceContainerLowest = Color(0xFF0A120E),
    surfaceContainerLow = Color(0xFF131E19),
    surfaceContainer = Color(0xFF17241E),
    surfaceContainerHigh = Color(0xFF1C2A23),
    surfaceContainerHighest = Color(0xFF22322A),
    error = Color(0xFFF0A08F),
)

private val Body = FontFamily.Default

/** Urdu in Nastaliq (Noto Nastaliq Urdu, SIL Open Font License). */
val UrduFont = FontFamily(Font(R.font.noto_nastaliq_urdu))
private val Display = FontFamily.Serif

private val ManzilTypography = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Body, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = Body, fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Body, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
)

private val ManzilShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

@Immutable
data class Spacing(
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 16.dp,
    val l: Dp = 24.dp,
    val xl: Dp = 32.dp,
    val screen: Dp = 20.dp,
    val minTouch: Dp = 48.dp,
)

/** Motion timings in milliseconds. Kept short so the app feels instant on slow phones. */
@Immutable
data class Motion(
    val fast: Int = 120,
    val medium: Int = 220,
    val slow: Int = 320,
    val easing: CubicBezierEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
)

val LocalSpacing = staticCompositionLocalOf { Spacing() }
val LocalMotion = staticCompositionLocalOf { Motion() }

@Composable
fun ManzilTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalSpacing provides Spacing(),
        LocalMotion provides Motion(),
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = ManzilTypography,
            shapes = ManzilShapes,
            content = content,
        )
    }
}
