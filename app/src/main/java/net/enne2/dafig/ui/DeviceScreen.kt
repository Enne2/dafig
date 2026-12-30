package net.enne2.dafig.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.enne2.dafig.ble.DiscoveredWatch
import net.enne2.dafig.ble.WatchState
import net.enne2.dafig.ui.icons.DaFigGlyph
import net.enne2.dafig.ui.icons.PixelGlyph
import net.enne2.dafig.ui.icons.PixelIcon
import net.enne2.dafig.ui.theme.Lcd
import net.enne2.dafig.ui.theme.LcdDottedRule
import net.enne2.dafig.ui.theme.LcdFrame
import net.enne2.dafig.ui.theme.LcdLabel
import net.enne2.dafig.ui.theme.LcdSoftKey
import net.enne2.dafig.ui.theme.LcdText

@Composable
fun DeviceScreen(
    state: WatchState,
    hasPermissions: Boolean,
    savedAddress: String?,
    savedName: String?,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String) -> Unit,
    onConnectSaved: () -> Unit,
    onDisconnect: () -> Unit,
    onRequestPermissions: () -> Unit,
    tabIndex: Int = 0,
    onSelectTab: (Int) -> Unit = {}
) {
    val connected = state.selected != null &&
        (state.status == "PRONTO" || state.status.startsWith("INIZIALIZZAZIONE"))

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
            // Header: glyph + name on the left, protocol state on the right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DaFigGlyph(modifier = Modifier.size(24.dp), color = Lcd.ink)
                Spacer(Modifier.width(8.dp))
                LcdLabel(text = "Da Fig", size = 16, letterSpacing = 3, weight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                LcdLabel(
                    text = if (hasPermissions) state.status else "PERMESSI",
                    color = if (hasPermissions) Lcd.accent else Color(0xFFF87171),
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
                // Device panel.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PixelIcon(
                            rows = PixelGlyph.LINK.rows,
                            color = Lcd.ink,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdLabel(text = "dispositivo", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = state.softwareRevision ?: state.selected?.name ?: "—",
                            size = 11,
                            color = Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        LcdDottedRuleH(modifier = Modifier.fillMaxWidth().height(1.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    InfoRow("nome", state.selected?.name ?: savedName ?: "—")
                    InfoRow("indirizzo", state.selected?.address ?: savedAddress ?: "—")
                    InfoRow("firmware", state.watchFirmware ?: state.softwareRevision ?: "—")
                    InfoRow("protocollo", state.protocolName ?: state.manufacturer ?: "—")
                    val selected = state.selected
                    InfoRow(
                        "piattaforma",
                        selected?.platform?.let { p ->
                            if (selected.chipId != null) "$p · chip ${selected.chipId}" else p
                        } ?: "—"
                    )
                    InfoRow(
                        "funzioni",
                        selected?.function?.let { f -> "0x%04X".format(f) } ?: "—"
                    )
                    InfoRow("app watch", state.watchAppVersion ?: "—")
                    InfoRow("mtu", state.mtu?.toString() ?: "—")
                    BatteryRow(level = state.battery)
                }

                // Scan results.
                if (state.found.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PixelIcon(
                                rows = PixelGlyph.SIGNAL.rows,
                                color = Lcd.ink,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            LcdLabel(text = "trovati", size = 10, letterSpacing = 3)
                            Spacer(Modifier.weight(1f))
                            LcdText(text = "${state.found.size}", size = 11, color = Lcd.dim)
                        }
                        Spacer(Modifier.height(6.dp))
                        state.found.forEach { watch ->
                            FoundRow(
                                watch = watch,
                                selected = watch.address == state.selected?.address,
                                onClick = { onConnect(watch.address) }
                            )
                        }
                    }
                }

                // Frame log: the last raw protocol lines, useful while the client is new.
                if (state.logs.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                        LcdLabel(text = "log", size = 10, letterSpacing = 3)
                        Spacer(Modifier.height(4.dp))
                        state.logs.takeLast(14).forEach { line ->
                            LcdText(
                                text = line,
                                size = 9,
                                color = Lcd.dim,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(1.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Soft keys, in the bottom bar of an old phone.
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
                        label = if (state.scanning) "ferma" else "cerca",
                        onClick = { if (state.scanning) onStopScan() else onScan() },
                        modifier = Modifier.weight(1f),
                        filled = true
                    )
                    LcdSoftKey(
                        label = "connetti",
                        onClick = {
                            if (savedAddress != null) onConnectSaved()
                            else state.found.firstOrNull()?.let { onConnect(it.address) }
                        },
                        modifier = Modifier.weight(1f),
                        filled = false,
                        enabled = !state.scanning && (savedAddress != null || state.found.isNotEmpty())
                    )
                    LcdSoftKey(
                        label = if (connected) "chiudi" else "aggiorna",
                        onClick = if (connected) onDisconnect else onConnectSaved,
                        modifier = Modifier.weight(1f),
                        filled = false,
                        enabled = if (connected) true else savedAddress != null
                    )
                }
            }
        }
    }
}

@Composable
private fun LcdDottedRuleH(modifier: Modifier = Modifier, color: Color = Lcd.ink) {
    Box(
        modifier = modifier.drawBehind {
            val dash = 2.dp.toPx()
            val gap = 2.dp.toPx()
            drawLine(
                color = color,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f)
            )
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LcdLabel(
            text = label,
            size = 9,
            letterSpacing = 1,
            color = Lcd.dim,
            modifier = Modifier.width(96.dp)
        )
        LcdText(
            text = value,
            size = 12,
            color = Lcd.ink,
            maxLines = 2,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BatteryRow(level: Int?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LcdLabel(
            text = "batteria",
            size = 9,
            letterSpacing = 1,
            color = Lcd.dim,
            modifier = Modifier.width(96.dp)
        )
        if (level == null) {
            LcdText(text = "—", size = 12, color = Lcd.ink)
            return@Row
        }
        val filled = (level.coerceIn(0, 100) + 9) / 10
        Row(verticalAlignment = Alignment.CenterVertically) {
            repeat(10) { index ->
                Box(
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .width(10.dp)
                        .height(16.dp)
                        .background(if (index < filled) Lcd.ink else Lcd.background)
                )
            }
            Spacer(Modifier.width(6.dp))
            LcdText(text = "$level%", size = 14, weight = FontWeight.SemiBold, color = Lcd.ink)
        }
    }
}

@Composable
private fun FoundRow(watch: DiscoveredWatch, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LcdText(
            text = if (selected) ">" else " ",
            size = 12,
            color = Lcd.accent
        )
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            LcdText(text = watch.name, size = 13, color = Lcd.ink)
            LcdText(text = watch.address, size = 10, color = Lcd.dim)
        }
        Column(horizontalAlignment = Alignment.End) {
            LcdText(text = "${watch.rssi} dBm", size = 10, color = Lcd.dim)
            if (watch.firmwareType != null) {
                LcdText(
                    text = "${watch.firmwareType} ${watch.platform ?: ""}",
                    size = 9,
                    color = Lcd.dim
                )
            }
        }
    }
}
