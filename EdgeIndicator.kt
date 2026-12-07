package com.islandx

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Side-button feedback like on iPhone: a pill hugging the screen edge, right next to the physical buttons.
 * It bulges when a button is pressed. Volume pill = fills with the volume level. Power pill = short flash.
 */
object EdgeFx {
    var enabled by mutableStateOf(true)
    /** Which edge the physical buttons are on (most phones: right). Read when the island window is created. */
    var rightSide = true
    /** Vertical position of each pill as a fraction of the screen height (0 = top, 1 = bottom). Tweak to match your phone. */
    var volY = 0.30f
    var powerY = 0.46f

    var volume by mutableFloatStateOf(0f)     // 0..1
    var volDir by mutableIntStateOf(0)        // +1 up, -1 down
    var volTick by mutableIntStateOf(0)       // changes on every press
    var powerTick by mutableIntStateOf(0)

    private val h = Handler(Looper.getMainLooper())

    /** Hardware key from the accessibility service (not consumed there). */
    fun onKey(ctx: Context, e: KeyEvent) {
        if (e.action != KeyEvent.ACTION_DOWN) return
        when (e.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> onVolume(ctx, 1, true)
            KeyEvent.KEYCODE_VOLUME_DOWN -> onVolume(ctx, -1, true)
            KeyEvent.KEYCODE_POWER -> powerPress()
        }
    }

    /** [estimate] = true when called BEFORE the system changed the volume (key event), false for the volume broadcast. */
    fun onVolume(ctx: Context, dir: Int, estimate: Boolean) {
        runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            volume = (if (estimate) (cur + dir).coerceIn(0, max) else cur) / max.toFloat()
            volDir = dir
            volTick++
            h.postDelayed({ volume = am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat() }, 90L)
        }
    }

    fun powerPress() { powerTick++ }
}

@Composable
fun EdgeIndicators() {
    if (!EdgeFx.enabled) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = if (EdgeFx.rightSide) Alignment.TopEnd else Alignment.TopStart
        EdgePill(
            tick = EdgeFx.volTick, yFrac = EdgeFx.volY, screenH = maxHeight, length = 150.dp,
            level = { EdgeFx.volume }, dir = { EdgeFx.volDir }, holdMs = 1600L,
            accent = Color.White, modifier = Modifier.align(side)
        )
        EdgePill(
            tick = EdgeFx.powerTick, yFrac = EdgeFx.powerY, screenH = maxHeight, length = 64.dp,
            level = { null }, dir = { 0 }, holdMs = 900L,
            accent = Color(0xFF64D2FF), modifier = Modifier.align(side)
        )
    }
}

@Composable
private fun EdgePill(
    tick: Int, yFrac: Float, screenH: Dp, length: Dp,
    level: () -> Float?, dir: () -> Int, holdMs: Long, accent: Color, modifier: Modifier
) {
    var visible by remember { mutableStateOf(false) }
    val bump = remember { Animatable(0f) }

    // Restarts on every press: bulge + keep visible a bit longer, then slide away.
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        visible = true
        launch { bump.snapTo(1f); bump.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 260f)) }
        delay(holdMs)
        visible = false
    }

    val slide = animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f), label = "slide")
    val lvl = animateFloatAsState(level() ?: 1f, spring(dampingRatio = 1f, stiffness = 500f), label = "level")
    val right = EdgeFx.rightSide

    Box(
        modifier
            .offset(y = screenH * yFrac - length / 2)
            .size(width = 40.dp, height = length)
            .graphicsLayer {
                val sign = if (right) 1f else -1f
                alpha = slide.value.coerceIn(0f, 1f)
                // slides in from the edge, nudges toward the screen on press, and moves a little in the press direction
                translationX = sign * (1f - slide.value) * 28.dp.toPx() - sign * bump.value * 3.dp.toPx()
                translationY = -dir() * bump.value * 6.dp.toPx()
            }
            .drawBehind {
                val b = bump.value
                val w = (7f + 6f * b).dp.toPx()
                val margin = 3.dp.toPx()
                val x = if (right) size.width - w - margin else margin
                val glowPad = 5.dp.toPx()
                // soft glow
                drawRoundRect(
                    accent.copy(alpha = 0.10f + 0.14f * b),
                    Offset(x - glowPad, -4.dp.toPx()), Size(w + glowPad * 2, size.height + 8.dp.toPx()),
                    CornerRadius((w + glowPad * 2) / 2f)
                )
                // dark track
                drawRoundRect(Color(0xB3000000), Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2f))
                // fill (volume level, or the whole pill for the power key)
                val l = lvl.value.coerceIn(0f, 1f)
                val fh = size.height * l
                if (fh > 0.5f) {
                    drawRoundRect(
                        accent, Offset(x, size.height - fh), Size(w, fh),
                        CornerRadius(minOf(w, fh) / 2f)
                    )
                }
            }
    )
}

/** The edge-feedback window: full height, narrow, never touchable. Created/removed together with the island window. */
class EdgeHost(private val ctx: Context, private val type: Int) :
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lc = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    private val vms = ViewModelStore()
    override val lifecycle: Lifecycle get() = lc
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = vms

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: ComposeView? = null
    private var rx: BroadcastReceiver? = null

    init { ssc.performRestore(null); lc.currentState = Lifecycle.State.CREATED }

    fun show() {
        if (view != null) return
        val wPx = (44 * ctx.resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            wPx, WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or (if (EdgeFx.rightSide) Gravity.END else Gravity.START)
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(this@EdgeHost)
            setViewTreeSavedStateRegistryOwner(this@EdgeHost)
            setViewTreeViewModelStoreOwner(this@EdgeHost)
            setContent { EdgeIndicators() }
        }
        try { wm.addView(v, lp) } catch (e: Throwable) { runCatching { v.disposeComposition() }; return }
        view = v
        lc.currentState = Lifecycle.State.RESUMED

        // Android does not give the power key to apps. The screen turning on is the closest signal (power pressed while off).
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_ON) EdgeFx.powerPress() }
        }
        runCatching {
            ContextCompat.registerReceiver(ctx, r, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
            rx = r
        }
    }

    fun hide() {
        rx?.let { runCatching { ctx.unregisterReceiver(it) } }; rx = null
        val v = view ?: return
        runCatching { v.disposeComposition() }
        runCatching { wm.removeView(v) }
        view = null
        runCatching { lc.currentState = Lifecycle.State.DESTROYED }
        runCatching { vms.clear() }
    }
}
