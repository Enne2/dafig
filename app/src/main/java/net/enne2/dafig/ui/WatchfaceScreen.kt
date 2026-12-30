package net.enne2.dafig.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.enne2.dafig.ble.WatchState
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
fun WatchfaceScreen(
    state: WatchState,
    hasPermissions: Boolean,
    tabIndex: Int,
    onSelectTab: (Int) -> Unit,
    onRefresh: () -> Unit,
    onUpload: (Bitmap) -> Unit,
    onReset: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val connected = state.selected != null && state.status == "PRONTO"
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<Bitmap?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeSampled(context, uri, 1024) }
                if (bmp != null) picked = bmp
            }
        }
    }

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
                    text = if (connected) "QUADRO" else "NON CONNESSO",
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
                // Preview and photo picker.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "quadrante personale", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdLabel(
                            text = if (state.watchfaceBusy) "INVIO ${state.watchfaceProgress}%" else "PRONTO",
                            size = 10,
                            color = if (state.watchfaceBusy) Lcd.accent else Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .clip(CircleShape)
                                .border(1.dp, Lcd.accent, CircleShape)
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = picked
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "anteprima quadrante",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                LcdText(text = "scegli una foto", size = 11, color = Lcd.dim)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LcdProgress(fraction = if (state.watchfaceBusy) state.watchfaceProgress / 100f else 0f)
                    Spacer(Modifier.height(6.dp))
                    LcdText(
                        text = "la foto sostituisce lo sfondo del quadrante 0 (240×240) sul watch",
                        size = 10,
                        color = Lcd.dim,
                        maxLines = 2
                    )
                }

                // Watch capabilities and current watchface layout.
                Spacer(Modifier.height(8.dp))
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "capacità watch", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        if (connected) {
                            LcdText(
                                text = "aggiorna",
                                size = 10,
                                color = Lcd.accent,
                                modifier = Modifier.clickable { onRefresh() }
                            )
                            Spacer(Modifier.width(8.dp))
                            LcdText(
                                text = "predefinito",
                                size = 10,
                                color = Lcd.dim,
                                modifier = Modifier.clickable { onReset() }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    LcdDottedRuleH(modifier = Modifier.fillMaxWidth().height(1.dp))
                    Spacer(Modifier.height(4.dp))
                    InfoLine("watchface", state.watchfaceInfo ?: "—")
                    InfoLine("supporto", state.watchfaceSupport ?: "—")
                    val lay = state.watchfaceLayout
                    InfoLine(
                        "layout",
                        if (lay != null) {
                            "pos ${lay.timePosition} top ${lay.timeTopContent} bottom ${lay.timeBottomContent} · colore %04X".format(lay.textColor565)
                        } else "—"
                    )
                    InfoLine(
                        "dimensioni",
                        if (lay != null) {
                            "${lay.width}×${lay.height} · thumb ${lay.thumbWidth}×${lay.thumbHeight} · ${when (lay.compression) { 255 -> "ORIGINAL"; 0 -> "LZO"; else -> "comp ${lay.compression}" }}"
                        } else "—"
                    )
                    InfoLine("sfondo", lay?.md5 ?: "—")
                    InfoLine("caratteristiche", state.feeaChars ?: "—")
                }
            }

            Spacer(Modifier.height(8.dp))

            if (!hasPermissions) {
                LcdSoftKey(
                    label = "concedi permessi",
                    onClick = onRequestPermissions,
                    modifier = Modifier.fillMaxWidth(),
                    filled = true
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LcdSoftKey(
                        label = "scegli foto",
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f),
                        filled = false
                    )
                    LcdSoftKey(
                        label = "invia",
                        onClick = {
                            val bmp = picked
                            if (bmp != null && connected && !state.watchfaceBusy) onUpload(bmp)
                            else if (bmp == null) {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        filled = true,
                        enabled = connected && picked != null && !state.watchfaceBusy
                    )
                }
            }
        }
        LcdToast(text = state.watchfaceMessage)
    }
}

@Composable
private fun LcdProgress(fraction: Float) {
    val f = fraction.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .border(1.dp, Lcd.ink)
            .padding(1.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(f)
                .height(8.dp)
                .background(Lcd.accent)
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        LcdText(text = label, size = 10, color = Lcd.dim, modifier = Modifier.width(96.dp))
        LcdText(text = value, size = 10, color = Lcd.ink, modifier = Modifier.weight(1f), maxLines = 2)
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

private fun decodeSampled(context: Context, uri: Uri, maxSide: Int): Bitmap? {
    return try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (maxOf(w, h) / sample > maxSide) sample *= 2
        val opts2 = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts2) }
    } catch (t: Throwable) {
        null
    }
}

