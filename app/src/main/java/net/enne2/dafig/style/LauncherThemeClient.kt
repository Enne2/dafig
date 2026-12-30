package net.enne2.dafig.style

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import androidx.compose.ui.graphics.Color

/**
 * Reads the Terminal Signal theme through its read-only ContentProvider:
 * content://com.minimo.launcher.theme/current
 */
class LauncherThemeClient(context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver

    fun query(): LauncherTheme? {
        return try {
            resolver.query(URI, null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                fun col(name: String): String? = c.getColumnIndex(name).takeIf { it >= 0 }?.let {
                    if (c.isNull(it)) null else c.getString(it)
                }
                fun color(name: String): Color? = col(name)?.let { parseColor(it) }
                val bg = color("background") ?: return null
                val fg = color("foreground") ?: return null
                val accent = color("accent") ?: return null
                val dim = color("dim") ?: StyleCatalog.deriveDim(bg, fg)
                LauncherTheme(
                    theme = col("theme") ?: "",
                    label = col("label") ?: col("theme") ?: "Terminal Signal",
                    dark = col("dark") == "1",
                    background = bg,
                    foreground = fg,
                    accent = accent,
                    dim = dim,
                    font = col("font") ?: "",
                    source = col("source") ?: ""
                )
            }
        } catch (t: Throwable) {
            null
        }
    }

    fun registerObserver(observer: ContentObserver) {
        try {
            resolver.registerContentObserver(URI, true, observer)
        } catch (_: Throwable) {
        }
    }

    fun unregisterObserver(observer: ContentObserver) {
        try {
            resolver.unregisterContentObserver(observer)
        } catch (_: Throwable) {
        }
    }

    private fun parseColor(text: String): Color? {
        val s = text.trim().removePrefix("#")
        if (s.length != 6 && s.length != 8) return null
        if (s.any { Character.digit(it, 16) < 0 }) return null
        val value = s.toLong(16)
        return if (s.length == 6) Color(0xFF000000 or value) else Color(value)
    }

    companion object {
        val URI: Uri = Uri.parse("content://com.minimo.launcher.theme/current")
    }
}
