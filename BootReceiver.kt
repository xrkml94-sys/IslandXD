package com.islandx

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Brings the island back after a reboot and after the app has been updated (if it was enabled). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Prefs.load(c)
        if (Prefs.enabled && !IslandAccessibilityService.connected && Settings.canDrawOverlays(c)) {
            runCatching { c.startForegroundService(Intent(c, IslandService::class.java)) }
        }
    }
}
