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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.enne2.dafig.HeartUiState
import net.enne2.dafig.ble.WatchState
import net.enne2.dafig.data.HrPoint
import net.enne2.dafig.ui.icons.DaFigGlyph
import net.enne2.dafig.ui.icons.PixelGlyph
import net.enne2.dafig.ui.icons.PixelIcon
import net.enne2.dafig.ui.theme.Lcd
import net.enne2.dafig.ui.theme.LcdFrame
import net.enne2.dafig.ui.theme.LcdLabel
import net.enne2.dafig.ui.theme.LcdSoftKey
import net.enne2.dafig.ui.theme.LcdText
import net.enne2.dafig.ui.theme.LcdToast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
private val dateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM HH:mm", Locale.ITALIAN)

@Composable
fun HeartScreen(
    state: WatchState,
    heart: HeartUiState,
    hasPermissions: Boolean,
    tabIndex: Int,
    onSelectTab: (Int) -> Unit,
    onMeasure: () -> Unit,
    onTodaySeries: () -> Unit,
    onHistory: () -> Unit,
    onSetHrInterval: (Int) -> Unit,
    onRequestPermissions: () -> Unit
) {
    val connected = state.selected != null && state.status == "PRONTO"
    val zone = ZoneId.systemDefault()
    val dayStart = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
    val latestOnce = heart.recent.firstOrNull()
    val bigValue = state.liveHeartRate ?: latestOnce?.bpm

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
                    text = if (connected) "CUORE" else "NON CONNESSO",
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
                // Live / last measurement panel.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.BATTERY.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "battito", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdLabel(
                            text = when {
                                state.measuring -> "MISURA…"
                                state.hrBusy != null -> state.hrBusy
                                else -> "PRONTO"
                            },
                            color = if (state.measuring) Lcd.accent else Lcd.dim,
                            size = 10,
                            letterSpacing = 1
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        LcdText(
                            text = bigValue?.toString() ?: "—",
                            size = 48,
                            weight = FontWeight.SemiBold,
                            color = Lcd.ink,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.width(8.dp))
                        LcdLabel(
                            text = "bpm",
                            size = 12,
                            letterSpacing = 2,
                            color = Lcd.dim,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }
                    if (latestOnce != null) {
                        Spacer(Modifier.height(4.dp))
                        LcdText(
                            text = "ultima: ${dateTimeFormatter.format(Instant.ofEpochMilli(latestOnce.timestamp).atZone(zone))} (${sourceLabel(latestOnce.source)})",
                            size = 10,
                            color = Lcd.dim,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Automatic heart-rate measurement interval (Da Fit timing heart rate, cmd 0x1F).
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.SYNC.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "battito automatico", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = state.hrAutoInterval?.let { net.enne2.dafig.ble.MoyoungSettings.hrIntervalLabel(it) } ?: "—",
                            size = 10,
                            color = Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        net.enne2.dafig.ble.MoyoungSettings.HR_INTERVAL_VALUES.forEach { value ->
                            LcdSoftKey(
                                label = if (value == 0) "OFF" else "${value * 5}M",
                                onClick = { onSetHrInterval(value) },
                                modifier = Modifier.weight(1f),
                                filled = state.hrAutoInterval == value,
                                enabled = connected
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Today's 5-minute series chart.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.SIGNAL.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "serie oggi", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(text = "${heart.today.size} campioni", size = 10, color = Lcd.dim)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (heart.today.isEmpty()) {
                        LcdText(
                            text = "nessun dato: premi OGGI",
                            size = 11,
                            color = Lcd.dim,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        HrChart(
                            points = heart.today,
                            dayStart = dayStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(90.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        val values = heart.today.map { it.bpm }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            LcdText("min ${values.min()}", size = 10, color = Lcd.dim, modifier = Modifier.weight(1f))
                            LcdText(
                                "media ${values.average().toInt()}",
                                size = 10,
                                color = Lcd.dim,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center
                            )
                            LcdText(
                                "max ${values.max()}",
                                size = 10,
                                color = Lcd.dim,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Recent single/history measurements.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(
                            rows = PixelGlyph.SYNC.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "misure", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(text = "${heart.recent.size}", size = 10, color = Lcd.dim)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (heart.recent.isEmpty()) {
                        LcdText(
                            text = "nessuna misura salvata",
                            size = 11,
                            color = Lcd.dim,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center
                        )
                    } else {
                        heart.recent.take(12).forEach { point ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                LcdText(
                                    text = dateTimeFormatter.format(
                                        Instant.ofEpochMilli(point.timestamp).atZone(zone)
                                    ),
                                    size = 11,
                                    color = Lcd.dim,
                                    modifier = Modifier.weight(1f)
                                )
                                LcdText(
                                    text = sourceLabel(point.source),
                                    size = 10,
                                    color = Lcd.dim,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center
                                )
                                LcdText(
                                    text = "${point.bpm} BPM",
                                    size = 12,
                                    color = Lcd.ink,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.End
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
                        label = if (state.measuring) "ferma" else "misura",
                        onClick = onMeasure,
                        modifier = Modifier.weight(1f),
                        filled = true,
                        enabled = connected || state.measuring
                    )
                    LcdSoftKey(
                        label = "oggi",
                        onClick = onTodaySeries,
                        modifier = Modifier.weight(1f),
                        filled = false,
                        enabled = connected
                    )
                    LcdSoftKey(
                        label = "storico",
                        onClick = onHistory,
                        modifier = Modifier.weight(1f),
                        filled = false,
                        enabled = connected
                    )
                }
            }
        }
        LcdToast(text = heart.message)
    }
}

private fun sourceLabel(source: String): String = when (source) {
    "ONCE" -> "MANUALE"
    "HISTORY" -> "STORICO"
    "SERIES" -> "SERIE"
    else -> source
}

@Composable
private fun HrChart(points: List<HrPoint>, dayStart: Long, modifier: Modifier = Modifier) {
    val dayLength = 24f * 60f * 60f * 1000f
    val minBpm = 40f
    val maxBpm = 180f
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // baseline
        drawLine(
            color = Lcd.ink.copy(alpha = 0.35f),
            start = androidx.compose.ui.geometry.Offset(0f, h),
            end = androidx.compose.ui.geometry.Offset(w, h),
            strokeWidth = 1.dp.toPx()
        )
        val slot = w / 288f
        val barWidth = max(1f, slot * 0.8f)
        for (p in points) {
            val frac = ((p.timestamp - dayStart).toFloat() / dayLength).coerceIn(0f, 1f)
            val x = frac * w
            val level = ((p.bpm - minBpm) / (maxBpm - minBpm)).coerceIn(0.04f, 1f)
            val barHeight = level * h
            drawRect(
                color = Lcd.ink,
                topLeft = androidx.compose.ui.geometry.Offset(x, h - barHeight),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight)
            )
        }
    }
}
