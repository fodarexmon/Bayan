package com.bayan.dictionary.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayan.dictionary.R
import com.bayan.dictionary.app

class Palette(val start: Int, val middle: Int, val end: Int) {
    val hex = "#%06X".format(java.util.Locale.ROOT, start and 0xFFFFFF)
    val primary = Color(start)
    val brush = Brush.linearGradient(listOf(Color(start), Color(middle), Color(end)), Offset.Zero, Offset.Infinite)
}
val PALETTES = listOf(
    Palette(0xFF6D28D9.toInt(), 0xFFC026D3.toInt(), 0xFFE8590C.toInt()),
    Palette(0xFF0F766E.toInt(), 0xFF0E7490.toInt(), 0xFF4F46E5.toInt()),
    Palette(0xFFBE123C.toInt(), 0xFFDB2777.toInt(), 0xFF9333EA.toInt()),
    Palette(0xFF1D4ED8.toInt(), 0xFF0369A1.toInt(), 0xFF0F766E.toInt()),
    Palette(0xFFB45309.toInt(), 0xFFC2410C.toInt(), 0xFFBE123C.toInt()),
    Palette(0xFF166534.toInt(), 0xFF15803D.toInt(), 0xFF0E7490.toInt()),
)
val LocalPalette = staticCompositionLocalOf { PALETTES[0] }
val LocalDark = staticCompositionLocalOf { false }

private val Tajawal = FontFamily(Font(R.font.tajawal_regular), Font(R.font.tajawal_medium, FontWeight.Medium), Font(R.font.tajawal_medium, FontWeight.SemiBold), Font(R.font.tajawal_bold, FontWeight.Bold))

@Composable fun BayanTheme(content: @Composable () -> Unit) {
    val p by LocalContext.current.app.settings.state.collectAsStateWithLifecycle()
    val dark = when (p.theme) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val pal = PALETTES[p.palette.coerceIn(PALETTES.indices)]
    val c = pal.primary
    val scheme = if (dark) darkColorScheme(
        primary = lerp(c, Color.White, .5f), onPrimary = Color(0xFF17131F), primaryContainer = lerp(c, Color(0xFF1C1929), .55f), onPrimaryContainer = Color(0xFFF1ECFF),
        secondaryContainer = lerp(c, Color(0xFF1C1929), .65f), onSecondaryContainer = Color(0xFFF1ECFF),
        background = Color(0xFF12101C), onBackground = Color(0xFFECE9F7), surface = Color(0xFF12101C), onSurface = Color(0xFFECE9F7), onSurfaceVariant = Color(0xFFB4AECB),
        surfaceContainerLowest = Color(0xFF1C1929), surfaceContainerLow = Color(0xFF1C1929), surfaceContainer = Color(0xFF1C1929), surfaceContainerHigh = Color(0xFF262138), surfaceContainerHighest = Color(0xFF2E2942), outlineVariant = Color(0xFF342E4A))
    else lightColorScheme(
        primary = c, onPrimary = Color.White, primaryContainer = lerp(c, Color.White, .84f), onPrimaryContainer = lerp(c, Color.Black, .35f),
        secondaryContainer = lerp(c, Color.White, .84f), onSecondaryContainer = lerp(c, Color.Black, .35f),
        background = Color(0xFFF5F3FB), onBackground = Color(0xFF1F1B2E), surface = Color(0xFFF5F3FB), onSurface = Color(0xFF1F1B2E), onSurfaceVariant = Color(0xFF625D78),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEFECF8), surfaceContainerHighest = Color(0xFFE7E3F3), outlineVariant = Color(0xFFE0DBEE))
    val t = Typography().run {
        fun androidx.compose.ui.text.TextStyle.f() = copy(fontFamily = Tajawal, letterSpacing = 0.sp)
        Typography(displayLarge.f(), displayMedium.f(), displaySmall.f(), headlineLarge.f(), headlineMedium.f(), headlineSmall.f(), titleLarge.f(), titleMedium.f(), titleSmall.f(), bodyLarge.f(), bodyMedium.f(), bodySmall.f(), labelLarge.f(), labelMedium.f(), labelSmall.f())
    }
    CompositionLocalProvider(LocalPalette provides pal, LocalDark provides dark) { MaterialTheme(scheme, typography = t, content = content) }
}
