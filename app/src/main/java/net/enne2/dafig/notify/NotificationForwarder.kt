package net.enne2.dafig.notify

import android.app.Notification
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

    /** Opt-in default: only known messaging apps forward to the watch. */
    val DEFAULT_ENABLED = setOf(
        "com.whatsapp",
        "org.telegram.messenger",
        "com.facebook.orca",
        "com.google.android.gm",
        "com.google.android.apps.messaging"
    )

    private val lastContent = HashMap<String, Pair<String, Long>>()
    private val lastPush = HashMap<String, Long>()
    private val seen = LinkedHashSet<String>()

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var allowed: Set<String> = DEFAULT_ENABLED

    fun load(context: android.content.Context) {
        val prefs = context.getSharedPreferences("dafig", android.content.Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("forward_notifications", true)
        allowed = prefs.getStringSet("notify_enabled_pkgs", null)?.toSet() ?: DEFAULT_ENABLED
    }

    fun setAppAllowed(context: android.content.Context, pkg: String, on: Boolean) {
        val next = allowed.toMutableSet()
        if (on) next.add(pkg) else next.remove(pkg)
        allowed = next
        context.getSharedPreferences("dafig", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("notify_enabled_pkgs", next).apply()
    }

    fun isAllowed(pkg: String): Boolean = pkg in allowed

    /** Apps to show in the settings list: enabled + seen + defaults. */
    fun knownPackages(context: android.content.Context): List<Pair<String, String>> {
        val pm = context.packageManager
        return (allowed + seen + DEFAULT_ENABLED).sorted().map { p ->
            p to runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
        }
    }

    fun noteSeen(pkg: String) {
        seen.add(pkg)
    }

    fun forward(packageName: String, appName: String, title: String, text: String, category: String?) {
        if (!enabled) return
        if (packageName !in allowed) return
        val now = System.currentTimeMillis()
        // Da Fit-style throttle per package: 5s for WhatsApp, 600ms for the rest.
        val minGap = if (packageName == "com.whatsapp") 5_000L else 600L
        val last = lastPush[packageName]
        if (last != null && now - last < minGap) return
        val type = notificationTypeFor(packageName)
        // Da Fit drops non-message categories for the SMS/messaging type.
        if (type == 1 && category != Notification.CATEGORY_MESSAGE) return
        val client = WatchBleClient.debugInstance
        val cleanTitle = title.removeSuffix(":").trim()
        val merged = when {
            title.isBlank() -> text
            text.isBlank() -> title
            text.startsWith(cleanTitle, ignoreCase = true) -> text
            else -> "$cleanTitle: $text"
        }.trim()
        if (merged.isEmpty()) return
        // Drop repeated updates of the same notification content, but let new messages through.
        val dedupKey = "$packageName|$title|$text"
        val previous = lastContent[packageName]
        if (previous != null && previous.first == dedupKey && now - previous.second < 10_000) return
        lastContent[packageName] = dedupKey to now
        lastPush[packageName] = now
        val sent = client?.sendNotification(type, merged) ?: false
        val entry = ForwardedNotification(
            time = now,
            packageName = packageName,
            appName = appName,
            title = title,
            text = merged.take(120),
            type = type,
            sent = sent
        )
        _recent.value = (listOf(entry) + _recent.value).take(20)
    }

    private val _recent = MutableStateFlow<List<ForwardedNotification>>(emptyList())
    val recent: StateFlow<List<ForwardedNotification>> = _recent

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