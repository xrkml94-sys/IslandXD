package com.islandx

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.*
import androidx.savedstate.*

@Composable
fun IslandRoot() {
    if (!Prefs.enabled) return
    // Gaming mode (volume up twice): the island becomes a tiny droplet, tap it for temp / battery / CPU / FPS
    if (GameMode.active) GameModeIsland(Modifier.padding(top = Prefs.topOffset.dp)) else IslandUI()
}

/** Puts the island on screen. type = overlay window type (accessibility overlay draws ABOVE the status bar). */
class OverlayHost(private val ctx: Context, private val type: Int) :
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    companion object {
        /** The one island window that is currently on screen (guards against two islands at once). */
        private var active: OverlayHost? = null
    }

    private val lc = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    private val vms = ViewModelStore()
    override val lifecycle: Lifecycle get() = lc
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = vms

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: ComposeView? = null
    private var monitors: Monitors? = null

    private var shownAt = 0L
    private var edge: EdgeHost? = null          // side-button feedback window (volume / power)

    /** Fallback when the accessibility service is off: detect volume-up from the volume broadcast. */
    private var volRx: BroadcastReceiver? = null
    private fun startVolumeWatch() {
        if (type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY || volRx != null) return  // accessibility gets real key events
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != 3) return   // music stream
                val now = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
                val prev = i.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1)
                if (now > prev) GameMode.onVolumeUp()
                if (now != prev) EdgeFx.onVolume(ctx, if (now > prev) 1 else -1, false)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(ctx, rx, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED)
            volRx = rx
        }
    }
    private fun stopVolumeWatch() { volRx?.let { runCatching { ctx.unregisterReceiver(it) } }; volRx = null }
    init { ssc.performRestore(null); lc.currentState = Lifecycle.State.CREATED }

    /** False when the window was shown but the system has since removed it (permission revoked, display change...). */
    fun alive(): Boolean = view?.isAttachedToWindow == true || System.currentTimeMillis() - shownAt < 5000L
    fun isShown(): Boolean = view != null

    fun show() {
        if (view != null) return
        val a = active
        if (a != null && a !== this) {
            val acc = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            if (a.type == acc && type != acc) return   // the accessibility island wins over the fallback one
            a.hide()
        }
        active = this
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(this@OverlayHost)
            setViewTreeSavedStateRegistryOwner(this@OverlayHost)
            setViewTreeViewModelStoreOwner(this@OverlayHost)
            setContent { IslandRoot() }
        }
        try {
            wm.addView(v, lp)
        } catch (e: Throwable) {            // no overlay permission / bad token: do not crash the app
            if (active === this) active = null
            runCatching { v.disposeComposition() }
            return
        }
        view = v
        shownAt = System.currentTimeMillis()
        lc.currentState = Lifecycle.State.RESUMED
        monitors = runCatching { Monitors(ctx).also { it.start() } }.getOrNull()
        startVolumeWatch()
        edge = runCatching { EdgeHost(ctx, type).also { it.show() } }.getOrNull()
    }

    fun hide() {
        if (active === this) active = null
        val v = view ?: return
        runCatching { monitors?.stop() }; monitors = null
        stopVolumeWatch()
        runCatching { edge?.hide() }; edge = null
        runCatching { v.disposeComposition() }
        runCatching { wm.removeView(v) }
        view = null
        runCatching { lc.currentState = Lifecycle.State.DESTROYED }
        runCatching { vms.clear() }
    }
}

/** Optional: when enabled in Accessibility settings, the island is drawn above the status bar (battery/wifi icons). */
class IslandAccessibilityService : AccessibilityService() {
    companion object { @Volatile var connected = false }
    private var host: OverlayHost? = null
    private val h = android.os.Handler(android.os.Looper.getMainLooper())

    private fun build() {
        host?.hide(); host = null                               // never keep an old copy around
        host = OverlayHost(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY).also { it.show() }
    }

    /** Every 20 s: if the island window disappeared without us noticing, put it back. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!connected) return
            runCatching { if (host?.alive() != true) build() }
            h.postDelayed(this, 20_000L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.load(this)
        connected = true
        runCatching { stopService(Intent(this, IslandService::class.java)) }   // avoid a duplicate island
        runCatching { build() }
        h.removeCallbacks(watchdog); h.postDelayed(watchdog, 20_000L)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    /** Volume-up key presses (needs canRequestFilterKeyEvents in accessibility_config.xml). Never consumed. */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        GameMode.onKey(event)
        EdgeFx.onKey(this, event)
        return false
    }
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean {
        connected = false; h.removeCallbacksAndMessages(null); host?.hide(); host = null
        // accessibility was switched off -> keep the island alive with the normal overlay
        if (Prefs.enabled && Settings.canDrawOverlays(this))
            runCatching { startForegroundService(Intent(this, IslandService::class.java)) }
        return super.onUnbind(intent)
    }
    override fun onDestroy() { connected = false; h.removeCallbacksAndMessages(null); host?.hide(); host = null; super.onDestroy() }
}
