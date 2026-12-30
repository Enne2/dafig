package net.enne2.dafig.notify

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.enne2.dafig.ble.WatchBleClient

data class ForwardedNotification(
    val time: Long,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val type: Int,
    val sent: Boolean
)

/** Shared bridge between the NotificationListenerService and the BLE client. */
object NotificationForwarder {

    private val lastContent = HashMap<String, Pair<String, Long>>()

    private val _recent = MutableStateFlow<List<ForwardedNotification>>(emptyList())
    val recent: StateFlow<List<ForwardedNotification>> = _recent

    @Volatile
    var enabled: Boolean = true

    fun forward(packageName: String, appName: String, title: String, text: String) {
        if (!enabled) return
        val client = WatchBleClient.debugInstance
        val type = notificationTypeFor(packageName)
        val cleanTitle = title.removeSuffix(":").trim()
        val merged = when {
            title.isBlank() -> text
            text.isBlank() -> title
            text.startsWith(cleanTitle, ignoreCase = true) -> text
            else -> "$cleanTitle: $text"
        }.trim()
        if (merged.isEmpty()) return
        // Drop repeated updates of the same notification content, but let new messages through.
        val now = System.currentTimeMillis()
        val dedupKey = "$packageName|$title|$text"
        val previous = lastContent[packageName]
        if (previous != null && previous.first == dedupKey && now - previous.second < 10_000) return
        lastContent[packageName] = dedupKey to now
        val sent = client?.sendNotification(type, merged) ?: false
        val entry = ForwardedNotification(
            time = System.currentTimeMillis(),
            packageName = packageName,
            appName = appName,
            title = title,
            text = merged.take(120),
            type = type,
            sent = sent
        )
        _recent.value = (listOf(entry) + _recent.value).take(20)
    }

    /** Notification type codes from MoyoungConstants (0x41 payload byte). */
    fun notificationTypeFor(packageName: String): Int = when {
        packageName == "com.tencent.mm" -> 2            // WeChat
        packageName == "com.tencent.mobileqq" -> 3      // QQ
        packageName == "com.facebook.katana" || packageName == "com.facebook.lite" -> 4
        packageName == "com.twitter.android" -> 5
        packageName == "com.instagram.android" -> 6
        packageName.startsWith("com.skype") -> 7
        packageName == "com.whatsapp" -> 8
        packageName == "jp.naver.line.android" -> 9
        packageName == "com.kakao.talk" -> 10
        packageName == "com.facebook.orca" || packageName == "com.facebook.mlite" -> 12 // Messenger
        packageName == "org.telegram.messenger" || packageName == "org.telegram.messenger.web" -> 14
        packageName == "com.google.android.gm" -> 17    // Gmail (Da Fit resolveMessageType)
        packageName == "com.microsoft.office.outlook" -> 20 // Outlook
        packageName == "com.whatsapp.w4b" -> 46         // WhatsApp Business
        packageName == "com.microsoft.teams" -> 53      // Microsoft Teams
        packageName.contains("messaging") || packageName.contains("mms") ||
            packageName.contains("sms") || packageName == "com.google.android.apps.messaging" -> 1
        else -> 11                                       // other
    }
}
