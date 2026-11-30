package com.kotel.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts monitoring after a reboot or an app update if it was running. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = Settings(context)
        if (s.monitoring && s.isConfigured()) {
            try {
                MonitorService.start(context)
            } catch (_: Exception) {
                // Background start not allowed on this device; user will reopen the app.
            }
        }
    }
}
