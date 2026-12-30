package net.enne2.dafig.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.enne2.dafig.SleepUiState
import net.enne2.dafig.ble.WatchState
import net.enne2.dafig.data.SleepDay
import net.enne2.dafig.data.SleepSegment
import net.enne2.dafig.ui.icons.DaFigGlyph
import net.enne2.dafig.ui.icons.PixelGlyph
import net.enne2.dafig.ui.icons.PixelIcon
import net.enne2.dafig.ui.theme.Lcd
import net.enne2.dafig.ui.theme.LcdFrame
import net.enne2.dafig.ui.theme.LcdLabel
import net.enne2.dafig.ui.theme.LcdSoftKey
import net.enne2.dafig.ui.theme.LcdText
import net.enne2.dafig.ui.theme.LcdToast

@Composable
fun SleepScreen(
    state: WatchState,
    sleep: SleepUiState,
    hasPermissions: Boolean,
    tabIndex: Int,
    onSelectTab: (Int) -> Unit,
    onRefreshSleep: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val connected = state.selected != null && state.status == "PRONTO"
    val latest = sleep.days.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Lcd.background)
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DaFigGlyph(modifier = Modifier.size(24.dp), color = Lcd.ink)
                Spacer(Modifier.width(8.dp))
                LcdLabel(text = "Da Fig", size = 16, letterSpacing = 3, weight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                LcdLabel(
                    text = when {
                        !connected -> "NON CONNESSO"
                        state.sleepBusy != null -> state.sleepBusy
                        else -> "SONNO"
                    },
                    color = if (connected) Lcd.accent else Color(0xFFF87171),
                    size = 10,
                    letterSpacing = 1
                )
            }

            Spacer(Modifier.height(8.dp))
            ScreenTabs(selected = tabIndex, onSelect = onSelectTab)
            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.SYNC.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "ultima notte", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = latest?.date?.let { "%02d/%02d".format(it.dayOfMonth, it.monthValue) } ?: "—",
                            size = 11,
                            color = Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (latest == null || latest.segments.isEmpty()) {
                        LcdText(
                            text = "nessun dato: premi AGGIORNA",
                            size = 11,
                            color = Lcd.dim,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            LcdText(
                                text = durationLabel(latest.totalMin),
                                size = 40,
                                weight = FontWeight.SemiBold,
                                color = Lcd.ink
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        LcdText(
                            text = "${minuteLabel(latest.startMin)} → ${minuteLabel(latest.endMin)}",
                            size = 11,
                            color = Lcd.dim,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SleepTimeline(
                            day = latest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            PhaseCell("leggero", latest.lightMin, Modifier.weight(1f), Lcd.ink.copy(alpha = 0.55f))
                            PhaseCell("profondo", latest.deepMin, Modifier.weight(1f), Lcd.ink)
                            PhaseCell("rem", latest.remMin, Modifier.weight(1f), Lcd.accent)
                            PhaseCell("veglia", latest.awakeMin, Modifier.weight(1f), Lcd.dim)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.SIGNAL.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "storico", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(text = "${sleep.days.size} notti", size = 10, color = Lcd.dim)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (sleep.days.isEmpty()) {
                        LcdText(
                            text = "nessuna notte salvata",
                            size = 11,
                            color = Lcd.dim,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        sleep.days.forEach { day ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LcdText(
                                    text = "%02d/%02d".format(day.date.dayOfMonth, day.date.monthValue),
                                    size = 12,
                                    color = Lcd.ink,
                                    modifier = Modifier.width(48.dp)
                                )
                                LcdText(
                                    text = durationLabel(day.totalMin),
                                    size = 12,
                                    color = Lcd.ink,
                                    modifier = Modifier.weight(1f)
                                )
                                LcdText(
                                    text = "L ${day.lightMin} P ${day.deepMin} R ${day.remMin}",
                                    size = 10,
                                    color = Lcd.dim,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(2f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (!hasPermissions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LcdSoftKey(
                        label = "concedi permessi",
                        onClick = onRequestPermissions,
                        modifier = Modifier.weight(1f),
                        filled = true
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LcdSoftKey(
                        label = "aggiorna",
                        onClick = onRefreshSleep,
                        modifier = Modifier.weight(1f),
                        filled = true,
                        enabled = connected
                    )
                }
            }
        }
        LcdToast(text = sleep.message)
    }
}

@Composable
private fun PhaseCell(label: String, minutes: Int, modifier: Modifier = Modifier, swatch: Color) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(4.dp)
                .background(swatch)
        )
        Spacer(Modifier.height(3.dp))
        LcdLabel(text = label, size = 8, letterSpacing = 1, color = Lcd.dim)
        LcdText(text = durationLabel(minutes), size = 11, color = Lcd.ink)
    }
}

private fun durationLabel(minutes: Int): String = "${minutes / 60}h ${minutes % 60}m"

private fun minuteLabel(minutes: Int): String = "%02d:%02d".format((minutes / 60) % 24, minutes % 60)

@Composable
private fun SleepTimeline(day: SleepDay, modifier: Modifier = Modifier) {
    val segments: List<SleepSegment> = day.segments
    val from = day.startMin
    val to = maxOf(day.endMin, from + 1)
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val span = (to - from).toFloat()
        // frame
        drawRect(
            color = Lcd.ink.copy(alpha = 0.35f),
            topLeft = Offset(0f, 0f),
            size = Size(w, h),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
        )
        for (segment in segments) {
            val x0 = ((segment.startMin - from) / span) * w
            val x1 = ((segment.endMin - from) / span) * w
            drawRect(
                color = phaseColor(segment.state),
                topLeft = Offset(x0, 1.dp.toPx()),
                size = Size((x1 - x0).coerceAtLeast(1f), h - 2.dp.toPx())
            )
        }
    }
}

private fun phaseColor(state: Int): Color = when (state) {
    0 -> Lcd.dim
    1 -> Lcd.ink.copy(alpha = 0.55f)
    2 -> Lcd.ink
    3 -> Lcd.accent
    else -> Lcd.dim
}
