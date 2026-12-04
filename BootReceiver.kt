package com.islandx

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Restarts the island after the phone reboots (if it was enabled). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        Prefs.load(c)
        if (Prefs.enabled && Settings.canDrawOverlays(c)) {
            runCatching { c.startForegroundService(Intent(c, IslandService::class.java)) }
        }
    }
}
