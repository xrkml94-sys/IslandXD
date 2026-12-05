package com.islandx

import android.app.*
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager

/** Fallback island (normal overlay). Not used when the Accessibility service is enabled. */
class IslandService : Service() {
    private var host: OverlayHost? = null
    private val h = Handler(Looper.getMainLooper())

    private fun build() {
        host?.hide(); host = null
        if (IslandAccessibilityService.connected) { stopSelf(); return }
        if (!Settings.canDrawOverlays(this)) return            // would crash otherwise; wait for the permission
        host = OverlayHost(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY).also { it.show() }
    }

    /** Every 20 s: if the island window was removed by the system, rebuild it. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!Prefs.enabled) { stopSelf(); return }
            if (IslandAccessibilityService.connected) { stopSelf(); return }
            runCatching { if (host?.alive() != true) build() }
            h.postDelayed(this, 20_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.load(this)
        val ch = "island"
        runCatching {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(ch, "IslandX", NotificationManager.IMPORTANCE_MIN))
        }
        runCatching {
            startForeground(1, Notification.Builder(this, ch).setContentTitle("IslandX running")
                .setSmallIcon(android.R.drawable.ic_menu_info_details).build())
        }
        runCatching { build() }
        h.postDelayed(watchdog, 20_000L)
    }

    /** Called again whenever the app asks for the island: bring it back if it is missing. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.load(this)
        if (!Prefs.enabled) { stopSelf(); return START_NOT_STICKY }
        runCatching { if (host?.alive() != true) build() }
        return START_STICKY
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        host?.hide(); host = null
        super.onDestroy()
    }
    override fun onBind(i: Intent?): IBinder? = null
}
