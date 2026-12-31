package net.enne2.dafig

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.enne2.dafig.ui.DeviceScreen
import net.enne2.dafig.ui.HeartScreen
import net.enne2.dafig.ui.SettingsScreen
import net.enne2.dafig.ui.SleepScreen
import net.enne2.dafig.ui.StyleScreen
import net.enne2.dafig.ui.WatchfaceScreen
import net.enne2.dafig.service.WatchService
import net.enne2.dafig.ui.theme.DaFigTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DeviceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchService.start(this)
        setContent {
            val style by viewModel.style.collectAsStateWithLifecycle()
            DaFigTheme(palette = style.effective.palette) {
                val state by viewModel.state.collectAsStateWithLifecycle()
                val heart by viewModel.heart.collectAsStateWithLifecycle()
                val sleep by viewModel.sleep.collectAsStateWithLifecycle()
                val settings by viewModel.settings.collectAsStateWithLifecycle()
                var tab by rememberSaveable { mutableIntStateOf(intent.getIntExtra("tab", 0)) }
                var showStyle by rememberSaveable { mutableStateOf(intent.getBooleanExtra("style", false)) }
                var hasPermissions by remember { mutableStateOf(hasBlePermissions(this)) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { hasPermissions = hasBlePermissions(this) }

                LaunchedEffect(Unit) {
                    if (!hasPermissions) launcher.launch(neededPermissions())
                }

                // Dedicated single-watch app: scan and connect to the D2 as soon as it appears.
                LaunchedEffect(hasPermissions) {
                    if (hasPermissions && state.selected == null && !state.scanning && state.status == "PRONTO") {
                        viewModel.startScan()
                    }
                }
                // If the watch is not advertising, try a direct connection to the last address.
                LaunchedEffect(state.scanning, state.status) {
                    if (hasPermissions && !state.scanning && state.selected == null &&
                        state.status != "PRONTO" && state.status != "CONNESSIONE…" &&
                        state.status != "SCOPERTA SERVIZI…" && state.status != "MTU…" &&
                        state.status != "INIZIALIZZAZIONE…" && state.status != "DISCONNESSO" &&
                        viewModel.savedAddress != null && state.status != "PRONTO"
                    ) {
                        val last = state.found.firstOrNull { it.address == viewModel.savedAddress }
                        if (last != null || state.status.startsWith("TROVATI") || state.status.startsWith("NESSUN")) {
                            viewModel.connectSaved()
                        }
                    }
                }
                LaunchedEffect(state.found, state.scanning) {
                    if (hasPermissions && state.scanning && state.selected == null) {
                        val d2 = state.found.firstOrNull {
                            it.name.equals("D2", ignoreCase = true) ||
                                it.address == viewModel.savedAddress ||
                                it.firmwareType == "B4E"
                        }
                        if (d2 != null) viewModel.connect(d2.address)
                    }
                }

                if (showStyle) {
                    StyleScreen(
                        style = style,
                        hasPermissions = hasPermissions,
                        onSelectFollow = viewModel::selectFollowLauncher,
                        onSelectPreset = viewModel::selectPresetStyle,
                        onApplyCustom = viewModel::applyCustomStyle,
                        onBack = { showStyle = false }
                    )
                } else if (tab == 0) {
                    DeviceScreen(
                        state = state,
                        hasPermissions = hasPermissions,
                        savedAddress = viewModel.savedAddress,
                        savedName = viewModel.savedName,
                        onScan = viewModel::startScan,
                        onStopScan = viewModel::stopScan,
                        onConnect = viewModel::connect,
                        onConnectSaved = viewModel::connectSaved,
                        onDisconnect = viewModel::disconnect,
                        onRequestPermissions = { launcher.launch(neededPermissions()) },
                        tabIndex = tab,
                        onSelectTab = { tab = it }
                    )
                } else if (tab == 1) {
                    HeartScreen(
                        state = state,
                        heart = heart,
                        hasPermissions = hasPermissions,
                        tabIndex = tab,
                        onSelectTab = { tab = it },
                        onMeasure = viewModel::measureNow,
                        onTodaySeries = viewModel::queryTodaySeries,
                        onHistory = viewModel::queryHistory,
                        onSetHrInterval = viewModel::setHrAutoInterval,
                        onRequestPermissions = { launcher.launch(neededPermissions()) }
                    )
                } else if (tab == 2) {
                    SleepScreen(
                        state = state,
                        sleep = sleep,
                        hasPermissions = hasPermissions,
                        tabIndex = tab,
                        onSelectTab = { tab = it },
                        onRefreshSleep = viewModel::querySleep,
                        onRequestPermissions = { launcher.launch(neededPermissions()) }
                    )
                } else if (tab == 3) {
                    WatchfaceScreen(
                        state = state,
                        hasPermissions = hasPermissions,
                        tabIndex = tab,
                        onSelectTab = { tab = it },
                        onRefresh = viewModel::refreshWatchfaceInfo,
                        onUpload = viewModel::uploadWatchface,
                        onReset = viewModel::resetWatchface,
                        onRequestPermissions = { launcher.launch(neededPermissions()) }
                    )
                } else {
                    SettingsScreen(
                        state = state,
                        settings = settings,
                        hasPermissions = hasPermissions,
                        tabIndex = tab,
                        onSelectTab = { tab = it },
                        onSaveAlarm = viewModel::saveAlarm,
                        onDeleteAlarm = viewModel::deleteAlarm,
                        onSyncAlarms = viewModel::syncAlarms,
                        onReadAlarms = viewModel::readAlarms,
                        onAddContact = viewModel::addContact,
                        onDeleteContact = viewModel::deleteContact,
                        onSyncContacts = viewModel::syncContacts,
                        onReadContacts = viewModel::readContacts,
                        onStopFindPhone = viewModel::stopFindPhone,
                        onFindWatch = viewModel::findWatch,
                        onForwardNotifications = viewModel::setForwardNotifications,
                        onSendTestNotifications = viewModel::sendTestNotifications,
                        onSetScreenTimeout = viewModel::setScreenTimeout,
                        onSetQuickView = viewModel::setQuickView,
                        onSetQuickViewRange = viewModel::setQuickViewRange,
                        onRefreshScreen = viewModel::queryScreenSettings,
                        style = style,
                        onOpenStyle = { showStyle = true }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStyle()
    }

    private fun hasBlePermissions(context: Context): Boolean = neededPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun neededPermissions(): Array<String> {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            base + Manifest.permission.POST_NOTIFICATIONS
        } else base
    }
}
