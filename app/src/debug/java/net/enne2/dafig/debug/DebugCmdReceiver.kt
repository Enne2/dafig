package net.enne2.dafig.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import net.enne2.dafig.ble.WatchBleClient
import net.enne2.dafig.data.DaFigDatabase
import net.enne2.dafig.data.SleepSegment
import net.enne2.dafig.data.SleepRepository
import java.time.LocalDate

/** Debug-build only: lets adb trigger client commands without touching the screen. */
class DebugCmdReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra("cmd")) {
            "measure" -> WatchBleClient.debugInstance?.startMeasureOnce()
            "stop" -> WatchBleClient.debugInstance?.stopMeasureOnce()
            "series" -> WatchBleClient.debugInstance?.queryTodayHeartRate()
            "history" -> WatchBleClient.debugInstance?.queryHistoryHeartRate()
            "sleep" -> WatchBleClient.debugInstance?.querySleepHistory()
            "disconnect" -> WatchBleClient.debugInstance?.disconnect()
            "seed_sleep" -> seedSleep(context)
            "clear_sleep" -> clearSleep(context)
            "seed_settings" -> seedSettings(context)
            "clear_settings" -> clearSettings(context)
            "alarms" -> WatchBleClient.debugInstance?.queryAlarms()
            "alarm_add" -> WatchBleClient.debugInstance?.addAlarm(
                intent.getIntExtra("id", 0),
                intent.getIntExtra("hour", 7),
                intent.getIntExtra("minute", 0),
                intent.getIntExtra("mask", 0),
                true
            )
            "alarm_del" -> WatchBleClient.debugInstance?.deleteAlarm(intent.getIntExtra("id", 0))
            "alarms_clear" -> WatchBleClient.debugInstance?.deleteAllAlarms()
            "contacts_config" -> WatchBleClient.debugInstance?.queryContactConfig()
            "contacts_count" -> WatchBleClient.debugInstance?.queryContactCount()
            "contact_add" -> WatchBleClient.debugInstance?.sendContact(
                intent.getIntExtra("id", 0),
                intent.getStringExtra("name") ?: "Test",
                intent.getStringExtra("number") ?: "+391234567"
            )
            "contact_del" -> WatchBleClient.debugInstance?.deleteContact(intent.getIntExtra("id", 0))
            "find_device" -> WatchBleClient.debugInstance?.findDevice()
            "screen_query" -> WatchBleClient.debugInstance?.queryScreenSettings()
            "screen_time" -> WatchBleClient.debugInstance?.setDisplayTime(intent.getIntExtra("seconds", 30))
            "quick_view" -> WatchBleClient.debugInstance?.setQuickView(intent.getBooleanExtra("enabled", true))
            "quick_view_range" -> WatchBleClient.debugInstance?.setQuickViewRange(
                intent.getIntExtra("start_min", 420),
                intent.getIntExtra("end_min", 1320)
            )
            "raw" -> {
                val cmd = intent.getStringExtra("cmd_hex")?.toIntOrNull(16)
                val payloadHex = intent.getStringExtra("payload_hex") ?: ""
                val clean = payloadHex.replace(" ", "").replace(":", "")
                val payload = if (clean.isEmpty()) ByteArray(0) else ByteArray(clean.length / 2) {
                    clean.substring(it * 2, it * 2 + 2).toInt(16).toByte()
                }
                if (cmd != null) WatchBleClient.debugInstance?.sendCommand(cmd, payload)
            }
            "notify_test" -> {
                val c = WatchBleClient.debugInstance
                c?.sendNotification(8, "WhatsApp: test Da Fig")
                c?.sendNotification(17, "Gmail: test Da Fig")
                c?.sendNotification(20, "Outlook: test Da Fig")
                c?.sendNotification(53, "Teams: test Da Fig")
                c?.sendNotification(11, "Altre app: test Da Fig")
            }
            "find_phone_ack" -> WatchBleClient.debugInstance?.sendFindPhoneActive()
            "find_phone_stop" -> WatchBleClient.debugInstance?.sendFindPhoneStop()
            "notify" -> WatchBleClient.debugInstance?.sendNotification(
                intent.getIntExtra("type", 11),
                intent.getStringExtra("text") ?: "Da Fig: test notifica"
            )
            "wf_query" -> WatchBleClient.debugInstance?.queryWatchfaceCapabilities()
            "wf_upload" -> uploadTestWatchface(context)
            "wf_reset" -> WatchBleClient.debugInstance?.resetWatchface()
            "wf_store" -> {
                val dir = context.getExternalFilesDir(null) ?: context.filesDir
                val file = java.io.File(dir, "wf_store.bin")
                if (!file.exists()) {
                    android.util.Log.e("DaFig", "wf_store: wf_store.bin mancante")
                } else {
                    val commit = intent.getIntExtra("commit", -1).takeIf { it >= 0 }
                    WatchBleClient.debugInstance?.uploadStoreFace(
                        file.readBytes(),
                        commitId = commit,
                        slot = intent.getIntExtra("slot", 13)
                    )
                }
            }

        }
    }

    private fun uploadTestWatchface(context: Context) {
        Thread {
            try {
                val dir = context.getExternalFilesDir(null) ?: context.filesDir
                val file = java.io.File(dir, "wf_upload.png")
                val src: android.graphics.Bitmap = if (file.exists()) {
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                } else {
                    val b = android.graphics.Bitmap.createBitmap(240, 240, android.graphics.Bitmap.Config.ARGB_8888)
                    val c = android.graphics.Canvas(b)
                    val p = android.graphics.Paint()
                    p.color = android.graphics.Color.rgb(15, 23, 42); c.drawRect(0f, 0f, 240f, 240f, p)
                    p.color = android.graphics.Color.rgb(56, 189, 248); c.drawRect(0f, 0f, 120f, 120f, p)
                    p.color = android.graphics.Color.rgb(248, 250, 252); c.drawRect(120f, 120f, 240f, 240f, p)
                    p.color = android.graphics.Color.rgb(239, 68, 68); c.drawCircle(120f, 120f, 50f, p)
                    p.color = android.graphics.Color.rgb(250, 204, 21); c.drawRect(100f, 20f, 140f, 220f, p)
                    b
                }
                val client = WatchBleClient.debugInstance
                if (client == null) { android.util.Log.e("DaFig", "wf_upload: client null"); return@Thread }
                val layout = client.state.value.watchfaceLayout ?: net.enne2.dafig.ble.MoyoungWatchface.Layout()
                val w = layout.width.takeIf { it > 0 } ?: 240
                val h = layout.height.takeIf { it > 0 } ?: 240
                val tw = layout.thumbWidth.takeIf { it > 0 } ?: 140
                val th = layout.thumbHeight.takeIf { it > 0 } ?: 140
                val photo = net.enne2.dafig.ble.MoyoungWatchface.prepareBitmap(src, w, h, minOf(w, h) / 2)
                val thumb = net.enne2.dafig.ble.MoyoungWatchface.prepareBitmap(src, tw, th, 0)
                val pkg = net.enne2.dafig.ble.MoyoungWatchface.buildBackgroundData(photo, thumb)
                val md5 = net.enne2.dafig.ble.MoyoungWatchface.md5OfPng(photo)
                android.util.Log.d("DaFig", "wf_upload: package ${pkg.size} byte md5=$md5")
                client.uploadWatchface(pkg, md5)
            } catch (t: Throwable) {
                android.util.Log.e("DaFig", "wf_upload failed", t)
            }
        }.start()
    }

    private fun seedSleep(context: Context) {
        val dao = DaFigDatabase.get(context).sleepDao()
        val day = LocalDate.now().minusDays(1).toEpochDay()
        val segments = listOf(
            SleepSegment(1, 23 * 60 + 10, 23 * 60 + 30, 20),
            SleepSegment(2, 23 * 60 + 30, 25 * 60, 90),
            SleepSegment(1, 25 * 60, 26 * 60 + 30, 90),
            SleepSegment(3, 26 * 60 + 30, 27 * 60, 30),
            SleepSegment(2, 27 * 60, 29 * 60 + 20, 140),
            SleepSegment(1, 29 * 60 + 20, 31 * 60 + 10, 110),
            SleepSegment(0, 31 * 60 + 10, 31 * 60 + 20, 10)
        )
        Thread {
            val repo = SleepRepository(dao)
            kotlinx.coroutines.runBlocking { repo.saveDay(LocalDate.ofEpochDay(day), segments) }
        }.start()
    }

    private fun seedSettings(context: Context) {
        val dao = DaFigDatabase.get(context).settingsDao()
        Thread {
            kotlinx.coroutines.runBlocking {
                dao.clearAlarms()
                dao.clearContacts()
                dao.saveAlarm(net.enne2.dafig.data.AlarmEntity(hour = 7, minute = 0, repeatMask = 127, enabled = true))
                dao.saveAlarm(net.enne2.dafig.data.AlarmEntity(hour = 6, minute = 30, repeatMask = 62, enabled = true))
                dao.saveContact(net.enne2.dafig.data.ContactEntity(name = "Mario", number = "+393331234567"))
                dao.saveContact(net.enne2.dafig.data.ContactEntity(name = "Casa", number = "+390835123456"))
            }
        }.start()
    }

    private fun clearSettings(context: Context) {
        val dao = DaFigDatabase.get(context).settingsDao()
        Thread {
            kotlinx.coroutines.runBlocking {
                dao.clearAlarms()
                dao.clearContacts()
            }
        }.start()
    }

    private fun clearSleep(context: Context) {
        val dao = DaFigDatabase.get(context).sleepDao()
        Thread {
            kotlinx.coroutines.runBlocking {
                dao.deleteDay(LocalDate.now().minusDays(1).toEpochDay())
            }
        }.start()
    }
}
