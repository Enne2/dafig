package net.enne2.dafig.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import net.enne2.dafig.data.DaFigDatabase
import net.enne2.dafig.data.HeartRepository
import net.enne2.dafig.data.SleepRepository
import java.util.UUID
import java.util.concurrent.Executors

data class DiscoveredWatch(
    val name: String,
    val address: String,
    val rssi: Int,
    val firmwareType: String? = null,
    val platform: String? = null,
    val chipId: Int? = null,
    val function: Int? = null
)

data class WatchState(
    val status: String = "PRONTO",
    val scanning: Boolean = false,
    val found: List<DiscoveredWatch> = emptyList(),
    val selected: DiscoveredWatch? = null,
    val manufacturer: String? = null,
    val softwareRevision: String? = null,
    val model: String? = null,
    val hardwareRevision: String? = null,
    val serial: String? = null,
    val protocolName: String? = null,
    val watchFirmware: String? = null,
    val watchAppVersion: String? = null,
    val battery: Int? = null,
    val mtu: Int? = null,
    val bonded: Boolean? = null,
    val measuring: Boolean = false,
    val liveHeartRate: Int? = null,
    val hrAutoInterval: Int? = null,
    val hrBusy: String? = null,
    val sleepBusy: String? = null,
    val settingsBusy: String? = null,
    val contactCount: Int? = null,
    val contactConfig: String? = null,
    val contactResult: String? = null,
    val watchAlarms: Int? = null,
    val findPhoneRinging: Boolean = false,
    val displayTimeSeconds: Int? = null,
    val alwaysOnSupported: Boolean = false,
    val quickViewEnabled: Boolean? = null,
    val quickViewRangeText: String? = null,
    val quickViewStartMinutes: Int? = null,
    val quickViewEndMinutes: Int? = null,
    val lastNotification: String? = null,
    val watchfaceInfo: String? = null,
    val watchfaceSupport: String? = null,
    val watchfaceMaxSize: Int? = null,
    val watchfaceLayout: MoyoungWatchface.Layout? = null,
    val watchfaceBusy: Boolean = false,
    val watchfaceProgress: Int = 0,
    val watchfaceMessage: String? = null,
    val feeaChars: String? = null,
    val logs: List<String> = emptyList()
)

/**
 * Moyoung V2 BLE client for the D2 watch.
 * Slice 1: scan, connect, MTU, subscribe FEE3/FEE1/HR, read standard device info and battery,
 * send the three device query commands (5A 00 / 5A 01 / 5A 08).
 */
@SuppressLint("MissingPermission")
class WatchBleClient private constructor(private val context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("dafig", Context.MODE_PRIVATE)
    private var lastConnectAttempt = 0L
    private var lastScanAttempt = 0L
    private var connectFailures = 0

    /** Exponential backoff for background reconnect attempts (7s → 60s cap). */
    private fun reconnectBackoffMs(): Long =
        (7_000L * (1L shl connectFailures.coerceAtMost(3))).coerceAtMost(60_000L)


    init {
        debugInstance = this
    }

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = _state

    private val mainHandler = Handler(Looper.getMainLooper())
    private val gattExecutor = Executors.newSingleThreadExecutor()
    private var gatt: BluetoothGatt? = null
    private var scanning = false
    private val found = LinkedHashMap<String, DiscoveredWatch>()
    private val parser = MoyoungProtocol.FrameParser()
    private val logLines = ArrayDeque<String>()

    private sealed interface Op {
        data class EnableNotify(val uuid: UUID) : Op
        data class Read(val uuid: UUID) : Op
        data class Write(
            val uuid: UUID,
            val value: ByteArray,
            val writeType: Int = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        ) : Op
    }

    private val queue = ArrayDeque<Op>()
    private var pendingUuid: UUID? = null
    private var pendingToken: Int = 0
    private var activeWriteOp: Op.Write? = null
    private var activeWriteOffset = 0
    private var activeWriteSlice = 0
    private var activeWriteToken = 0
    private var activeWriteTimeout: Runnable? = null

    // Watchface upload state (protocol: see MoyoungWatchface / docs/PROTOCOL.md).
    private var wfBytes: ByteArray? = null
    private var wfPacketLen = 10240
    private var wfStoreFid = 0
    private var wfCommitId: Int? = null
    private var wfSlot = 13

    // Heart-rate callbacks, wired by the ViewModel to the local repository.
    var onSeries: ((List<Int>) -> Unit)? = null
    var onHistory: ((List<Pair<Long, Int>>) -> Unit)? = null
    var onOnce: ((Int) -> Unit)? = null
    var onLive: ((Int) -> Unit)? = null
    var onSleepDay: ((Int, List<net.enne2.dafig.data.SleepSegment>) -> Unit)? = null
    var onWatchAlarms: ((List<MoyoungSettings.Alarm>) -> Unit)? = null
    var onContactResult: ((Int, Boolean) -> Unit)? = null
    var onFindPhone: ((Boolean) -> Unit)? = null

    private val todayChunks = arrayOfNulls<ByteArray>(4)

    // Persistence and auto-sync live in the client (not in the ViewModel), so they also work
    // with the app UI closed while WatchService keeps the BLE link.
    private val database = DaFigDatabase.get(context)
    private val heartRepository = HeartRepository(database.heartRateDao())
    private val sleepRepository = SleepRepository(database.sleepDao())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var seriesRetries = 0
    private var seriesTimeout: Runnable? = null
    private var lastAutoSyncMs = 0L
    private var autoSyncPending = false
    private var autoSyncTimeout: Runnable? = null
    private var measureStopTask: Runnable? = null
    private var measureLastBpm: Int? = null
    private var findPulseTask: Runnable? = null

    private fun update(transform: (WatchState) -> WatchState) {
        _state.value = transform(_state.value)
    }

    private fun log(message: String) {
        android.util.Log.d("DaFig", message)
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        synchronized(logLines) {
            logLines.add("$stamp $message")
            while (logLines.size > 60) logLines.removeFirst()
            val snapshot = logLines.toList()
            update { it.copy(logs = snapshot) }
        }
    }

    private fun hasScanPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S

    private fun hasConnectPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S

    // ---------------------------------------------------------------- scan

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handleResult(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::handleResult)
        override fun onScanFailed(errorCode: Int) {
            log("SCAN FALLITO codice=$errorCode")
            scanning = false
            update { it.copy(scanning = false, status = "SCAN FALLITO $errorCode") }
        }
    }

    private fun handleResult(result: ScanResult) {
        val address = result.device.address
        val record = result.scanRecord
        val adv = MoyoungProtocol.parseAdvInfo(record?.bytes)
        val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
        // Dedicated watch app: only Moyoung advertisements or a device actually named D2.
        if (adv == null && !name.equals("D2", ignoreCase = true)) return
        val watch = DiscoveredWatch(
            name = name ?: "?",
            address = address,
            rssi = result.rssi,
            firmwareType = adv?.firmwareType,
            platform = adv?.platformLabel,
            chipId = adv?.chipId,
            function = adv?.function
        )
        var autoConnect: DiscoveredWatch? = null
        synchronized(found) {
            if (!found.containsKey(address)) {
                log("Trovato ${watch.name} ${watch.address} rssi=${watch.rssi} fw=${watch.firmwareType ?: "-"}")
            }
            found[address] = watch
            val list = found.values.sortedByDescending { it.rssi }
            update { it.copy(found = list) }
            val saved = prefs.getString("address", null)
            val isTarget = watch.name.equals("D2", ignoreCase = true) ||
                (saved != null && watch.address == saved) || watch.firmwareType == "B4E"
            if (isTarget && gatt == null && !_state.value.status.startsWith("CONNESSIONE")) {
                autoConnect = watch
            }
        }
        if (autoConnect != null) {
            stopScan()
            connect(autoConnect!!.address)
        }
    }

    fun startScan() {
        val a = adapter
        if (a == null || !a.isEnabled) {
            update { it.copy(status = "BLUETOOTH SPENTO") }
            log("Bluetooth spento o assente")
            return
        }
        if (!hasScanPermission()) {
            update { it.copy(status = "SERVE PERMESSO SCAN") }
            log("Permesso BLUETOOTH_SCAN mancante")
            return
        }
        if (scanning) return
        synchronized(found) { found.clear() }
        update { it.copy(scanning = true, status = "SCANSIONE…", found = emptyList()) }
        log("Avvio scansione BLE")
        scanning = true
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            a.bluetoothLeScanner?.startScan(null, settings, scanCallback)
        } catch (e: SecurityException) {
            scanning = false
            update { it.copy(scanning = false, status = "PERMESSO NEGATO") }
            log("SecurityException: ${e.message}")
            return
        }
        mainHandler.postDelayed({
            if (scanning) {
                stopScan()
                if (_state.value.found.isEmpty()) {
                    update { it.copy(status = "NESSUN DISPOSITIVO") }
                    log("Scansione terminata: nessun dispositivo")
                } else {
                    update { it.copy(status = "TROVATI ${_state.value.found.size}") }
                    log("Scansione terminata: ${_state.value.found.size} dispositivi")
                }
            }
        }, 12_000)
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        update { it.copy(scanning = false) }
        log("Scansione fermata")
    }

    // ------------------------------------------------------------- connect

    fun connect(address: String, autoConnect: Boolean = false) {
        val a = adapter ?: return
        if (!a.isEnabled) {
            update { it.copy(status = "BLUETOOTH SPENTO") }
            return
        }
        if (!hasConnectPermission()) {
            update { it.copy(status = "SERVE PERMESSO CONNECT") }
            log("Permesso BLUETOOTH_CONNECT mancante")
            return
        }
        if (gatt != null || _state.value.status.startsWith("CONNESSIONE") ||
            _state.value.status.startsWith("SCOPERTA") || _state.value.status.startsWith("MTU") ||
            _state.value.status.startsWith("INIZIALIZZAZIONE")
        ) return
        stopScan()
        closeGatt()
        val device = a.getRemoteDevice(address)
        val known = _state.value.found.firstOrNull { it.address == address }
            ?: DiscoveredWatch(
                name = runCatching { device.name }.getOrNull() ?: "D2",
                address = address,
                rssi = 0,
                firmwareType = _state.value.selected?.firmwareType,
                platform = _state.value.selected?.platform,
                chipId = _state.value.selected?.chipId,
                function = _state.value.selected?.function
            )
        update {
            it.copy(
                status = "CONNESSIONE…",
                selected = known,
                bonded = device.bondState == BluetoothDevice.BOND_BONDED
            )
        }
        log("Connessione a ${known.name} (${known.address})")
        gatt = device.connectGatt(context, autoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
        mainHandler.postDelayed({
            if (_state.value.selected != null && _state.value.status == "CONNESSIONE…") {
                log("Timeout connessione")
                connectFailures++
                closeGatt()
                update { it.copy(status = "TIMEOUT CONNESSIONE") }
            }
        }, 10_000)
    }

    private fun closeGatt() {
        pendingUuid = null
        pendingToken++
        activeWriteOp = null
        activeWriteOffset = 0
        activeWriteTimeout?.let { mainHandler.removeCallbacks(it) }
        activeWriteTimeout = null
        wfBytes = null
        cancelSeriesTimeout()
        cancelAutoSync()
        queue.clear()
        parser.reset()
        val g = gatt
        gatt = null
        if (g != null) {
            gattExecutor.execute {
                runCatching { g.disconnect() }
                runCatching { g.close() }
            }
        }
    }

    private fun cancelFindPulses() {
        findPulseTask?.let { mainHandler.removeCallbacks(it) }
        findPulseTask = null
    }

    fun disconnect() {
        cancelFindPulses()
        cancelMeasureTimeout()
        closeGatt()
        update { it.copy(status = "DISCONNESSO", measuring = false) }
        log("Disconnesso")
    }

    // ------------------------------------------------------------ commands

    /** Enqueues a Moyoung command on FEE2 (write without response). */
    fun sendCommand(cmd: Int, payload: ByteArray = ByteArray(0)) {
        if (gatt == null) {
            log("Comando %02X ignorato: non connesso".format(cmd))
            return
        }
        enqueueWrite(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(cmd, payload), BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
    }

    private fun enqueueWrite(uuid: UUID, value: ByteArray, writeType: Int) {
        gattExecutor.execute {
            queue.add(Op.Write(uuid, value, writeType))
            if (pendingUuid == null) nextOp()
        }
    }

    /** Queries the watchface layout (cmd 0x39) and optional JieLi capability info. */
    fun queryWatchfaceCapabilities() {
        log("Query quadrante (39, BA 02, B4 10)")
        sendCommand(MoyoungWatchface.CMD_LAYOUT_QUERY, MoyoungWatchface.layoutQueryPayload())
        sendCommand(MoyoungWatchface.CMD_INFO, byteArrayOf(0x02))
        sendCommand(0xB4, byteArrayOf(0x10))
    }

    /** Restores the stock watchface background (md5 zeros), as Da Fit's sendDefaultWatchFace does. */
    fun resetWatchface() {
        if (gatt == null) {
            update { it.copy(watchfaceMessage = "WATCH NON CONNESSO") }
            return
        }
        val base = _state.value.watchfaceLayout ?: MoyoungWatchface.Layout()
        val zeros = "0".repeat(32)
        log("Ripristino quadrante predefinito (md5 0)")
        sendCommand(MoyoungWatchface.CMD_LAYOUT_SET, MoyoungWatchface.layoutSetPayload(base, zeros))
        update { it.copy(watchfaceMessage = "QUADRANTE PREDEFINITO") }
    }

    fun setWatchfaceMessage(message: String) {
        update { it.copy(watchfaceMessage = message, watchfaceBusy = false) }
    }

    /** Starts a watchface background upload. pkg must come from MoyoungWatchface.buildBackgroundData. */
    /** Store-format face upload (dawfu/wrist-canvas protocol): fid command, watch pulls chunks, CRC, then commit or slot select. */
    fun uploadStoreFace(pkg: ByteArray, fid: Int = 0x74, commitId: Int? = null, slot: Int = 13) {
        wfBytes = pkg
        wfPacketLen = 10240
        wfStoreFid = fid
        wfCommitId = commitId
        wfSlot = slot
        log("Store upload $fid: ${pkg.size} byte")
        sendCommand(fid, MoyoungWatchface.transferSizePayload(pkg.size))
    }

    fun uploadWatchface(pkg: ByteArray, md5: String) {
        if (gatt == null) {
            update { it.copy(watchfaceMessage = "WATCH NON CONNESSO") }
            log("Invio quadrante ignorato: non connesso")
            return
        }
        val max = _state.value.watchfaceMaxSize ?: 1310720
        if (pkg.size > max) {
            update { it.copy(watchfaceMessage = "TROPPO GRANDE: ${pkg.size} > $max") }
            log("Quadrante troppo grande: ${pkg.size} > $max")
            return
        }
        wfBytes = pkg
        wfPacketLen = 10240
        update {
            it.copy(
                watchfaceBusy = true,
                watchfaceProgress = 0,
                watchfaceMessage = "INVIO QUADRANTE…"
            )
        }
        val base = _state.value.watchfaceLayout ?: MoyoungWatchface.Layout()
        log("Invio layout quadrante (md5=$md5)")
        sendCommand(MoyoungWatchface.CMD_LAYOUT_SET, MoyoungWatchface.layoutSetPayload(base, md5))
        log("Invio quadrante: ${pkg.size} byte")
        sendCommand(MoyoungWatchface.CMD_TRANSFER_SIZE, MoyoungWatchface.transferSizePayload(pkg.size))
        // The watch answers with cmd 0xBA [01, lenLo, lenHi] (packet length) by itself.
    }

    /** Today's 5-minute heart-rate series: 0x35 with chunk index 0..3 (72 samples each). */
    fun queryTodayHeartRate() {
        synchronized(todayChunks) { todayChunks.fill(null) }
        seriesRetries = 0
        update { it.copy(hrBusy = "SERIE OGGI…") }
        log("Richiesta serie HR di oggi (35 00)")
        sendCommand(0x35, byteArrayOf(0x00))
        scheduleSeriesTimeout()
    }

    /** Automatic HR measurement interval (Da Fit timing heart rate): cmd 0x1F [0/1/2/4/6]. */
    fun setHrAutoInterval(value: Int) {
        val raw = if (value in MoyoungSettings.HR_INTERVAL_VALUES) value else 0
        update { it.copy(hrAutoInterval = raw) }
        log("Intervallo HR automatico: ${MoyoungSettings.hrIntervalLabel(raw)} (1F %02X)".format(raw))
        sendCommand(0x1F, MoyoungSettings.hrIntervalPayload(raw))
    }

    /** Timestamped single heart-rate measurements: 0xAB sub 0. */
    fun queryHistoryHeartRate() {
        update { it.copy(hrBusy = "STORICO HR…") }
        log("Richiesta storico HR (AB 00)")
        sendCommand(0xAB, byteArrayOf(0x00))
    }

    /** Sleep record for a day: command 0x33, payload day+2 (3 = yesterday, 4 = day before). */
    fun querySleep(dayIndex: Int) {
        if (dayIndex !in 1..2) return
        update { it.copy(sleepBusy = "SONNO…") }
        val type = dayIndex + 2
        log("Richiesta sonno giorno -$dayIndex (33 0$type)")
        sendCommand(0x33, byteArrayOf(type.toByte()))
    }

    fun querySleepHistory() {
        querySleep(1)
        mainHandler.postDelayed({ if (gatt != null) querySleep(2) }, 1000)
    }

    // -------------------------------------------------- alarms / settings

    fun queryAlarms() {
        update { it.copy(settingsBusy = "SVEGLIE…") }
        log("Lettura sveglie (B9 15 04)")
        sendCommand(0xB9, MoyoungSettings.queryAlarmsPayload())
    }

    fun addAlarm(id: Int, hour: Int, minute: Int, repeatMask: Int, enabled: Boolean) {
        log("Invio sveglia #$id %02d:%02d mask=%d".format(hour, minute, repeatMask))
        sendCommand(0xB9, MoyoungSettings.addAlarmPayload(id, hour, minute, repeatMask, enabled))
    }

    fun deleteAlarm(id: Int) {
        log("Cancello sveglia #$id")
        sendCommand(0xB9, MoyoungSettings.deleteAlarmPayload(id))
    }

    fun deleteAllAlarms() {
        log("Cancello tutte le sveglie")
        sendCommand(0xB9, MoyoungSettings.deleteAllAlarmsPayload())
    }

    fun queryContactConfig() {
        update { it.copy(settingsBusy = "CONTATTI…") }
        log("Lettura config contatti (F2 00)")
        sendCommand(0xF2, MoyoungSettings.queryContactConfigPayload())
    }

    fun queryContactCount() {
        log("Lettura numero contatti (F2 EE)")
        sendCommand(0xF2, MoyoungSettings.queryContactCountPayload())
    }

    fun sendContact(id: Int, name: String, number: String) {
        log("Invio contatto #$id '$name'")
        sendCommand(0xF2, MoyoungSettings.saveContactPayload(id, name, number))
    }

    fun deleteContact(id: Int) {
        log("Cancello contatto #$id")
        sendCommand(0xF2, MoyoungSettings.deleteContactPayload(id))
    }

    /** Phone -> watch: cmd 0x61 no payload, makes the watch vibrate/ring (Da Fit findBand). */
    fun findDevice() {
        if (gatt == null) {
            log("Trova orologio ignorato: non connesso")
            return
        }
        log("Trova orologio (61 + vibrazione 53 0C)")
        sendCommand(0x61, MoyoungSettings.findDevicePayload())
        findPulseTask?.let { mainHandler.removeCallbacks(it) }
        var remaining = 8
        val task = object : Runnable {
            override fun run() {
                if (gatt == null) {
                    findPulseTask = null
                    return
                }
                sendCommand(0x53, MoyoungSettings.boundVibrationPayload())
                remaining -= 1
                if (remaining > 0) mainHandler.postDelayed(this, 500) else findPulseTask = null
            }
        }
        findPulseTask = task
        mainHandler.postDelayed(task, 300)
    }

    fun sendFindPhoneActive() {
        log("Telefono squilla: notifico il watch (62 01)")
        sendCommand(0x62, byteArrayOf(0x01))
    }

    fun sendFindPhoneStop() {
        log("Trova telefono stop (62 FF)")
        sendCommand(0x62, byteArrayOf(0xFF.toByte()))
    }

    // ------------------------------------------------------------ display / quick view

    fun queryScreenSettings() {
        log("Lettura impostazioni schermo (8D / 28 / 82)")
        sendCommand(0x8D)
        sendCommand(0x28)
        sendCommand(0x82)
    }

    fun setDisplayTime(seconds: Int) {
        val value = if (seconds >= 255) 255 else seconds.coerceIn(5, 30)
        prefs.edit().putInt("screen_timeout", value).apply()
        log("Timeout schermo: ${if (value >= 255) "sempre" else "${value}s"} (7D)")
        sendCommand(0x7D, MoyoungSettings.displayTimePayload(value))
        update { it.copy(displayTimeSeconds = value) }
    }

    fun setQuickView(enabled: Boolean) {
        prefs.edit().putBoolean("quick_view", enabled).apply()
        log("Sveglia al polso: ${if (enabled) "ON" else "OFF"} (18)")
        sendCommand(0x18, MoyoungSettings.quickViewPayload(enabled))
        if (enabled) {
            val start = prefs.getInt("quick_view_start", 0).coerceIn(0, 1439)
            val end = prefs.getInt("quick_view_end", 1439).coerceIn(0, 1439)
            sendQuickViewRange(start, end)
        }
        update { it.copy(quickViewEnabled = enabled) }
    }

    fun setQuickViewRange(startMinutes: Int, endMinutes: Int) {
        val start = startMinutes.coerceIn(0, 1439)
        val end = endMinutes.coerceIn(0, 1439)
        prefs.edit().putInt("quick_view_start", start).putInt("quick_view_end", end).apply()
        sendQuickViewRange(start, end)
        update {
            it.copy(
                quickViewRangeText = "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60),
                quickViewStartMinutes = start,
                quickViewEndMinutes = end
            )
        }
    }

    private fun sendQuickViewRange(start: Int, end: Int) {
        val range = "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)
        log("Fascia sveglia al polso $range (72)")
        sendCommand(0x72, MoyoungSettings.quickViewRangePayload(start / 60, start % 60, end / 60, end % 60))
    }

    /**
     * Sends a notification: cmd 0x41, payload = [type, UTF-8 text].
     * Text is trimmed to 230 bytes (Da Fit default for full screens) with an ellipsis.
     */
    fun sendNotification(type: Int, text: String): Boolean {
        if (gatt == null) {
            log("Notifica ignorata: non connesso")
            return false
        }
        val truncated = truncateUtf8(truncateTitle(text, 64), 230)
        val body = truncated.toByteArray(Charsets.UTF_8)
        val payload = ByteArray(body.size + 1)
        payload[0] = (type and 0xFF).toByte()
        System.arraycopy(body, 0, payload, 1, body.size)
        log("Invio notifica tipo=$type: ${truncated.take(60)}")
        sendCommand(0x41, payload)
        update { it.copy(lastNotification = truncated.take(60)) }
        return true
    }

    private fun truncateTitle(text: String, maxBytes: Int): String {
        val idx = text.indexOf(':')
        if (idx <= 0) return text
        var head = text.substring(0, idx)
        while (head.toByteArray(Charsets.UTF_8).size > maxBytes && head.isNotEmpty()) {
            head = head.dropLast(1)
        }
        return head + text.substring(idx)
    }

    private fun truncateUtf8(text: String, maxBytes: Int): String {
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
        var s = text
        while (s.toByteArray(Charsets.UTF_8).size > maxBytes - 3 && s.isNotEmpty()) {
            s = s.dropLast(1)
        }
        return s + "…"
    }

    /** Starts a one-shot measurement: 0x6D 0x00; stops with 0x6D 0xFF. */
    fun startMeasureOnce() {
        measureLastBpm = null
        update { it.copy(measuring = true, liveHeartRate = null) }
        log("Avvio misura HR (6D 00)")
        sendCommand(0x6D, byteArrayOf(0x00))
        cancelMeasureTimeout()
        val task = Runnable {
            if (_state.value.measuring) {
                log("Timeout misura HR")
                stopMeasureOnce()
            }
        }
        measureStopTask = task
        mainHandler.postDelayed(task, 30_000)
    }

    fun stopMeasureOnce() {
        cancelMeasureTimeout()
        val last = measureLastBpm
        val wasMeasuring = _state.value.measuring
        log("Stop misura HR (6D FF)")
        update { it.copy(measuring = false) }
        sendCommand(0x6D, byteArrayOf(0xFF.toByte()))
        if (wasMeasuring && last != null) {
            log("Misura completata: $last bpm")
            onOnce?.invoke(last)
        }
        measureLastBpm = null
    }

    private fun cancelMeasureTimeout() {
        measureStopTask?.let { mainHandler.removeCallbacks(it) }
        measureStopTask = null
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Errore connessione status=$status")
                connectFailures++
                closeGatt()
                update { it.copy(status = "ERRORE $status") }
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("GATT connesso")
                connectFailures = 0
                update { it.copy(status = "SCOPERTA SERVIZI…") }
                gattExecutor.execute { g.discoverServices() }
            } else {
                log("GATT disconnesso")
                closeGatt()
                update { it.copy(status = "DISCONNESSO") }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Scoperta servizi fallita status=$status")
                update { it.copy(status = "SERVIZI FALLITI $status") }
                return
            }
            val hasFeea = g.services?.any { it.uuid == MoyoungProtocol.SERVICE_DATA } == true
            val feea = g.getService(MoyoungProtocol.SERVICE_DATA)
            val chars = feea?.characteristics?.joinToString(" ") { short(it.uuid) } ?: "-"
            log("Servizi scoperti (${g.services?.size ?: 0}), FEEA=${if (hasFeea) "sì" else "no"} chars=$chars")
            update { it.copy(status = "MTU…", feeaChars = chars) }
            gattExecutor.execute {
                val requested = g.requestMtu(512)
                if (!requested) enqueueStartupOps()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU=$mtu status=$status")
            update { it.copy(mtu = mtu, status = "INIZIALIZZAZIONE…") }
            enqueueStartupOps()
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            val uuid = descriptor.characteristic?.uuid
            log("Descriptor ${short(uuid)} status=$status")
            completeOp(uuid)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            val uuid = characteristic.uuid
            val op = activeWriteOp
            if (op != null && op.uuid == uuid) {
                gattExecutor.execute {
                    if (activeWriteOp !== op) return@execute
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        log("TX write ${short(uuid)} status=$status")
                        finishWriteOp()
                        return@execute
                    }
                    activeWriteTimeout?.let { mainHandler.removeCallbacks(it) }
                    activeWriteTimeout = null
                    activeWriteOffset += activeWriteSlice
                    if (activeWriteOffset >= op.value.size) {
                        finishWriteOp()
                    } else {
                        writeNextSlice(g, op)
                    }
                }
                return
            }
            log("TX write ${short(uuid)} status=$status")
            completeOp(uuid)
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleRead(characteristic.uuid, value, status)
        }

        @Deprecated("Used on Android < 13")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            @Suppress("DEPRECATION")
            handleRead(characteristic.uuid, characteristic.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotify(characteristic.uuid, value)
        }

        @Deprecated("Used on Android < 13")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            handleNotify(characteristic.uuid, characteristic.value ?: ByteArray(0))
        }
    }

    private fun handleRead(uuid: UUID, value: ByteArray, status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            log("RX read ${short(uuid)} status=$status")
            completeOp(uuid)
            return
        }
        when (uuid) {
            MoyoungProtocol.CHAR_MANUFACTURER -> {
                val text = String(value).trim('\u0000', ' ')
                log("2A29=$text")
                update { it.copy(manufacturer = text) }
            }
            MoyoungProtocol.CHAR_SOFTWARE_REV -> {
                val text = String(value).trim('\u0000', ' ')
                log("2A28=$text")
                update { it.copy(softwareRevision = text) }
            }
            MoyoungProtocol.CHAR_MODEL -> {
                val text = String(value).trim('\u0000', ' ')
                log("2A24=$text")
                update { it.copy(model = text) }
            }
            MoyoungProtocol.CHAR_HARDWARE_REV -> {
                val text = String(value).trim('\u0000', ' ')
                log("2A27=$text")
                update { it.copy(hardwareRevision = text) }
            }
            MoyoungProtocol.CHAR_SERIAL -> {
                val text = String(value).trim('\u0000', ' ')
                log("2A25=$text")
                update { it.copy(serial = text) }
            }
            MoyoungProtocol.CHAR_BATTERY -> {
                val level = value.firstOrNull()?.toInt()?.and(0xFF)
                log("2A19 batteria=$level")
                if (level != null) update { it.copy(battery = level) }
            }
            MoyoungProtocol.CHAR_STATUS -> {
                log("FEE1=${MoyoungProtocol.hex(value)}")
            }
            else -> log("RX read ${short(uuid)}=${MoyoungProtocol.hex(value)}")
        }
        completeOp(uuid)
    }

    private fun handleNotify(uuid: UUID, value: ByteArray) {
        when (uuid) {
            MoyoungProtocol.CHAR_NOTIFY -> {
                val frames = parser.feed(value)
                for (frame in frames) {
                    log("RX cmd=%02X len=%d".format(frame.cmd, frame.payload.size))
                    handleFrame(frame)
                }
            }
            MoyoungProtocol.CHAR_STATUS -> {
                log("FEE1 notif=${MoyoungProtocol.hex(value)}")
            }
            MoyoungProtocol.CHAR_HEART_RATE -> handleStandardHeartRate(value)
            else -> log("Notif ${short(uuid)}=${MoyoungProtocol.hex(value)}")
        }
    }

    private fun handleFrame(frame: MoyoungProtocol.Frame) {
        when (frame.cmd) {
            0x35 -> handleTodaySeriesChunk(frame.payload)
            0xAB -> handleHistoryHr(frame.payload)
            0x6D -> handleOnceHr(frame.payload)
            0x2F -> {
                val v = frame.payload.getOrNull(0)?.toInt()?.and(0xFF) ?: 0
                log("RX 2F intervallo HR automatico=$v (${MoyoungSettings.hrIntervalLabel(v)})")
                update { it.copy(hrAutoInterval = v) }
            }
            0x33 -> handleHistoryDay(frame.payload)
            0xB9 -> handleAlarmResponse(frame.payload)
            0xF2 -> handleContactResponse(frame.payload)
            0x62 -> handleFindPhoneEvent(frame.payload)
            0x41 -> log("RX 41 ${MoyoungProtocol.hex(frame.payload)}")
            0x81 -> log("RX 81 DND ${MoyoungProtocol.hex(frame.payload)}")
            0x8D -> {
                val sec = frame.payload.getOrElse(0) { 0 }.toInt() and 0xFF
                val alwaysOn = frame.payload.size > 1 && (frame.payload[1].toInt() and 0xFF) == 1
                log("RX 8D timeout=${if (sec >= 255) "sempre" else "${sec}s"} alwaysOn=$alwaysOn")
                update { it.copy(displayTimeSeconds = sec, alwaysOnSupported = alwaysOn) }
            }
            0x28 -> {
                val on = frame.payload.getOrElse(0) { 0 }.toInt() != 0
                log("RX 28 sveglia polso=$on")
                update { it.copy(quickViewEnabled = on) }
            }
            0x82 -> {
                if (frame.payload.size >= 4) {
                    val p = frame.payload
                    val start = (p[0].toInt() and 0xFF) or ((p[1].toInt() and 0xFF) shl 8)
                    val end = (p[2].toInt() and 0xFF) or ((p[3].toInt() and 0xFF) shl 8)
                    val range = "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)
                    log("RX 82 fascia sveglia polso=$range")
                    update { it.copy(quickViewRangeText = range, quickViewStartMinutes = start, quickViewEndMinutes = end) }
                }
            }
            0xB8 -> log("RX B8 vib ${MoyoungProtocol.hex(frame.payload)}")
            0xBB -> log("RX BB ${MoyoungProtocol.hex(frame.payload)}")
            0x16 -> log("RX 16 obiettivo ${MoyoungProtocol.hex(frame.payload)}")
            0x64 -> log("RX 64 ${MoyoungProtocol.hex(frame.payload)}")
            MoyoungWatchface.CMD_INFO -> handleWatchfaceInfoResponse(frame.payload)
            MoyoungWatchface.CMD_LAYOUT_QUERY -> handleWatchfaceLayoutResponse(frame.payload)
            0xB4 -> handleWatchfaceSupportResponse(frame.payload)
            MoyoungWatchface.CMD_TRANSFER -> handleWatchfaceTransfer(frame.payload)
            MoyoungWatchface.CMD_TRANSFER_SIZE -> handleWatchfaceTransfer(frame.payload)
            0x74 -> if (wfStoreFid != 0) handleWatchfaceTransfer(frame.payload)
        }
        if (frame.cmd == MoyoungProtocol.CMD_DEVICE_QUERY && frame.payload.isNotEmpty()) {
            val sub = frame.payload[0].toInt() and 0xFF
            val start = if (sub == MoyoungProtocol.SUB_APP_VERSION) 5 else 1
            val body = if (frame.payload.size > start) {
                String(frame.payload, start, frame.payload.size - start).trim('\u0000', ' ')
            } else {
                ""
            }
            when (sub) {
                MoyoungProtocol.SUB_MANUFACTURER -> {
                    log("5A00 protocollo=$body")
                    update { it.copy(protocolName = body) }
                }
                MoyoungProtocol.SUB_FIRMWARE -> {
                    log("5A01 firmware=$body")
                    update { it.copy(watchFirmware = body) }
                }
                MoyoungProtocol.SUB_APP_VERSION -> {
                    log("5A08 app=$body")
                    update { it.copy(watchAppVersion = body) }
                }
            }
        }
    }

    private fun handleTodaySeriesChunk(payload: ByteArray) {
        if (payload.isEmpty()) return
        val index = payload[0].toInt() and 0xFF
        if (index !in 0..3) {
            log("Chunk HR oggi con indice inatteso: $index")
            return
        }
        val samples = payload.copyOfRange(1, payload.size)
        synchronized(todayChunks) { todayChunks[index] = samples }
        log("RX 35 indice=$index campioni=${samples.size}")
        if (index < 3) {
            sendCommand(0x35, byteArrayOf((index + 1).toByte()))
            scheduleSeriesTimeout()
            return
        }
        val missing = synchronized(todayChunks) { (0..3).filter { todayChunks[it] == null } }
        if (missing.isEmpty()) {
            finalizeSeries()
        } else if (seriesRetries < SERIES_MAX_RETRIES) {
            seriesRetries++
            log("Serie HR: manca chunk ${missing.first()}, ritento ($seriesRetries)")
            sendCommand(0x35, byteArrayOf(missing.first().toByte()))
            scheduleSeriesTimeout()
        } else {
            finalizeSeries()
        }
    }

    private fun scheduleSeriesTimeout() {
        cancelSeriesTimeout()
        val timeout = Runnable {
            val missing = synchronized(todayChunks) { (0..3).filter { todayChunks[it] == null } }
            if (missing.isEmpty()) return@Runnable
            if (seriesRetries < SERIES_MAX_RETRIES && gatt != null) {
                seriesRetries++
                log("Timeout serie HR, richiedo chunk ${missing.first()} ($seriesRetries)")
                sendCommand(0x35, byteArrayOf(missing.first().toByte()))
                scheduleSeriesTimeout()
            } else {
                log("Serie HR incompleta (mancano ${missing.joinToString()})")
                finalizeSeries()
            }
        }
        seriesTimeout = timeout
        mainHandler.postDelayed(timeout, SERIES_TIMEOUT_MS)
    }

    private fun cancelSeriesTimeout() {
        seriesTimeout?.let { mainHandler.removeCallbacks(it) }
        seriesTimeout = null
    }

    /** Saves whatever chunks arrived (missing chunks = zeros, skipped by the repository) and notifies the UI. */
    private fun finalizeSeries() {
        cancelSeriesTimeout()
        val all = ArrayList<Int>(288)
        var received = 0
        synchronized(todayChunks) {
            for (i in 0..3) {
                val chunk = todayChunks[i]
                if (chunk == null) {
                    repeat(SERIES_CHUNK_LEN) { all.add(0) }
                } else {
                    received += chunk.size
                    for (b in chunk) all.add(b.toInt() and 0xFF)
                }
            }
        }
        while (all.size < 288) all.add(0)
        if (all.size > 288) all.subList(288, all.size).clear()
        val valid = all.count { it in 40..200 }
        log("Serie HR oggi completa: ${all.size} campioni (ricevuti $received, validi $valid)")
        update { it.copy(hrBusy = null) }
        autoSyncSucceeded()
        val snapshot = all.toList()
        ioScope.launch {
            heartRepository.saveSeries(snapshot)
            mainHandler.post { onSeries?.invoke(snapshot) }
        }
    }

    /** Auto-sync burst after the startup handshake: today series, history and sleep (throttled). */
    private fun maybeAutoSync() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (autoSyncPending || seriesTimeout != null || _state.value.hrBusy != null) return
        if (now - lastAutoSyncMs < AUTO_SYNC_MIN_INTERVAL_MS) return
        if (gatt == null) return
        autoSyncPending = true
        log("Auto-sync dati watch (35 00, AB 00, 33)")
        queryTodayHeartRate()
        mainHandler.postDelayed({ if (gatt != null) queryHistoryHeartRate() }, 2500)
        mainHandler.postDelayed({ if (gatt != null) querySleepHistory() }, 3700)
        val timeout = Runnable {
            if (autoSyncPending) {
                autoSyncPending = false
                log("Auto-sync scaduto senza serie completa")
            }
        }
        autoSyncTimeout = timeout
        mainHandler.postDelayed(timeout, AUTO_SYNC_TIMEOUT_MS)
    }

    private fun autoSyncSucceeded() {
        lastAutoSyncMs = android.os.SystemClock.elapsedRealtime()
        autoSyncPending = false
        autoSyncTimeout?.let { mainHandler.removeCallbacks(it) }
        autoSyncTimeout = null
    }

    private fun cancelAutoSync() {
        autoSyncPending = false
        autoSyncTimeout?.let { mainHandler.removeCallbacks(it) }
        autoSyncTimeout = null
    }

    private fun handleAlarmResponse(payload: ByteArray) {
        if (payload.isEmpty()) return
        val type = payload[0].toInt() and 0xFF
        when (type) {
            0x15 -> {
                val alarms = MoyoungSettings.parseAlarmList(payload)
                log("RX B9 sveglie: ${alarms.size} (${MoyoungProtocol.hex(payload)})")
                update { it.copy(settingsBusy = null, watchAlarms = alarms.size) }
                onWatchAlarms?.invoke(alarms)
            }
            else -> log("RX B9 tipo=%02X %s".format(type, MoyoungProtocol.hex(payload)))
        }
    }

    private fun handleContactResponse(payload: ByteArray) {
        if (payload.isEmpty()) return
        val type = payload[0].toInt() and 0xFF
        val config = MoyoungSettings.parseContactConfig(payload)
        val result = MoyoungSettings.parseContactResult(payload)
        when {
            config != null -> {
                log("RX F2 config: supportati=${config.supported} count=${config.count} avatar=${config.width}x${config.height} nome=${config.nameLength}")
                update {
                    it.copy(
                        settingsBusy = null,
                        contactCount = config.count,
                        contactConfig = "max ${config.count} · nome ${config.nameLength}B"
                    )
                }
            }
            type == 0xEE -> {
                val count = if (payload.size > 1) payload[1].toInt() and 0xFF else 0
                log("RX F2 contatti presenti: $count")
                update { it.copy(contactCount = count) }
            }
            result != null -> {
                val (id, ok) = result
                log("RX F2 contatto #$id ${if (ok) "OK" else "FALLITO"}")
                update { it.copy(contactResult = "CONTATTO #$id ${if (ok) "OK" else "FALLITO"}") }
                onContactResult?.invoke(id, ok)
            }
            else -> log("RX F2 tipo=%02X %s".format(type, MoyoungProtocol.hex(payload)))
        }
    }

    private fun handleFindPhoneEvent(payload: ByteArray) {
        val start = payload.isEmpty() || (payload[0].toInt() and 0xFF) == 0
        log("RX 62 trova telefono: ${if (start) "AVVIA" else "STOP"}")
        update { it.copy(findPhoneRinging = start) }
        onFindPhone?.invoke(start)
    }

    private fun handleWatchfaceInfoResponse(payload: ByteArray) {
        if (payload.isEmpty()) return
        when (payload[0].toInt() and 0xFF) {
            0x01 -> {
                if (payload.size >= 3) {
                    wfPacketLen = ((payload[2].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
                    log("Package length watchface: $wfPacketLen")
                }
            }
            0x02 -> {
                val info = MoyoungWatchface.parseInfo(payload)
                if (info != null) {
                    log("RX BA watchface api=${info.apiVersion} feature=${info.feature}")
                    update { it.copy(watchfaceInfo = "api ${info.apiVersion} · feature ${info.feature}") }
                }
            }
            else -> log("RX BA ${MoyoungProtocol.hex(payload)}")
        }
    }

    private fun handleWatchfaceLayoutResponse(payload: ByteArray) {
        val layout = MoyoungWatchface.parseLayoutResponse(payload)
        if (layout == null) {
            log("RX 39 layout non valido (${payload.size}B)")
            return
        }
        log("RX 39 layout: pos=${layout.timePosition} top=${layout.timeTopContent} bottom=${layout.timeBottomContent} colore=%04X size=${layout.width}x${layout.height} thumb=${layout.thumbWidth}x${layout.thumbHeight} comp=${layout.compression} md5=${layout.md5}".format(layout.textColor565))
        update { it.copy(watchfaceLayout = layout, watchfaceMaxSize = layout.width * layout.height * 2 + layout.thumbWidth * layout.thumbHeight * 2 + 1024) }
    }

    private fun handleWatchfaceSupportResponse(payload: ByteArray) {
        if (payload.isEmpty()) return
        val first = payload[0].toInt() and 0xFF
        if (first != 0x10) {
            log("RX B4 ${MoyoungProtocol.hex(payload)}")
            return
        }
        val body = payload.copyOfRange(1, payload.size)
        if (body.size < 9) {
            log("RX B4 10 non valido ${MoyoungProtocol.hex(payload)}")
            return
        }
        val maxSize = le32(body, 4)
        val types = (8 until body.size).map { body[it].toInt() and 0xFF }
        log("RX B4 support: max=$maxSize tipi=${types.joinToString(",")}")
        update {
            it.copy(
                watchfaceMaxSize = maxSize,
                watchfaceSupport = "max ${maxSize / 1024} KB · tipi ${types.joinToString(",")}"
            )
        }
    }

    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun handleWatchfaceTransfer(payload: ByteArray) {
        val bytes = wfBytes
        // C4.a(non-Sifli): 2-byte big-endian chunk index; 4 bytes starting FF FF => complete + BE CRC.
        val isComplete = payload.size >= 2 && (payload[0].toInt() and 0xFF) == 0xFF && (payload[1].toInt() and 0xFF) == 0xFF
        if (isComplete) {
            if (bytes == null) {
                log("RX transfer CRC senza upload attivo")
                return
            }
            val computed = MoyoungWatchface.crc16Value(bytes)
            val expected = if (payload.size >= 4) {
                ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
            } else 0
            val ok = expected == computed
            log("CRC watchface: atteso=$expected calcolato=$computed ok=$ok")
            sendCommand(MoyoungWatchface.CMD_TRANSFER_SIZE, MoyoungWatchface.transferCheckPayload(ok))
            if (ok) {
                if (wfStoreFid != 0) {
                    // Store format: commit (DA Fit) or select slot (wrist-canvas default 13).
                    val fid = wfStoreFid; wfStoreFid = 0
                    val commit = wfCommitId; wfCommitId = null
                    if (commit != null) {
                        sendCommand(0xB4, byteArrayOf(0x11, ((commit ushr 8) and 0xFF).toByte(), (commit and 0xFF).toByte(), 0, 0, 1))
                    } else {
                        sendCommand(0x19, byteArrayOf(wfSlot.toByte()))
                    }
                } else {
                    // Customize slot 0: cmd 0x19 [1] switches to the custom face — verified live 30/12/2026.
                    sendCommand(0x19, byteArrayOf(1))
                }
                update {
                    it.copy(
                        watchfaceBusy = false,
                        watchfaceProgress = 100,
                        watchfaceMessage = "QUADRANTE INVIATO"
                    )
                }
            } else {
                update {
                    it.copy(
                        watchfaceBusy = false,
                        watchfaceMessage = "ERRORE CRC QUADRANTE"
                    )
                }
            }
            wfBytes = null
            return
        }
        if (bytes == null) {
            log("RX transfer richiesta ma nessun upload attivo (${MoyoungProtocol.hex(payload)})")
            return
        }
        val idx = if (payload.size >= 2) {
            ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        } else 0
        val start = idx * wfPacketLen
        if (start < 0 || start >= bytes.size) {
            log("RX transfer chunk $idx fuori range (len=${bytes.size})")
            return
        }
        val end = minOf(bytes.size, start + wfPacketLen)
        val chunk = bytes.copyOfRange(start, end)
        log("Chunk watchface #$idx: ${chunk.size} byte ($start..$end)")
        update { it.copy(watchfaceProgress = ((end.toLong() * 100) / bytes.size).toInt()) }
        enqueueWrite(
            MoyoungProtocol.CHAR_WRITE_CHUNK,
            chunk,
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        )
    }

    private fun handleHistoryDay(payload: ByteArray) {
        if (payload.isEmpty()) return
        val type = payload[0].toInt() and 0xFF
        if (type <= 2) {
            // Steps history (1/2), not used by Da Fig.
            log("RX 33 steps tipo=$type")
            return
        }
        val dayIndex = type - 2
        val data = payload.copyOfRange(1, payload.size)
        val segments = net.enne2.dafig.data.SleepRepository.parseRecords(data)
        log("RX 33 sonno giorno -$dayIndex: ${segments.size} segmenti, ${segments.sumOf { it.durationMin }} min")
        update { it.copy(sleepBusy = null) }
        ioScope.launch {
            val date = SleepRepository.sleepDateForDayIndex(dayIndex)
            sleepRepository.saveDay(date, segments)
            mainHandler.post { onSleepDay?.invoke(dayIndex, segments) }
        }
    }

    private fun handleHistoryHr(payload: ByteArray) {
        if (payload.isEmpty()) return
        val sub = payload[0].toInt() and 0xFF
        if (sub != 0) {
            log("RX AB sub=$sub ignorato (${payload.size} byte)")
            return
        }
        val records = ArrayList<Pair<Long, Int>>()
        var i = 2
        while (i + 4 < payload.size) {
            val bpm = payload[i].toInt() and 0xFF
            val ts = ((payload[i + 4].toLong() and 0xFF) shl 24) or
                ((payload[i + 3].toLong() and 0xFF) shl 16) or
                ((payload[i + 2].toLong() and 0xFF) shl 8) or
                (payload[i + 1].toLong() and 0xFF)
            if (bpm > 0) records.add((ts * 1000L) to bpm)
            i += 5
        }
        log("RX AB storico: ${records.size} misure")
        update { it.copy(hrBusy = null) }
        ioScope.launch {
            if (records.isNotEmpty()) heartRepository.saveHistory(records)
            mainHandler.post { onHistory?.invoke(records) }
        }
    }

    private fun handleOnceHr(payload: ByteArray) {
        if (payload.isEmpty()) return
        val bpm = payload[0].toInt() and 0xFF
        log("RX 6D misura=${payload.size}B valore=$bpm")
        if (payload.size == 1) {
            cancelMeasureTimeout()
            update { it.copy(measuring = false, liveHeartRate = if (bpm in 30..220) bpm else null) }
            if (bpm in 30..220) {
                val now = System.currentTimeMillis()
                ioScope.launch {
                    heartRepository.saveOnce(now, bpm)
                    mainHandler.post { onOnce?.invoke(bpm) }
                }
            }
        } else {
            update { it.copy(liveHeartRate = if (bpm in 30..220) bpm else it.liveHeartRate) }
        }
    }

    private fun handleStandardHeartRate(value: ByteArray) {
        if (value.size < 2) return
        val flags = value[0].toInt() and 0xFF
        val bpm = if (flags and 0x01 != 0 && value.size >= 3) {
            (value[1].toInt() and 0xFF) or ((value[2].toInt() and 0xFF) shl 8)
        } else {
            value[1].toInt() and 0xFF
        }
        log("RX 2A37 HR=$bpm flags=%02X".format(flags))
        if (bpm in 30..220) {
            if (_state.value.measuring) measureLastBpm = bpm
            update { it.copy(liveHeartRate = bpm) }
            onLive?.invoke(bpm)
        }
    }

    // ------------------------------------------------------- GATT op queue

    private fun enqueueStartupOps() {
        gattExecutor.execute {
            queue.clear()
            pendingUuid = null
            pendingToken++
            queue.add(Op.EnableNotify(MoyoungProtocol.CHAR_NOTIFY))
            queue.add(Op.EnableNotify(MoyoungProtocol.CHAR_STATUS))
            queue.add(Op.EnableNotify(MoyoungProtocol.CHAR_HEART_RATE))
            queue.add(Op.Read(MoyoungProtocol.CHAR_MANUFACTURER))
            queue.add(Op.Read(MoyoungProtocol.CHAR_SOFTWARE_REV))
            queue.add(Op.Read(MoyoungProtocol.CHAR_MODEL))
            queue.add(Op.Read(MoyoungProtocol.CHAR_HARDWARE_REV))
            queue.add(Op.Read(MoyoungProtocol.CHAR_SERIAL))
            queue.add(Op.Read(MoyoungProtocol.CHAR_BATTERY))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(MoyoungProtocol.CMD_DEVICE_QUERY, byteArrayOf(MoyoungProtocol.SUB_MANUFACTURER.toByte()))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(MoyoungProtocol.CMD_DEVICE_QUERY, byteArrayOf(MoyoungProtocol.SUB_FIRMWARE.toByte()))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(MoyoungProtocol.CMD_DEVICE_QUERY, byteArrayOf(MoyoungProtocol.SUB_APP_VERSION.toByte()))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(MoyoungWatchface.CMD_LAYOUT_QUERY, MoyoungWatchface.layoutQueryPayload())))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(MoyoungWatchface.CMD_INFO, byteArrayOf(0x02))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0xB4, byteArrayOf(0x10))))
            // Time and timezone sync (Da Fit syncTime/sendCurrentTimezone: cmd 0x31 + cmd 0xBB).
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x31, MoyoungSettings.timePayload())))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0xBB, MoyoungSettings.timezonePayload())))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x1C, MoyoungSettings.otherMessageStatePayload(true))))
            // Make notification alerts audible and vibration strong on the watch.
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            val maxVol = (audio?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) ?: 15).coerceIn(1, 15)
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x67, MoyoungSettings.maxVolumePayload(maxVol))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x67, MoyoungSettings.currentVolumePayload(maxVol))))
            // Screen timeout (default 30 s) and wake on wrist raise (quick view, full day).
            val screenTimeout = prefs.getInt("screen_timeout", 30).let { if (it >= 255) 255 else it.coerceIn(5, 30) }
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x7D, MoyoungSettings.displayTimePayload(screenTimeout))))
            val quickView = prefs.getBoolean("quick_view", true)
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x18, MoyoungSettings.quickViewPayload(quickView))))
            if (quickView) {
                val start = prefs.getInt("quick_view_start", 0).coerceIn(0, 1439)
                val end = prefs.getInt("quick_view_end", 1439).coerceIn(0, 1439)
                queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x72, MoyoungSettings.quickViewRangePayload(start / 60, start % 60, end / 60, end % 60))))
            }
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x8D, ByteArray(0))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x28, ByteArray(0))))
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x82, ByteArray(0))))
            // Automatic heart-rate measurement interval (Da Fit queryTimingMeasureHeartRate: cmd 0x2F).
            queue.add(Op.Write(MoyoungProtocol.CHAR_WRITE, MoyoungProtocol.encode(0x2F, ByteArray(0))))
            nextOp()
        }
    }

    private fun completeOp(uuid: UUID?, token: Int = pendingToken) {
        gattExecutor.execute {
            if (pendingUuid == null || pendingUuid != uuid || pendingToken != token) return@execute
            pendingUuid = null
            // Da Fit paces command frames ~120 ms apart; the watch drops back-to-back commands.
            mainHandler.postDelayed({
                gattExecutor.execute { if (pendingUuid == null) nextOp() }
            }, 120)
        }
    }

    private fun nextOp() {
        val g = gatt ?: return
        val op = queue.removeFirstOrNull()
        if (op == null) {
            if (_state.value.status != "PRONTO") {
                update { it.copy(status = "PRONTO") }
                log("Inizializzazione completata")
            }
            maybeAutoSync()
            return
        }
        val ok = when (op) {
            is Op.EnableNotify -> enableNotify(g, op.uuid)
            is Op.Read -> {
                pendingUuid = op.uuid
                pendingToken++
                val ch = g.getService(MoyoungProtocol.SERVICE_DEVICE_INFO)?.getCharacteristic(op.uuid)
                    ?: g.getService(MoyoungProtocol.SERVICE_BATTERY)?.getCharacteristic(op.uuid)
                    ?: g.getService(MoyoungProtocol.SERVICE_HEART_RATE)?.getCharacteristic(op.uuid)
                if (ch == null) {
                    pendingUuid = null
                    log("Caratteristica ${short(op.uuid)} assente")
                    false
                } else {
                    g.readCharacteristic(ch)
                }
            }
            is Op.Write -> {
                val bulk = op.uuid == MoyoungProtocol.CHAR_WRITE_CHUNK
                if (!bulk && op.writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
                    pendingToken++
                    activeWriteToken = pendingToken
                    writeNextSlice(g, op)
                } else {
                    if (activeWriteOp == null) {
                        activeWriteOp = op
                        activeWriteOffset = 0
                        pendingToken++
                        activeWriteToken = pendingToken
                    }
                    writeNextSlice(g, op)
                }
            }
        }
        if (!ok) nextOp()
    }

    private fun writeNextSlice(g: BluetoothGatt, op: Op.Write): Boolean {
        val ch = g.getService(MoyoungProtocol.SERVICE_DATA)?.getCharacteristic(op.uuid)
        if (ch == null) {
            activeWriteOp = null
            activeWriteOffset = 0
            pendingUuid = null
            log("Caratteristica ${short(op.uuid)} assente")
            nextOp()
            return true
        }
        val noResponse = op.writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val bulk = op.uuid == MoyoungProtocol.CHAR_WRITE_CHUNK
        if ((bulk || !noResponse) && activeWriteOffset >= op.value.size) {
            finishWriteOp()
            return true
        }
        val mtu = _state.value.mtu ?: 517
        val maxSlice = if (!bulk && noResponse) op.value.size else maxOf(20, (mtu - 3).coerceAtMost(512))
        val offset = if (!bulk && noResponse) 0 else activeWriteOffset
        val sliceLen = minOf(maxSlice, op.value.size - offset)
        val slice = op.value.copyOfRange(offset, offset + sliceLen)
        pendingUuid = op.uuid
        val token = activeWriteToken
        if (op.uuid == MoyoungProtocol.CHAR_WRITE) {
            log("TX ${MoyoungProtocol.hex(op.value)}")
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, slice, op.writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            ch.value = slice
            @Suppress("DEPRECATION")
            ch.writeType = op.writeType
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
        if (!started) {
            activeWriteOp = null
            activeWriteOffset = 0
            pendingUuid = null
            log("writeCharacteristic ${short(op.uuid)} fallito")
            nextOp()
            return true
        }
        activeWriteSlice = sliceLen
        if (!bulk && noResponse) {
            // Write-without-response may not deliver onCharacteristicWrite on every ROM.
            mainHandler.postDelayed({ completeOp(op.uuid, token) }, 120)
        } else {
            val offsetNow = activeWriteOffset
            activeWriteTimeout?.let { mainHandler.removeCallbacks(it) }
            val timeout = Runnable {
                gattExecutor.execute {
                    if (activeWriteOp === op && activeWriteToken == token && activeWriteOffset == offsetNow) {
                        log("Timeout write ${short(op.uuid)}")
                        finishWriteOp()
                    }
                }
            }
            activeWriteTimeout = timeout
            mainHandler.postDelayed(timeout, 1500)
        }
        return true
    }

    private fun finishWriteOp() {
        val op = activeWriteOp
        activeWriteTimeout?.let { mainHandler.removeCallbacks(it) }
        activeWriteTimeout = null
        activeWriteOp = null
        activeWriteOffset = 0
        if (op != null && pendingUuid == op.uuid) pendingUuid = null
        nextOp()
    }

    private fun enableNotify(g: BluetoothGatt, uuid: UUID): Boolean {
        val ch = g.getCharacteristic(uuid)
        if (ch == null) {
            log("Caratteristica ${short(uuid)} assente")
            return false
        }
        pendingUuid = uuid
        pendingToken++
        if (!g.setCharacteristicNotification(ch, true)) {
            pendingUuid = null
            log("setCharacteristicNotification ${short(uuid)} fallito")
            return false
        }
        val cccd = ch.getDescriptor(MoyoungProtocol.CCCD)
        if (cccd == null) {
            pendingUuid = null
            log("CCCD ${short(uuid)} assente")
            return false
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }
        if (!started) {
            pendingUuid = null
            log("writeDescriptor ${short(uuid)} fallito")
        }
        return started
    }

    private fun BluetoothGatt.getCharacteristic(uuid: UUID): BluetoothGattCharacteristic? {
        val services = services ?: return null
        for (s in services) {
            s.getCharacteristic(uuid)?.let { return it }
        }
        return null
    }

    private fun short(uuid: UUID?): String =
        uuid?.toString()?.substring(4, 8)?.uppercase() ?: "?"

    /** Called periodically by WatchService: scans or reconnects when idle. */
    fun ensureConnected() {
        val a = adapter ?: return
        if (!a.isEnabled) return
        if (gatt != null || scanning) return
        val status = _state.value.status
        if (status.startsWith("CONNESSIONE") || status.startsWith("SCOPERTA") ||
            status.startsWith("MTU") || status.startsWith("INIZIALIZZAZIONE")
        ) return
        val now = android.os.SystemClock.elapsedRealtime()
        val address = prefs.getString("address", null)
        if (address != null) {
            if (now - lastConnectAttempt < reconnectBackoffMs()) return
            lastConnectAttempt = now
            connect(address, autoConnect = true)
        } else {
            if (now - lastScanAttempt < 15_000) return
            lastScanAttempt = now
            startScan()
        }
    }

    companion object {
        /** Heart-rate series: 4 chunks x 72 samples, timeout/retry while waiting for missing chunks. */
        private const val SERIES_CHUNK_LEN = 72
        private const val SERIES_TIMEOUT_MS = 4_000L
        private const val SERIES_MAX_RETRIES = 2

        /** Auto data sync after connection: throttled like Da Fit (syncTodayHeartRate, 120 s). */
        private const val AUTO_SYNC_MIN_INTERVAL_MS = 120_000L
        private const val AUTO_SYNC_TIMEOUT_MS = 20_000L

        @Volatile
        private var sharedInstance: WatchBleClient? = null

        /** Application-wide singleton: shared by the UI (ViewModel), WatchService and debug tools. */
        fun shared(context: Context): WatchBleClient =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: WatchBleClient(context.applicationContext).also { sharedInstance = it }
            }

        /** Only used by the debug-build broadcast receiver and NotificationForwarder. */
        @Volatile
        var debugInstance: WatchBleClient? = null
    }
}
