package com.islandx

import android.app.*
import android.content.Intent
import android.os.IBinder
import android.view.WindowManager

/** Fallback island (normal overlay). Not used when the Accessibility service is enabled. */
class IslandService : Service() {
    private var host: OverlayHost? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.load(this)
        val ch = "island"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "IslandX", NotificationManager.IMPORTANCE_MIN))
        startForeground(1, Notification.Builder(this, ch).setContentTitle("IslandX running")
            .setSmallIcon(android.R.drawable.ic_menu_info_details).build())
        if (IslandAccessibilityService.connected) { stopSelf(); return }
        host = OverlayHost(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY).also { it.show() }
    }
    override fun onDestroy() { host?.hide(); host = null; super.onDestroy() }
    override fun onBind(i: Intent?): IBinder? = null
}
