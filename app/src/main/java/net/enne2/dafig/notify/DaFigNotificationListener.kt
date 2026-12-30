package net.enne2.dafig.notify

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class DaFigNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        // Keep the BLE client alive even if the activity was closed.
        runCatching { net.enne2.dafig.service.WatchService.start(this) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0 && n.extras.getCharSequence(Notification.EXTRA_TEXT) == null) return
        val extras = n.extras ?: return
        val title = firstNonEmpty(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        )
        var text = firstNonEmpty(
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
        )
        if (text.isEmpty()) {
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            if (lines != null && lines.isNotEmpty()) {
                // Gmail puts the useful line first; other apps stack lines in reverse order.
                text = if (sbn.packageName == "com.google.android.gm") {
                    lines[0]?.toString()?.trim().orEmpty()
                } else {
                    lines.joinToString(" ") { it.toString().trim() }.trim()
                }
            }
        }
        if (text.isEmpty()) {
            @Suppress("DEPRECATION")
            val messages = extras.getParcelableArrayList<android.os.Bundle>(Notification.EXTRA_MESSAGES)
            val last = messages?.lastOrNull()
            if (last != null) {
                val msg = last.getCharSequence("text")?.toString()?.trim().orEmpty()
                val sender = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    last.getParcelable<android.app.Person>("sender_person")?.name?.toString()?.trim().orEmpty()
                } else {
                    last.getCharSequence("sender")?.toString()?.trim().orEmpty()
                }
                text = when {
                    sender.isNotEmpty() && msg.isNotEmpty() -> "$sender: $msg"
                    msg.isNotEmpty() -> msg
                    else -> ""
                }
            }
        }
        if (text.isEmpty() && title.isEmpty()) return
        val appName = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        NotificationForwarder.noteSeen(sbn.packageName)
        NotificationForwarder.forward(sbn.packageName, appName, title, text, n.category)
    }

    private fun firstNonEmpty(vararg values: CharSequence?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.toString()?.trim().orEmpty()
}
