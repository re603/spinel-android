package app.spinel.downloader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class Appearance { System, Light, Dark }

/** The app's own few colours; the same red in both looks. */
@Immutable
data class Palette(
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val fg: Color,
    val muted: Color,
    val accent: Color,
    val accentFg: Color,
    val ok: Color,
    val scrim: Color,
    val dark: Boolean,
)

val DarkPalette = Palette(
    bg = Color(0xFF111214),
    panel = Color(0xFF1B1D21),
    panel2 = Color(0xFF26292E),
    line = Color(0xFF2F3238),
    fg = Color(0xFFEDEDEF),
    muted = Color(0xFF9DA0A8),
    accent = Color(0xFFE5484D),
    accentFg = Color.White,
    ok = Color(0xFF4CB05E),
    scrim = Color(0x99000000),
    dark = true,
)

val LightPalette = Palette(
    bg = Color(0xFFF4F4F6),
    panel = Color(0xFFFFFFFF),
    panel2 = Color(0xFFEFEFF2),
    line = Color(0xFFDFE0E4),
    fg = Color(0xFF1A1B1E),
    muted = Color(0xFF62656E),
    accent = Color(0xFFDC3D43),
    accentFg = Color.White,
    ok = Color(0xFF2F8F44),
    scrim = Color(0x66000000),
    dark = false,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Shorthand: `Ui.colors.muted`. */
object Ui {
    val colors: Palette
        @Composable get() = LocalPalette.current
}

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private fun typography(fg: Color): Typography {
    val base = TextStyle(color = fg, letterSpacing = 0.sp)
    return Typography(
        titleLarge = base.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = base.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 22.sp),
        bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = base.copy(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        labelMedium = base.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        labelSmall = base.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun SpinelTheme(appearance: Appearance, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        Appearance.System -> isSystemInDarkTheme()
        Appearance.Light -> false
        Appearance.Dark -> true
    }
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.accentFg,
            secondary = p.accent, onSecondary = p.accentFg,
            background = p.bg, onBackground = p.fg,
            surface = p.panel, onSurface = p.fg,
            surfaceVariant = p.panel2, onSurfaceVariant = p.muted,
            surfaceContainerLowest = p.bg, surfaceContainerLow = p.panel, surfaceContainer = p.panel,
            surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.panel2,
            outline = p.line, outlineVariant = p.line,
            error = p.accent, onError = p.accentFg,
            scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.accentFg,
            secondary = p.accent, onSecondary = p.accentFg,
            background = p.bg, onBackground = p.fg,
            surface = p.panel, onSurface = p.fg,
            surfaceVariant = p.panel2, onSurfaceVariant = p.muted,
            surfaceContainerLowest = p.panel, surfaceContainerLow = p.panel, surfaceContainer = p.panel,
            surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.panel2,
            outline = p.line, outlineVariant = p.line,
            error = p.accent, onError = p.accentFg,
            scrim = Color.Black,
        )
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typography(p.fg), content = content)
    }
}
