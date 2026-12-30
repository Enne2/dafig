package net.enne2.dafig.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.enne2.dafig.StyleUiState
import net.enne2.dafig.style.StyleCatalog
import net.enne2.dafig.ui.icons.DaFigGlyph
import net.enne2.dafig.ui.icons.PixelGlyph
import net.enne2.dafig.ui.icons.PixelIcon
import net.enne2.dafig.ui.theme.Lcd
import net.enne2.dafig.ui.theme.LcdFrame
import net.enne2.dafig.ui.theme.LcdLabel
import net.enne2.dafig.ui.theme.LcdPalette
import net.enne2.dafig.ui.theme.LcdSoftKey
import net.enne2.dafig.ui.theme.LcdText
import net.enne2.dafig.ui.theme.LcdToast
import net.enne2.dafig.ui.theme.PlexMonoFontFamily

@Composable
fun StyleScreen(
    style: StyleUiState,
    hasPermissions: Boolean,
    onSelectFollow: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onApplyCustom: (String, String, String, String) -> Unit,
    onBack: () -> Unit
) {
    val darkSystem = isSystemInDarkTheme()
    val effective = style.effective.palette
    var bg by remember(effective) { mutableStateOf(StyleCatalog.hex(effective.background)) }
    var ink by remember(effective) { mutableStateOf(StyleCatalog.hex(effective.ink)) }
    var accent by remember(effective) { mutableStateOf(StyleCatalog.hex(effective.accent)) }
    var dim by remember(effective) { mutableStateOf(StyleCatalog.hex(effective.dim)) }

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
                LcdLabel(text = "STILE", color = Lcd.accent, size = 10, letterSpacing = 1)
            }
            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                // Active style.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "stile attivo", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(text = if (style.choice == "follow") "SEGUE LAUNCHER" else "SCELTA MANUALE", size = 9, color = Lcd.accent)
                    }
                    Spacer(Modifier.height(6.dp))
                    LcdText(text = style.effective.label, size = 18, weight = FontWeight.SemiBold)
                    LcdText(text = style.effective.source, size = 10, color = Lcd.dim)
                    Spacer(Modifier.height(8.dp))
                    PaletteStrip(palette = effective)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Lcd.ink)
                            .background(effective.background)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LcdText(text = "12:34", color = effective.ink, size = 20, weight = FontWeight.SemiBold)
                        Spacer(Modifier.width(10.dp))
                        LcdText(text = "ANTEPRIMA", color = effective.accent, size = 10)
                        Spacer(Modifier.weight(1f))
                        LcdText(text = "88%", color = effective.dim, size = 11)
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Follow Terminal Signal.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectFollow() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            LcdLabel(text = "segui terminal signal", size = 10, letterSpacing = 3)
                            val lt = style.launcherTheme
                            LcdText(
                                text = if (lt != null) "${lt.label} · ${if (lt.dark) "scuro" else "chiaro"}"
                                else "Terminal Signal non disponibile · fallback LCD Midnight",
                                size = 10,
                                color = Lcd.dim,
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (style.choice == "follow") LcdLabel(text = "OK", color = Lcd.accent, size = 10)
                    }
                    if (style.launcherTheme != null) {
                        Spacer(Modifier.height(6.dp))
                        PaletteStrip(
                            palette = LcdPalette(
                                style.launcherTheme.background,
                                style.launcherTheme.foreground,
                                style.launcherTheme.accent,
                                style.launcherTheme.dim
                            )
                        )
                    }
                    LcdText(
                        text = "predefinito: se non scegli un altro stile, Da Fig usa i colori del launcher",
                        size = 9,
                        color = Lcd.dim,
                        maxLines = 2
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Presets.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    LcdLabel(text = "stili", size = 10, letterSpacing = 3)
                    Spacer(Modifier.height(4.dp))
                    StyleCatalog.presets.forEach { preset ->
                        val p = StyleCatalog.paletteFor(preset, darkSystem)
                        val selected = style.choice == "preset:${preset.id}"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) Lcd.ink.copy(alpha = 0.10f) else Color.Transparent)
                                .clickable { onSelectPreset(preset.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PaletteSwatch(p)
                            Spacer(Modifier.width(8.dp))
                            LcdText(
                                text = preset.label,
                                size = 11,
                                color = if (selected) Lcd.accent else Lcd.ink,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) LcdLabel(text = "OK", color = Lcd.accent, size = 9)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Custom palette.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "personalizzato", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = "carica attuali",
                            size = 9,
                            color = Lcd.accent,
                            modifier = Modifier.clickable {
                                bg = StyleCatalog.hex(effective.background)
                                ink = StyleCatalog.hex(effective.ink)
                                accent = StyleCatalog.hex(effective.accent)
                                dim = StyleCatalog.hex(effective.dim)
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    ColorField("sfondo", bg) { bg = it }
                    ColorField("inchiostro", ink) { ink = it }
                    ColorField("accento", accent) { accent = it }
                    ColorField("tenue", dim) { dim = it }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PaletteStrip(LcdPalette(
                            StyleCatalog.parseHex(bg) ?: effective.background,
                            StyleCatalog.parseHex(ink) ?: effective.ink,
                            StyleCatalog.parseHex(accent) ?: effective.accent,
                            StyleCatalog.parseHex(dim) ?: effective.dim
                        ), modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        LcdSoftKey(
                            label = "applica",
                            onClick = { onApplyCustom(bg, ink, accent, dim) },
                            filled = true
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            LcdSoftKey(
                label = "indietro",
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
                filled = true
            )
        }
        LcdToast(text = style.message)
    }
}

@Composable
private fun PaletteStrip(palette: LcdPalette, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().height(12.dp)) {
        Box(Modifier.weight(2f).fillMaxSize().background(palette.background).border(1.dp, Lcd.ink))
        Box(Modifier.weight(1f).fillMaxSize().background(palette.ink))
        Box(Modifier.weight(1f).fillMaxSize().background(palette.accent))
        Box(Modifier.weight(1f).fillMaxSize().background(palette.dim))
    }
}

@Composable
private fun PaletteSwatch(palette: LcdPalette) {
    Row(modifier = Modifier.width(44.dp).height(14.dp).border(1.dp, Lcd.ink)) {
        Box(Modifier.weight(2f).fillMaxSize().background(palette.background))
        Box(Modifier.weight(1f).fillMaxSize().background(palette.ink))
        Box(Modifier.weight(1f).fillMaxSize().background(palette.accent))
    }
}

@Composable
private fun ColorField(label: String, value: String, onChange: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LcdText(text = label, size = 10, color = Lcd.dim, modifier = Modifier.width(82.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .border(1.dp, Lcd.ink)
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.filter { c -> c.isLetterOrDigit() || c == '#' }.take(9)) },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = PlexMonoFontFamily,
                    fontSize = 12.sp,
                    color = Lcd.ink
                ),
                cursorBrush = SolidColor(Lcd.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
