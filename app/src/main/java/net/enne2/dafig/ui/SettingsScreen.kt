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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import net.enne2.dafig.notify.NotificationForwarder
import net.enne2.dafig.SettingsUiState
import net.enne2.dafig.StyleUiState
import net.enne2.dafig.ble.WatchState
import net.enne2.dafig.data.AlarmEntity
import net.enne2.dafig.data.ContactEntity
import net.enne2.dafig.ui.icons.DaFigGlyph
import net.enne2.dafig.ui.icons.PixelGlyph
import net.enne2.dafig.ui.icons.PixelIcon
import net.enne2.dafig.ui.theme.Lcd
import net.enne2.dafig.ui.theme.LcdFrame
import net.enne2.dafig.ui.theme.LcdLabel
import net.enne2.dafig.ui.theme.LcdSoftKey
import net.enne2.dafig.ui.theme.LcdText
import net.enne2.dafig.ui.theme.LcdToast
import net.enne2.dafig.ui.theme.PlexMonoFontFamily

private val dayLetters = listOf("L", "M", "M", "G", "V", "S", "D")

@Composable
fun SettingsScreen(
    state: WatchState,
    settings: SettingsUiState,
    hasPermissions: Boolean,
    tabIndex: Int,
    onSelectTab: (Int) -> Unit,
    onSaveAlarm: (Long, Int, Int, Int, Boolean) -> Unit,
    onDeleteAlarm: (Long) -> Unit,
    onSyncAlarms: () -> Unit,
    onReadAlarms: () -> Unit,
    onAddContact: (String, String) -> Unit,
    onDeleteContact: (Long) -> Unit,
    onSyncContacts: () -> Unit,
    onReadContacts: () -> Unit,
    onStopFindPhone: () -> Unit,
    onFindWatch: () -> Unit,
    onForwardNotifications: (Boolean) -> Unit,
    onSendTestNotifications: () -> Unit,
    onSetScreenTimeout: (Int) -> Unit,
    onSetQuickView: (Boolean) -> Unit,
    onSetQuickViewRange: (Int, Int) -> Unit,
    onRefreshScreen: () -> Unit,
    style: StyleUiState,
    onOpenStyle: () -> Unit
) {
    val connected = state.selected != null && state.status == "PRONTO"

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
                    text = if (connected) "IMPOSTA" else "NON CONNESSO",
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
                // App style: follows Terminal Signal unless the user picked another style.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "stile", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = if (style.choice == "follow") "SEGUE LAUNCHER" else "MANUALE",
                            size = 9,
                            color = Lcd.accent
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LcdText(text = style.effective.label, size = 14, weight = FontWeight.SemiBold)
                    LcdText(text = style.effective.source, size = 10, color = Lcd.dim)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LcdSoftKey(
                            label = "cambia stile",
                            onClick = onOpenStyle,
                            modifier = Modifier.weight(1f),
                            filled = false
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Notifications forwarding.
                val context = LocalContext.current
                var listenerEnabled by remember { mutableStateOf(false) }
                LifecycleResumeEffect(Unit) {
                    listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(context)
                        .contains(context.packageName)
                    onPauseOrDispose { }
                }
                val forwarded = NotificationForwarder.recent.collectAsState()
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "notifiche", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = if (listenerEnabled) "ACCESSO OK" else "ACCESSO NO",
                            size = 10,
                            color = if (listenerEnabled) Lcd.accent else Color(0xFFF87171)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!listenerEnabled) {
                            LcdSoftKey(
                                label = "abilita accesso",
                                onClick = {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                filled = true
                            )
                        }
                        LcdSoftKey(
                            label = if (settings.forwardNotifications) "inoltra: on" else "inoltra: off",
                            onClick = { onForwardNotifications(!settings.forwardNotifications) },
                            modifier = Modifier.weight(1f),
                            filled = false
                        )
                    }
                    if (listenerEnabled) {
                        Spacer(Modifier.height(6.dp))
                        LcdSoftKey(
                            label = "invia test notifiche",
                            onClick = onSendTestNotifications,
                            modifier = Modifier.fillMaxWidth(),
                            filled = false,
                            enabled = connected
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    var appRows by remember { mutableStateOf(NotificationForwarder.knownPackages(context)) }
                    LcdText(text = "app al watch", size = 10, color = Lcd.dim)
                    appRows.forEach { (pkg, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LcdText(text = label, size = 10, modifier = Modifier.weight(1f))
                            LcdSoftKey(
                                label = if (NotificationForwarder.isAllowed(pkg)) "on" else "off",
                                onClick = {
                                    NotificationForwarder.setAppAllowed(context, pkg, !NotificationForwarder.isAllowed(pkg))
                                    appRows = NotificationForwarder.knownPackages(context)
                                },
                                modifier = Modifier.width(56.dp),
                                filled = false
                            )
                        }
                    }
                    if (forwarded.value.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        val fmt = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)
                        forwarded.value.take(5).forEach { item ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                LcdText(
                                    text = fmt.format(Instant.ofEpochMilli(item.time).atZone(ZoneId.systemDefault())),
                                    size = 10,
                                    color = Lcd.dim,
                                    modifier = Modifier.width(40.dp)
                                )
                                LcdText(
                                    text = "${item.appName}: ${item.text}",
                                    size = 10,
                                    color = if (item.sent) Lcd.ink else Lcd.dim,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        LcdText(
                            text = "nessuna notifica inoltrata",
                            size = 10,
                            color = Lcd.dim
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Screen timeout and wake-on-wrist-raise (quick view).
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "schermo", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = state.displayTimeSeconds?.let { if (it >= 255) "SEMPRE" else "${it}S" } ?: "—",
                            size = 14,
                            color = Lcd.accent,
                            weight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    LcdText(text = "spegnimento automatico (max 30s)", size = 9, color = Lcd.dim)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5, 15, 30).forEach { sec ->
                            LcdSoftKey(
                                label = "${sec}s",
                                onClick = { onSetScreenTimeout(sec) },
                                modifier = Modifier.weight(1f),
                                filled = state.displayTimeSeconds == sec,
                                enabled = connected
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "sveglia al polso", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = when (state.quickViewEnabled) {
                                true -> "SÌ"
                                false -> "NO"
                                null -> "—"
                            },
                            size = 12,
                            color = if (state.quickViewEnabled == true) Lcd.accent else Lcd.dim,
                            weight = FontWeight.SemiBold
                        )
                    }
                    state.quickViewRangeText?.let {
                        LcdText(text = "fascia $it", size = 9, color = Lcd.dim)
                    }
                    Spacer(Modifier.height(6.dp))
                    var rangeStart by remember { mutableStateOf("00:00") }
                    var rangeEnd by remember { mutableStateOf("23:59") }
                    LaunchedEffect(state.quickViewStartMinutes, state.quickViewEndMinutes) {
                        state.quickViewStartMinutes?.let { m -> rangeStart = "%02d:%02d".format(m / 60, m % 60) }
                        state.quickViewEndMinutes?.let { m -> rangeEnd = "%02d:%02d".format(m / 60, m % 60) }
                    }
                    LcdText(text = "fascia personalizzata (da - a)", size = 9, color = Lcd.dim)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LcdField(
                            value = rangeStart,
                            onChange = { rangeStart = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5) },
                            placeholder = "hh:mm",
                            modifier = Modifier.weight(1f)
                        )
                        LcdText("-", size = 12)
                        LcdField(
                            value = rangeEnd,
                            onChange = { rangeEnd = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5) },
                            placeholder = "hh:mm",
                            modifier = Modifier.weight(1f)
                        )
                        LcdSoftKey(
                            label = "applica",
                            onClick = {
                                val sMin = parseHm(rangeStart)
                                val eMin = parseHm(rangeEnd)
                                onSetQuickViewRange(sMin ?: -1, eMin ?: -1)
                            },
                            modifier = Modifier.weight(1f),
                            filled = false,
                            enabled = connected
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LcdSoftKey(
                        label = "tutto il giorno",
                        onClick = {
                            rangeStart = "00:00"
                            rangeEnd = "23:59"
                            onSetQuickViewRange(0, 1439)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        filled = false,
                        enabled = connected
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LcdSoftKey(
                            label = "attiva polso",
                            onClick = { onSetQuickView(true) },
                            modifier = Modifier.weight(1f),
                            filled = state.quickViewEnabled == true,
                            enabled = connected
                        )
                        LcdSoftKey(
                            label = "disattiva",
                            onClick = { onSetQuickView(false) },
                            modifier = Modifier.weight(1f),
                            filled = false,
                            enabled = connected && state.quickViewEnabled != false
                        )
                        LcdSoftKey(
                            label = "leggi",
                            onClick = onRefreshScreen,
                            modifier = Modifier.weight(1f),
                            filled = false,
                            enabled = connected
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Spacer(Modifier.height(8.dp))

                // Find watch (phone → watch): cmd 0x61.
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "trova orologio", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = if (connected) "PRONTO" else "NON CONNESSO",
                            size = 10,
                            color = if (connected) Lcd.accent else Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LcdSoftKey(
                        label = "chiama orologio",
                        onClick = onFindWatch,
                        modifier = Modifier.fillMaxWidth(),
                        filled = true,
                        enabled = connected
                    )
                    LcdText(
                        text = "il watch vibra e squilla per farsi trovare",
                        size = 9,
                        color = Lcd.dim,
                        maxLines = 2
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Find phone (watch → phone).
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "trova telefono", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = if (state.findPhoneRinging) "SQUILLA" else "PRONTO",
                            size = 10,
                            color = if (state.findPhoneRinging) Lcd.accent else Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (state.findPhoneRinging) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            LcdSoftKey(
                                label = "ferma squillo",
                                onClick = onStopFindPhone,
                                modifier = Modifier.weight(1f),
                                filled = true
                            )
                        }
                    } else {
                        LcdText(
                            text = "attivalo dall'orologio: il telefono squilla e vibra",
                            size = 10,
                            color = Lcd.dim,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Alarms.
                var alarmHour by remember { mutableStateOf("07") }
                var alarmMinute by remember { mutableStateOf("00") }
                var alarmMask by remember { mutableIntStateOf(0) }
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "sveglie", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = state.watchAlarms?.let { "watch: $it" } ?: "${settings.alarms.size}",
                            size = 10,
                            color = Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (settings.alarms.isEmpty()) {
                        LcdText(text = "nessuna sveglia", size = 11, color = Lcd.dim)
                    } else {
                        settings.alarms.forEach { alarm ->
                            AlarmRow(alarm = alarm, onDelete = { onDeleteAlarm(alarm.id) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdField(
                            value = alarmHour,
                            onChange = { alarmHour = it.filter(Char::isDigit).take(2) },
                            placeholder = "hh",
                            numeric = true,
                            modifier = Modifier.width(56.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        LcdText(":", size = 14)
                        Spacer(Modifier.width(4.dp))
                        LcdField(
                            value = alarmMinute,
                            onChange = { alarmMinute = it.filter(Char::isDigit).take(2) },
                            placeholder = "mm",
                            numeric = true,
                            modifier = Modifier.width(56.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        LcdSoftKey(
                            label = "aggiungi",
                            onClick = {
                                val h = alarmHour.toIntOrNull()?.coerceIn(0, 23)
                                val m = alarmMinute.toIntOrNull()?.coerceIn(0, 59)
                                if (h != null && m != null) {
                                    onSaveAlarm(0, h, m, alarmMask, true)
                                    alarmHour = "%02d".format(h)
                                    alarmMinute = "%02d".format(m)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            filled = false
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        dayLetters.forEachIndexed { index, letter ->
                            val on = (alarmMask and (1 shl index)) != 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .border(1.dp, Lcd.ink)
                                    .background(if (on) Lcd.ink else Lcd.background)
                                    .clickableNoRipple {
                                        alarmMask = alarmMask xor (1 shl index)
                                    }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LcdLabel(
                                    text = letter,
                                    size = 10,
                                    letterSpacing = 0,
                                    color = if (on) Lcd.background else Lcd.ink
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LcdSoftKey(
                            label = "invia sveglie",
                            onClick = onSyncAlarms,
                            modifier = Modifier.weight(1f),
                            filled = true,
                            enabled = connected
                        )
                        LcdSoftKey(
                            label = "leggi",
                            onClick = onReadAlarms,
                            modifier = Modifier.weight(1f),
                            filled = false,
                            enabled = connected
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Contacts.
                var contactName by remember { mutableStateOf("") }
                var contactNumber by remember { mutableStateOf("") }
                LcdFrame(modifier = Modifier.fillMaxWidth(), contentPadding = 8) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdLabel(text = "contatti", size = 10, letterSpacing = 3)
                        Spacer(Modifier.weight(1f))
                        LcdText(
                            text = state.contactCount?.let { "watch: $it" } ?: "${settings.contacts.size}/8",
                            size = 10,
                            color = Lcd.dim
                        )
                    }
                    if (state.contactConfig != null) {
                        LcdText(
                            text = state.contactConfig,
                            size = 10,
                            color = Lcd.dim
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    if (settings.contacts.isEmpty()) {
                        LcdText(text = "nessun contatto", size = 11, color = Lcd.dim)
                    } else {
                        settings.contacts.forEach { contact ->
                            ContactRow(contact = contact, onDelete = { onDeleteContact(contact.id) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LcdField(
                            value = contactName,
                            onChange = { contactName = it.take(20) },
                            placeholder = "nome",
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(4.dp))
                        LcdField(
                            value = contactNumber,
                            onChange = { contactNumber = it.filter { c -> c.isDigit() || c == '+' }.take(20) },
                            placeholder = "numero",
                            numeric = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LcdSoftKey(
                            label = "salva",
                            onClick = {
                                onAddContact(contactName, contactNumber)
                                contactName = ""
                                contactNumber = ""
                            },
                            modifier = Modifier.weight(1f),
                            filled = false
                        )
                        LcdSoftKey(
                            label = "invia",
                            onClick = onSyncContacts,
                            modifier = Modifier.weight(1f),
                            filled = true,
                            enabled = connected
                        )
                        LcdSoftKey(
                            label = "leggi",
                            onClick = onReadContacts,
                            modifier = Modifier.weight(1f),
                            filled = false,
                            enabled = connected
                        )
                    }
                }
            }
        }
        LcdToast(text = settings.message ?: state.contactResult)
    }
}

@Composable
private fun AlarmRow(alarm: AlarmEntity, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LcdText(
            text = "%02d:%02d".format(alarm.hour, alarm.minute),
            size = 14,
            weight = FontWeight.SemiBold,
            modifier = Modifier.width(64.dp)
        )
        LcdText(
            text = repeatLabel(alarm.repeatMask),
            size = 10,
            color = Lcd.dim,
            modifier = Modifier.weight(1f)
        )
        LcdSoftKey(label = "x", onClick = onDelete, filled = false)
    }
}

@Composable
private fun ContactRow(contact: ContactEntity, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            LcdText(text = contact.name, size = 12)
            LcdText(text = contact.number, size = 10, color = Lcd.dim)
        }
        LcdSoftKey(label = "x", onClick = onDelete, filled = false)
    }
}

private fun repeatLabel(mask: Int): String = when (mask) {
    0 -> "UNA VOLTA"
    127 -> "OGNI GIORNO"
    else -> dayLetters.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }.joinToString(" ")
}

@Composable
private fun LcdField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false
) {
    Box(
        modifier = modifier
            .border(1.dp, Lcd.ink)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        if (value.isEmpty()) {
            LcdText(text = placeholder, size = 12, color = Lcd.dim.copy(alpha = 0.6f))
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = PlexMonoFontFamily,
                fontSize = 12.sp,
                color = Lcd.ink
            ),
            cursorBrush = SolidColor(Lcd.accent),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick
    )


private fun parseHm(text: String): Int? {
    val clean = text.trim().replace(":", "")
    if (clean.length !in 3..4 || !clean.all { it.isDigit() }) return null
    val h = clean.dropLast(2).toIntOrNull() ?: return null
    val m = clean.takeLast(2).toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return h * 60 + m
}
