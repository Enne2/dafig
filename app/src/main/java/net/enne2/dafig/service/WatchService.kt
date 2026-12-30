package net.enne2.dafig.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.enne2.dafig.MainActivity
import net.enne2.dafig.R
import net.enne2.dafig.ble.WatchBleClient
import net.enne2.dafig.notify.NotificationForwarder

/**
 * Foreground service that keeps the D2 BLE connection (and notification forwarding) alive when
 * the activity is closed or in the background. Reconnects periodically via WatchBleClient.
 */
class WatchService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var client: WatchBleClient? = null

    private val reconnectTask = object : Runnable {
        override fun run() {
            runCatching { client?.ensureConnected() }
            handler.postDelayed(this, 7_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("dafig", MODE_PRIVATE)
        NotificationForwarder.enabled = prefs.getBoolean("forward_notifications", true)
        client = WatchBleClient.shared(this)
        createChannel()
        startForegroundCompat("avvio…")
        android.util.Log.d("DaFig", "WatchService avviato")
        scope.launch {
            client?.state?.map { it.status }?.distinctUntilChanged()?.collect { status ->
                updateNotification(status)
            }
        }
        handler.post(reconnectTask)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(reconnectTask)
        handler.post(reconnectTask)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(reconnectTask)
        scope.cancel()
        android.util.Log.d("DaFig", "WatchService fermato")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Da Fig in background",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Mantiene la connessione al watch e inoltra le notifiche"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(status: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (status == "PRONTO") "Watch connesso" else "Watch: $status"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_dafig)
            .setContentTitle("Da Fig")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pending)
            .build()
    }

    private fun startForegroundCompat(status: String) {
        val n = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun updateNotification(status: String) {
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(status))
        }
    }

    companion object {
        const val CHANNEL_ID = "dafig_watch_service"
        const val NOTIF_ID = 42

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, WatchService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
