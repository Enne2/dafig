package net.enne2.dafig.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/** Draws a 12x12 glyph as lit squares, hard edges at any size. */
@Composable
fun PixelIcon(
    rows: List<String>,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val grid = if (rows.isEmpty()) 12 else rows.size
        val cell = size.minDimension / grid
        val left = (size.width - cell * grid) / 2f
        val top = (size.height - cell * grid) / 2f
        for (row in 0 until grid) {
            val line = rows.getOrNull(row) ?: continue
            for (col in 0 until grid) {
                if (line.getOrNull(col) != '#') continue
                drawRect(
                    color = color,
                    topLeft = Offset(left + col * cell, top + row * cell),
                    size = Size(cell, cell)
                )
            }
        }
    }
}
