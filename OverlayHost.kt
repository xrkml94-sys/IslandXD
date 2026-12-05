package com.islandx

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.*
import androidx.savedstate.*

@Composable
fun IslandRoot() { if (Prefs.enabled) IslandUI() }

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

    init { ssc.performRestore(null); lc.currentState = Lifecycle.State.CREATED }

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
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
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
        view = v
        wm.addView(v, lp)
        lc.currentState = Lifecycle.State.RESUMED
        monitors = Monitors(ctx).also { it.start() }
    }

    fun hide() {
        if (active === this) active = null
        val v = view ?: return
        monitors?.stop(); monitors = null
        runCatching { wm.removeView(v) }
        view = null
        lc.currentState = Lifecycle.State.DESTROYED
        vms.clear()
    }
}

/** Optional: when enabled in Accessibility settings, the island is drawn above the status bar (battery/wifi icons). */
class IslandAccessibilityService : AccessibilityService() {
    companion object { @Volatile var connected = false }
    private var host: OverlayHost? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.load(this)
        connected = true
        host?.hide(); host = null                               // never keep an old copy around
        stopService(Intent(this, IslandService::class.java))   // avoid a duplicate island
        host = OverlayHost(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY).also { it.show() }
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean {
        connected = false; host?.hide(); host = null
        // accessibility was switched off -> keep the island alive with the normal overlay
        if (Prefs.enabled && Settings.canDrawOverlays(this))
            runCatching { startForegroundService(Intent(this, IslandService::class.java)) }
        return super.onUnbind(intent)
    }
    override fun onDestroy() { connected = false; host?.hide(); host = null; super.onDestroy() }
}
