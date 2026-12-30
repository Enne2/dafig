package net.enne2.dafig

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.enne2.dafig.ble.MoyoungWatchface
import net.enne2.dafig.ble.WatchBleClient
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.enne2.dafig.data.DaFigDatabase
import android.content.res.Configuration
import android.database.ContentObserver
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import net.enne2.dafig.data.AlarmEntity
import net.enne2.dafig.data.ContactEntity
import net.enne2.dafig.data.HeartRepository
import net.enne2.dafig.data.HrPoint
import net.enne2.dafig.data.SleepDay
import net.enne2.dafig.data.SleepRepository
import net.enne2.dafig.style.LauncherTheme
import net.enne2.dafig.style.LauncherThemeClient
import net.enne2.dafig.style.ResolvedStyle
import net.enne2.dafig.style.StyleCatalog

data class HeartUiState(
    val today: List<HrPoint> = emptyList(),
    val recent: List<HrPoint> = emptyList(),
    val message: String? = null
)

data class SleepUiState(
    val days: List<SleepDay> = emptyList(),
    val message: String? = null
)

data class SettingsUiState(
    val alarms: List<AlarmEntity> = emptyList(),
    val contacts: List<ContactEntity> = emptyList(),
    val forwardNotifications: Boolean = true,
    val message: String? = null
)

data class StyleUiState(
    val choice: String = "follow",
    val effective: ResolvedStyle = StyleCatalog.resolve("follow", null, false),
    val launcherTheme: LauncherTheme? = null,
    val message: String? = null
)

class DeviceViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("dafig", android.content.Context.MODE_PRIVATE)
    private val client = WatchBleClient.shared(app)
    private val database = DaFigDatabase.get(app)
    private val repository = HeartRepository(database.heartRateDao())
    private val sleepRepository = SleepRepository(database.sleepDao())
    private val settingsDao = database.settingsDao()

    val state = client.state

    private val _heart = MutableStateFlow(HeartUiState())
    val heart: StateFlow<HeartUiState> = _heart

    private val _sleep = MutableStateFlow(SleepUiState())
    val sleep: StateFlow<SleepUiState> = _sleep

    private val styleClient = LauncherThemeClient(app)
    private val _style = MutableStateFlow(StyleUiState())
    val style: StateFlow<StyleUiState> = _style
    private val styleObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshStyle()
        }
    }

    private val _settings = MutableStateFlow(
        SettingsUiState(
            forwardNotifications = prefs.getBoolean("forward_notifications", true)
        )
    ).also { state ->
        net.enne2.dafig.notify.NotificationForwarder.enabled = state.value.forwardNotifications
    }
    val settings: StateFlow<SettingsUiState> = _settings

    private var ringtone: Ringtone? = null

    var savedAddress: String? = prefs.getString("address", null)
        private set

    var savedName: String? = prefs.getString("name", null)
        private set

    init {
        client.onSeries = { samples ->
            viewModelScope.launch {
                repository.saveSeries(samples)
                refreshHeart()
                _heart.update { it.copy(message = "SERIE OGGI SALVATA (${samples.count { v -> v in 40..200 }} CAMPIONI)") }
            }
        }
        client.onHistory = { records ->
            viewModelScope.launch {
                repository.saveHistory(records)
                refreshHeart()
                _heart.update { it.copy(message = "STORICO SALVATO (${records.size} MISURE)") }
            }
        }
        client.onOnce = { bpm ->
            viewModelScope.launch {
                repository.saveOnce(System.currentTimeMillis(), bpm)
                refreshHeart()
                _heart.update { it.copy(message = "MISURA SALVATA: ${bpm} BPM") }
            }
        }
        client.onSleepDay = { dayIndex, segments ->
            viewModelScope.launch {
                val date = SleepRepository.sleepDateForDayIndex(dayIndex)
                sleepRepository.saveDay(date, segments)
                refreshSleep()
                _sleep.update {
                    it.copy(
                        message = if (segments.isEmpty()) {
                            "NESSUN SONNO REGISTRATO ($date)"
                        } else {
                            "SONNO SALVATO: ${segments.sumOf { s -> s.durationMin }} MIN"
                        }
                    )
                }
            }
        }
        client.onWatchAlarms = { alarms ->
            _settings.update { it.copy(message = "OROLOGIO: ${alarms.size} SVEGLIE") }
        }
        client.onContactResult = { id, ok ->
            if (!ok) _settings.update { it.copy(message = "CONTATTO #$id FALLITO") }
        }
        client.onFindPhone = { start ->
            if (start) startPhoneRing() else stopPhoneRingLocal()
        }
        viewModelScope.launch { refreshHeart() }
        viewModelScope.launch { refreshSleep() }
        viewModelScope.launch { refreshSettings() }
        styleClient.registerObserver(styleObserver)
        refreshStyle()
        // Auto-sync once per connection, as soon as the startup handshake is done.
        viewModelScope.launch {
            client.state
                .map { it.status == "PRONTO" && it.selected != null }
                .distinctUntilChanged()
                .collect { ready ->
                    if (ready && client.shouldAutoSyncToday()) {
                        client.queryTodayHeartRate()
                        kotlinx.coroutines.delay(2500)
                        client.queryHistoryHeartRate()
                        kotlinx.coroutines.delay(1200)
                        client.querySleepHistory()
                    }
                }
        }
    }

    fun refreshHeart() {
        viewModelScope.launch {
            val today = repository.todaySeries()
            val recent = repository.recentMeasurements(30)
            _heart.update { it.copy(today = today, recent = recent) }
        }
    }

    fun measureNow() {
        if (state.value.measuring) client.stopMeasureOnce() else client.startMeasureOnce()
    }

    fun queryTodaySeries() = client.queryTodayHeartRate()

    fun queryHistory() = client.queryHistoryHeartRate()

    fun refreshSleep() {
        viewModelScope.launch {
            val days = sleepRepository.recentDays(7)
            _sleep.update { it.copy(days = days) }
        }
    }

    fun querySleep() = client.querySleepHistory()

    // ---------------------------------------------------------- settings

    fun refreshSettings() {
        viewModelScope.launch {
            val alarms = settingsDao.alarms()
            val contacts = settingsDao.contacts()
            _settings.update { it.copy(alarms = alarms, contacts = contacts) }
        }
    }

    fun saveAlarm(id: Long, hour: Int, minute: Int, repeatMask: Int, enabled: Boolean) {
        viewModelScope.launch {
            settingsDao.saveAlarm(AlarmEntity(id = id, hour = hour, minute = minute, repeatMask = repeatMask, enabled = enabled))
            refreshSettings()
        }
    }

    fun deleteAlarm(id: Long) {
        viewModelScope.launch {
            settingsDao.deleteAlarm(id)
            refreshSettings()
        }
    }

    fun syncAlarms() {
        viewModelScope.launch {
            val alarms = settingsDao.alarms()
            client.deleteAllAlarms()
            kotlinx.coroutines.delay(400)
            alarms.forEachIndexed { index, alarm ->
                client.addAlarm(index, alarm.hour, alarm.minute, alarm.repeatMask, alarm.enabled)
                kotlinx.coroutines.delay(200)
            }
            _settings.update { it.copy(message = "INVIATE ${alarms.size} SVEGLIE") }
        }
    }

    fun readAlarms() = client.queryAlarms()

    fun addContact(name: String, number: String) {
        val cleanName = name.trim()
        val cleanNumber = number.trim()
        if (cleanName.isEmpty() || cleanNumber.isEmpty()) return
        viewModelScope.launch {
            if (settingsDao.contacts().size >= 8) {
                _settings.update { it.copy(message = "MASSIMO 8 CONTATTI") }
                return@launch
            }
            settingsDao.saveContact(ContactEntity(name = cleanName, number = cleanNumber))
            refreshSettings()
        }
    }

    fun deleteContact(id: Long) {
        viewModelScope.launch {
            settingsDao.deleteContact(id)
            refreshSettings()
        }
    }

    fun syncContacts() {
        viewModelScope.launch {
            val contacts = settingsDao.contacts()
            client.queryContactConfig()
            kotlinx.coroutines.delay(500)
            for (i in 0 until 8) {
                client.deleteContact(i)
                kotlinx.coroutines.delay(150)
            }
            contacts.forEachIndexed { index, contact ->
                client.sendContact(index, contact.name, contact.number)
                kotlinx.coroutines.delay(250)
            }
            _settings.update { it.copy(message = "INVIATI ${contacts.size} CONTATTI") }
        }
    }

    fun setForwardNotifications(enabled: Boolean) {
        prefs.edit().putBoolean("forward_notifications", enabled).apply()
        net.enne2.dafig.notify.NotificationForwarder.enabled = enabled
        _settings.update { it.copy(forwardNotifications = enabled) }
    }

    fun readContacts() {
        viewModelScope.launch {
            client.queryContactConfig()
            kotlinx.coroutines.delay(500)
            client.queryContactCount()
        }
    }

    fun stopFindPhone() {
        stopPhoneRingLocal()
        client.sendFindPhoneStop()
    }

    fun queryScreenSettings() = client.queryScreenSettings()

    private fun showSettingsMessage(text: String) {
        _settings.update { it.copy(message = text) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(2500)
            if (_settings.value.message == text) {
                _settings.update { it.copy(message = null) }
            }
        }
    }

    fun setScreenTimeout(seconds: Int) {
        client.setDisplayTime(seconds)
        val label = if (seconds >= 255) "SEMPRE" else "${seconds}S"
        showSettingsMessage("TIMEOUT $label INVIATO")
    }

    fun setQuickViewRange(startMinute: Int, endMinute: Int) {
        if (startMinute !in 0..1439 || endMinute !in 0..1439) {
            showSettingsMessage("ORARIO NON VALIDO (HH:MM)")
            return
        }
        client.setQuickViewRange(startMinute, endMinute)
        val range = String.format(
            java.util.Locale.ITALIAN,
            "%02d:%02d-%02d:%02d",
            startMinute / 60, startMinute % 60, endMinute / 60, endMinute % 60
        )
        showSettingsMessage("FASCIA $range INVIATA")
    }

    fun setQuickView(enabled: Boolean) {
        client.setQuickView(enabled)
        showSettingsMessage(if (enabled) "SVEGLIA AL POLSO ATTIVATA" else "SVEGLIA AL POLSO DISATTIVATA")
    }

    fun findWatch() {
        if (state.value.status != "PRONTO" || state.value.selected == null) {
            _settings.update { it.copy(message = "WATCH NON CONNESSO") }
            return
        }
        client.findDevice()
        showSettingsMessage("RICERCA OROLOGIO INVIATA")
    }

    /**
     * Sends one test frame for each protocol type used by the main apps (WhatsApp, Gmail,
     * Outlook, Teams, other) so the watch display can be checked visually.
     */
    fun sendTestNotifications() {
        if (state.value.status != "PRONTO" || state.value.selected == null) {
            _settings.update { it.copy(message = "WATCH NON CONNESSO") }
            return
        }
        val tests = listOf(
            8 to "WhatsApp: test Da Fig",
            17 to "Gmail: test Da Fig",
            20 to "Outlook: test Da Fig",
            53 to "Teams: test Da Fig",
            11 to "Altre app: test Da Fig"
        )
        tests.forEach { (type, text) -> client.sendNotification(type, text) }
        _settings.update { it.copy(message = "TEST NOTIFICHE INVIATO (5 TIPI)") }
    }

    // -------------------------------------------------------- watchface

    fun refreshWatchfaceInfo() = client.queryWatchfaceCapabilities()

    fun resetWatchface() = client.resetWatchface()

    fun uploadWatchface(bitmap: Bitmap) {
        if (state.value.status != "PRONTO" || state.value.selected == null) {
            client.setWatchfaceMessage("WATCH NON CONNESSO")
            return
        }
        viewModelScope.launch {
            try {
                val layout = state.value.watchfaceLayout ?: MoyoungWatchface.Layout()
                val w = layout.width.takeIf { it > 0 } ?: 240
                val h = layout.height.takeIf { it > 0 } ?: 240
                val tw = layout.thumbWidth.takeIf { it > 0 } ?: 140
                val th = layout.thumbHeight.takeIf { it > 0 } ?: 140
                val result = withContext(Dispatchers.Default) {
                    // Da Fit: circle mask on the main 240x240 image, plain resize for the thumbnail.
                    val photo = MoyoungWatchface.prepareBitmap(bitmap, w, h, minOf(w, h) / 2)
                    val thumb = MoyoungWatchface.prepareBitmap(bitmap, tw, th, 0)
                    try {
                        val data = MoyoungWatchface.buildBackgroundData(photo, thumb)
                        val md5 = MoyoungWatchface.md5OfPng(photo)
                        data to md5
                    } finally {
                        photo.recycle()
                        thumb.recycle()
                    }
                }
                client.uploadWatchface(result.first, result.second)
            } catch (t: Throwable) {
                client.setWatchfaceMessage("ERRORE QUADRANTE: ${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    private fun startPhoneRing() {
        if (ringtone?.isPlaying == true) return
        val app = getApplication<Application>()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        runCatching {
            ringtone = RingtoneManager.getRingtone(app, uri).also { it.play() }
        }
        vibrate(app)
        client.sendFindPhoneActive()
        _settings.update { it.copy(message = "TELEFONO SQUILLA: STOP PER FERMARE") }
    }

    private fun stopPhoneRingLocal() {
        runCatching { ringtone?.stop() }
        ringtone = null
        _settings.update { it.copy(message = "TROVA TELEFONO FERMO") }
    }

    private fun vibrate(app: Application) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (app.getSystemService(Application.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Application.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(200, 500, 200), 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(200, 500, 200), 0)
            }
        }
    }

    // -------------------------------------------------------------- style

    fun refreshStyle() {
        val app = getApplication<Application>()
        val choice = prefs.getString("style_choice", "follow") ?: "follow"
        viewModelScope.launch {
            val launcher = withContext(Dispatchers.IO) { styleClient.query() }
            val darkSystem = (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val resolved = StyleCatalog.resolve(choice, launcher, darkSystem)
            android.util.Log.d(
                "DaFigStyle",
                "choice=$choice launcher=${launcher?.theme}/${launcher?.label} effective=${resolved.label} source=${resolved.source} bg=${StyleCatalog.hex(resolved.palette.background)}"
            )
            _style.update {
                it.copy(choice = choice, effective = resolved, launcherTheme = launcher)
            }
        }
    }

    fun selectFollowLauncher() {
        prefs.edit().putString("style_choice", "follow").apply()
        _style.update { it.copy(message = null) }
        refreshStyle()
    }

    fun selectPresetStyle(id: String) {
        prefs.edit().putString("style_choice", "preset:$id").apply()
        _style.update { it.copy(message = null) }
        refreshStyle()
    }

    fun applyCustomStyle(bg: String, ink: String, accent: String, dim: String) {
        val encoded = StyleCatalog.encodeCustom(bg, ink, accent, dim)
        if (encoded == null) {
            _style.update { it.copy(message = "COLORE NON VALIDO: USA #RRGGBB") }
            return
        }
        prefs.edit().putString("style_choice", encoded).apply()
        _style.update { it.copy(message = null) }
        refreshStyle()
    }

    fun clearMessage() {
        _heart.update { it.copy(message = null) }
    }

    fun startScan() = client.startScan()

    fun stopScan() = client.stopScan()

    fun connect(address: String) {
        val name = state.value.found.firstOrNull { it.address == address }?.name ?: savedName ?: "D2"
        prefs.edit().putString("address", address).putString("name", name).apply()
        savedAddress = address
        savedName = name
        client.connect(address)
    }

    fun connectSaved() {
        savedAddress?.let { client.connect(it) }
    }

    fun disconnect() = client.disconnect()

    override fun onCleared() {
        styleClient.unregisterObserver(styleObserver)
        stopPhoneRingLocal()
        // The BLE connection is owned by WatchService and stays alive in the background.
        super.onCleared()
    }
}
