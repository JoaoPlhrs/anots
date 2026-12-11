package app.anots.android.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.anots.android.session.ThemeMode

/** Extra tokens for the translucent ("glass") look. */
data class GlassTokens(
    val dark: Boolean,
    val glass: Color,
    val glassStrong: Color,
    val stroke: Color,
    val backdropA: Color,
    val backdropB: Color,
    val muted: Color,
)

val LocalGlass = staticCompositionLocalOf { GlassTokens(false, Color.White, Color.White, Color.LightGray, Color.White, Color.White, Color.Gray) }

private fun scheme(dark: Boolean, accent: Color): ColorScheme = if (dark) {
    darkColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.22f).compositeOver(Color(0xFF16171B)),
        onPrimaryContainer = Color(0xFFE8EAFF),
        background = Color(0xFF0F1013),
        onBackground = Color(0xFFECECEF),
        surface = Color(0xFF16171B),
        onSurface = Color(0xFFECECEF),
        surfaceVariant = Color(0xFF23252B),
        onSurfaceVariant = Color(0xFFB7B9C2),
        outline = Color(0xFF3A3D45),
        error = Color(0xFFFF6B6B),
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.14f).compositeOver(Color.White),
        onPrimaryContainer = Color(0xFF1B2140),
        background = Color(0xFFF6F5F2),
        onBackground = Color(0xFF1C1C1E),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1C1C1E),
        surfaceVariant = Color(0xFFEDEDF0),
        onSurfaceVariant = Color(0xFF5E5E66),
        outline = Color(0xFFD5D5DB),
        error = Color(0xFFD93A3A),
    )
}

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

val Mono = FontFamily.Monospace

@Composable
fun AnotsTheme(mode: ThemeMode, accent: Long, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val a = Color(accent)
    val glass = if (dark) {
        GlassTokens(true, Color(0xFF1E2026).copy(alpha = 0.78f), Color(0xFF24262D).copy(alpha = 0.92f), Color.White.copy(alpha = 0.08f),
            a.copy(alpha = 0.20f), Color(0xFF8E6CFF).copy(alpha = 0.12f), Color(0xFF9A9CA6))
    } else {
        GlassTokens(false, Color.White.copy(alpha = 0.74f), Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.9f),
            a.copy(alpha = 0.16f), Color(0xFFFFB86B).copy(alpha = 0.14f), Color(0xFF8A8A92))
    }
    CompositionLocalProvider(LocalGlass provides glass) {
        MaterialTheme(colorScheme = scheme(dark, a), typography = typography, content = content)
    }
}

/** Calm background with two soft colour fields; cheap to draw (no runtime blur). */
@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val g = LocalGlass.current
    val base = MaterialTheme.colorScheme.background
    Box(
        modifier
            .fillMaxSize()
            .background(base)
            .background(Brush.radialGradient(listOf(g.backdropA, Color.Transparent), radius = 900f, center = androidx.compose.ui.geometry.Offset(0f, 0f)))
            .background(Brush.radialGradient(listOf(g.backdropB, Color.Transparent), radius = 1100f, center = androidx.compose.ui.geometry.Offset(1400f, 2200f))),
        content = content,
    )
}

/** Rounded translucent panel. Opacity is high enough to keep text legible on any background. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    strong: Boolean = false,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = LocalGlass.current
    Column(
        modifier
            .clip(shape)
            .background(if (strong) g.glassStrong else g.glass)
            .border(1.dp, g.stroke, shape)
            .padding(padding),
        content = content,
    )
}

fun parseColor(hex: String, fallback: Color = Color(0xFF4F7CFF)): Color =
    runCatching { Color(java.lang.Long.parseLong(hex.removePrefix("#"), 16).let { if (hex.length <= 7) it or 0xFF000000 else it }) }.getOrDefault(fallback)

fun Color.toHex(): String = "#%08X".format(
    ((alpha * 255).toInt() shl 24) or ((red * 255).toInt() shl 16) or ((green * 255).toInt() shl 8) or (blue * 255).toInt(),
)

val AccentChoices = listOf(0xFF4F7CFF, 0xFF8E6CFF, 0xFFE0559B, 0xFFF26B3A, 0xFFE8A317, 0xFF2EAD6B, 0xFF1AA6B7, 0xFF6B7280)
val SpaceColors = listOf("#FF4F7CFF", "#FF8E6CFF", "#FFE0559B", "#FFF26B3A", "#FFE8A317", "#FF2EAD6B", "#FF1AA6B7", "#FF6B7280", "#FFB45309", "#FF0EA5E9")
