package de.maass.nasmixes.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** YouTube-Music-like: always dark, near-black surfaces, accents from the wallpaper (Material You). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NasMixesTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    // minSdk 31 → Material You colours from the wallpaper are always available.
    val base: ColorScheme = dynamicDarkColorScheme(context)
    val scheme = base.copy(
        background = Color(0xFF0F0F0F),
        surface = Color(0xFF0F0F0F),
        surfaceContainerLowest = Color(0xFF0A0A0A),
        surfaceContainerLow = Color(0xFF161616),
        surfaceContainer = Color(0xFF1C1C1C),
        surfaceContainerHigh = Color(0xFF242424),
        surfaceContainerHighest = Color(0xFF2E2E2E),
        onBackground = Color(0xFFF1F1F1),
        onSurface = Color(0xFFF1F1F1),
        onSurfaceVariant = Color(0xFFAAAAAA),
    )
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
