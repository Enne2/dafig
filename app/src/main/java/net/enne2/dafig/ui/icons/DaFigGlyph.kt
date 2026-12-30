package net.enne2.dafig.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import net.enne2.dafig.R

/** Monochrome fig-with-clock glyph used in the top bars. */
@Composable
fun DaFigGlyph(modifier: Modifier = Modifier, color: Color = Color.White) {
    Image(
        painter = painterResource(R.drawable.ic_stat_dafig),
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = modifier
    )
}
