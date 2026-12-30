package net.enne2.dafig.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.enne2.dafig.R

/** IBM Plex Mono: device names, numbers, log lines. */
val PlexMonoFontFamily = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold)
)

/** Silkscreen: small caps headings and soft keys. */
val SilkscreenFontFamily = FontFamily(
    Font(R.font.silkscreen_regular, FontWeight.Normal),
    Font(R.font.silkscreen_bold, FontWeight.Bold)
)

/** Palette of the LCD chrome: background, ink (foreground), accent, dim. */
data class LcdPalette(
    val background: Color,
    val ink: Color,
    val accent: Color,
    val dim: Color
)

val DefaultLcdPalette = LcdPalette(
    background = Color(0xFF0F172A),
    ink = Color(0xFFF8FAFC),
    accent = Color(0xFF38BDF8),
    dim = Color(0xFF94A3B8)
)

/**
 * Current palette. Backed by Compose state so every screen using Lcd.* recomposes when the style
 * changes (Terminal Signal theme, a preset, or custom colours).
 */
object Lcd {
    var palette: LcdPalette by mutableStateOf(DefaultLcdPalette)
    val background get() = palette.background
    val ink get() = palette.ink
    val accent get() = palette.accent
    val dim get() = palette.dim
}

/** Small caps label in Silkscreen. */
@Composable
fun LcdLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Lcd.ink,
    size: Int = 11,
    letterSpacing: Int = 2,
    textAlign: TextAlign? = null,
    maxLines: Int = 1,
    weight: FontWeight = FontWeight.Normal
) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        style = TextStyle(
            fontFamily = SilkscreenFontFamily,
            fontWeight = weight,
            fontSize = size.sp,
            letterSpacing = letterSpacing.sp
        )
    )
}

/** Body text in IBM Plex Mono. */
@Composable
fun LcdText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Lcd.ink,
    size: Int = 14,
    weight: FontWeight = FontWeight.Normal,
    textAlign: TextAlign? = null,
    maxLines: Int = 1
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        style = TextStyle(
            fontFamily = PlexMonoFontFamily,
            fontWeight = weight,
            fontSize = size.sp
        )
    )
}

/** One-pixel frame around its content. */
@Composable
fun LcdFrame(
    modifier: Modifier = Modifier,
    contentPadding: Int = 8,
    color: Color = Lcd.ink,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .border(width = 1.dp, color = color, shape = RectangleShape)
            .padding(contentPadding.dp),
        content = content
    )
}

/** Vertical dotted rule. */
@Composable
fun LcdDottedRule(
    modifier: Modifier = Modifier,
    color: Color = Lcd.ink
) {
    Box(
        modifier = modifier.drawBehind {
            val dash = 2.dp.toPx()
            val gap = 2.dp.toPx()
            drawLine(
                color = color,
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f)
            )
        }
    )
}

/** Bottom-bar soft key: label on a filled block (or outlined when not filled). */
@Composable
fun LcdSoftKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    enabled: Boolean = true,
    color: Color = Lcd.ink,
    background: Color = Lcd.background
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha = if (enabled) 1f else 0.35f
    // Immediate, in-place press feedback: the soft key inverts while held. No layout shift.
    val fillColor: Color? = when {
        !enabled -> if (filled) color.copy(alpha = alpha) else null
        filled && pressed -> background
        filled -> color
        pressed -> color
        else -> null
    }
    val textColor = when {
        !enabled -> color.copy(alpha = alpha)
        filled && pressed -> color
        filled -> background
        pressed -> background
        else -> color
    }
    val boxModifier = Modifier
        .border(1.dp, color.copy(alpha = alpha), RectangleShape)
        .then(if (fillColor != null) Modifier.background(fillColor, RectangleShape) else Modifier)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
    Box(
        modifier = modifier
            .then(boxModifier)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        LcdLabel(text = label, color = textColor, size = 11, letterSpacing = 2)
    }
}

/** Floating status toast: overlays the screen without changing the layout height. */
@Composable
fun BoxScope.LcdToast(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    Box(
        modifier = modifier
            .align(Alignment.TopCenter)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(Lcd.background, RectangleShape)
            .border(1.dp, Lcd.accent, RectangleShape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        LcdText(
            text = text,
            size = 10,
            color = Lcd.accent,
            maxLines = 3,
            textAlign = TextAlign.Center
        )
    }
}
