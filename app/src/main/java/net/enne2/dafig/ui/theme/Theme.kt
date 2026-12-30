package net.enne2.dafig.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

@Composable
fun DaFigTheme(
    palette: LcdPalette = Lcd.palette,
    content: @Composable () -> Unit
) {
    SideEffect { Lcd.palette = palette }
    val colors = darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.background,
        secondary = palette.accent,
        background = palette.background,
        onBackground = palette.ink,
        surface = palette.background,
        onSurface = palette.ink,
        surfaceVariant = palette.background,
        onSurfaceVariant = palette.dim,
        outline = palette.ink
    )
    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
