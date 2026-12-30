package net.enne2.dafig.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the background watch service after reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                runCatching { WatchService.start(context) }
            }
        }
    }
}
