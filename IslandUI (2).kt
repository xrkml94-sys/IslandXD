package com.islandx

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.net.Uri
import android.graphics.Bitmap
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private enum class Mode { Idle, Peek, Open }

/** lock: 0 = normal activity, 1 = padlock (phone locked), 2 = open padlock (just unlocked), 3 = Face ID scanning, 4 = Face ID success. */
private data class Slot(val act: Act, val icon: ImageVector, val text: String, val tint: Color? = null, val lock: Int = 0)

fun actIcon(a: Act): ImageVector = when (a) {
    Act.Calls -> Icons.Default.Call
    Act.Media -> Icons.Default.MusicNote
    Act.Progress -> Icons.Default.Sync
    Act.ScreenRec -> Icons.Default.Videocam
    Act.Timers -> Icons.Default.Timer
    Act.Notifs -> Icons.Default.Notifications
    Act.Flashlight -> Icons.Default.FlashlightOn
    Act.Charging -> Icons.Default.BatteryChargingFull
    Act.Alarms -> Icons.Default.Alarm
    Act.Fps -> Icons.Default.Speed
    Act.Ram -> Icons.Default.Memory
    Act.Steps -> Icons.Default.DirectionsWalk
    Act.Weather -> Icons.Default.WbSunny
    Act.Wifi -> Icons.Default.Wifi
    Act.Bluetooth -> Icons.Default.Bluetooth
    Act.ChargeAlert -> Icons.Default.Bolt
    Act.Ring -> Icons.Default.NotificationsActive
    Act.Airplane -> Icons.Default.AirplanemodeActive
    Act.Clipboard -> Icons.Default.ContentPaste
    else -> Icons.Default.Lock          // also covers the "Lock Screen Indicator" toggle if Prefs has one
}

private fun fmtTime(s: Long) = "%d:%02d".format(s / 60, s % 60)
private fun speed(b: Long) = if (b >= 1_000_000) "%.1f MB/s".format(b / 1_000_000.0) else "${b / 1000} KB/s"
private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
private fun wmo(c: Int) = when (c) {
    0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
    in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"
    in 80..82 -> "Showers"; in 95..99 -> "Thunderstorm"; else -> "Weather"
}

/** bounce 0..1 -> spring damping ratio */
fun damping(b: Float): Float = (1f - b.coerceIn(0f, 1f) * 0.9f).coerceIn(0.1f, 1f)
private fun <T> curve(b: Float, snap: Float) = spring<T>(damping(b), (snap * Prefs.animSpeed).coerceAtLeast(60f))

/** "Lock Screen Indicator" switch (System Alerts) when Prefs has it, otherwise always on. */
private fun lockIndicatorOn(): Boolean =
    Act.values().firstOrNull { it.key == "lock" }?.let { Prefs.isOn(it) } ?: true

private fun islandTypography(): Typography {
    val f = when (Prefs.font) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; 3 -> FontFamily.Cursive; else -> FontFamily.Default }
    val t = Typography()
    return t.copy(
        headlineMedium = t.headlineMedium.copy(fontFamily = f), headlineSmall = t.headlineSmall.copy(fontFamily = f),
        titleSmall = t.titleSmall.copy(fontFamily = f), labelLarge = t.labelLarge.copy(fontFamily = f),
        labelMedium = t.labelMedium.copy(fontFamily = f), labelSmall = t.labelSmall.copy(fontFamily = f),
        bodyMedium = t.bodyMedium.copy(fontFamily = f), bodySmall = t.bodySmall.copy(fontFamily = f))
}

/** Persistent activities that currently have something to show, in the user's priority order. */
private fun slots(now: Long, locked: Boolean, flash: Boolean, face: Int, secure: Boolean): List<Slot> {
    val out = ArrayList<Slot>()
    // lock screen: ONLY Face ID + padlock. Without a passcode there is nothing to lock, so just Face ID.
    if (lockIndicatorOn()) {
        val faceScan = Slot(Act.Notifs, Icons.Default.Face, "", Color.White, lock = 3)
        val faceOk = Slot(Act.Notifs, Icons.Default.Face, "", Color(0xFF30D158), lock = 4)
        val padlock = Slot(Act.Notifs, Icons.Default.Lock, "", Color.White, lock = 1)
        val padlockOpen = Slot(Act.Notifs, Icons.Default.LockOpen, "", Color(0xFF30D158), lock = 2)
        when {
            face == 1 -> { out.add(faceScan); if (secure) out.add(padlock) }          // scanning: Face ID + closed padlock
            face == 2 -> { out.add(faceOk); if (secure) out.add(padlockOpen) }        // success: Face ID + padlock opens
            locked -> out.add(if (secure) padlock else faceScan)                      // locked: padlock (no passcode: Face ID only)
            flash -> out.add(padlockOpen)                                             // just unlocked without Face ID
        }
    }
    // on the lock screen nothing else is shown (with the Lock Screen Indicator switched off the old behaviour stays)
    if (lockIndicatorOn() && (locked || face != 0)) return out
    if (locked && Prefs.hideLock) return out
    for (a in Prefs.ordered()) {
        if (!Prefs.isOn(a)) continue
        val ic = actIcon(a)
        when (a) {
            Act.Calls -> IslandBus.inCall?.let { t -> out.add(Slot(a, ic, fmtTime((now - t) / 1000), Color(0xFF30D158))) }
            Act.Media -> IslandBus.media?.let { m -> if (!Prefs.dismissOnPause || m.playing) out.add(Slot(a, ic, "")) }
            Act.Timers -> IslandBus.timer?.let { t ->
                out.add(Slot(a, ic, fmtTime((t.totalSec - (now - t.startedAt) / 1000).coerceAtLeast(0))))
            }
            Act.Progress -> IslandBus.progress?.let { p ->
                out.add(Slot(a, ic, if (p.max > 0) "${p.value * 100 / p.max}%" else "Live"))
            }
            Act.ScreenRec -> if (IslandBus.rec || IslandBus.recApi) out.add(Slot(a, ic, "REC", Color(0xFFFF453A)))
            Act.Flashlight -> if (IslandBus.torch) out.add(Slot(a, ic, "On", Color(0xFFFFD740)))
            Act.Charging -> IslandBus.charge?.takeIf { it.plugged }?.let { out.add(Slot(a, ic, "${it.level}%", Color(0xFF30D158))) }
            Act.Alarms -> IslandBus.alarmAt?.takeIf { it - now in 0..86_400_000L }?.let { out.add(Slot(a, ic, clock(it))) }
            Act.Fps -> out.add(Slot(a, ic, "${IslandBus.fps} fps"))
            Act.Ram -> out.add(Slot(a, ic, "${IslandBus.ramPct}%"))
            Act.Steps -> out.add(Slot(a, ic, "${IslandBus.steps}"))
            Act.Weather -> IslandBus.weather?.let { out.add(Slot(a, ic, "${it.temp}°")) }
            Act.Wifi -> out.add(Slot(a, ic, speed(IslandBus.down)))
            else -> {}
        }
    }
    return out
}

@Composable
fun IslandUI() {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (!Prefs.showLandscape && landscape) return
    // hidden on the lock screen only when the padlock indicator is switched off too
    if (Prefs.hideLock && IslandBus.locked && !lockIndicatorOn()) return
    MaterialTheme(colorScheme = darkColorScheme(), typography = islandTypography()) { IslandContent() }
}

@Composable
private fun IslandContent() {
    val ctx = LocalContext.current
    val lockedNow = IslandBus.locked
    val ev = if (Prefs.hideLock && lockedNow) null else IslandBus.event
    var open by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf(false) }
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var swap by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    var unlockFlash by remember { mutableStateOf(false) }
    var wasLocked by remember { mutableStateOf(lockedNow) }
    var face by remember { mutableIntStateOf(0) }       // 0 none, 1 scanning, 2 success
    var scanSeq by remember { mutableIntStateOf(0) }    // +1 every time the screen turns on while locked
    val last = remember { arrayOfNulls<IslandEvent>(1) }   // keeps the content on screen while the peek fades out
    if (ev != null) last[0] = ev

    // phone just unlocked -> open padlock for a short moment
    LaunchedEffect(lockedNow) {
        val was = wasLocked
        wasLocked = lockedNow
        if (was && !lockedNow) {
            if (face == 1) { face = 2; buzz(ctx); delay(1500); face = 0 }          // unlocked while "scanning" -> Face ID success
            else { unlockFlash = true; delay(1800); unlockFlash = false }
        } else if (lockedNow) { unlockFlash = false; if (face == 2) face = 0 }
    }
    // screen turned on while locked -> Face ID style scanning; gives up quietly after 3.5 s
    LaunchedEffect(scanSeq) {
        if (scanSeq > 0 && IslandBus.locked && lockIndicatorOn()) {
            face = 1
            delay(3500)
            if (face == 1) face = 0
        }
    }
    // react to screen on / off / unlock instantly (the 1 s poll in Monitors still runs as a backup)
    DisposableEffect(ctx) {
        val kg = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { IslandBus.locked = kg?.isKeyguardLocked ?: false }
                if (i.action == Intent.ACTION_SCREEN_ON && IslandBus.locked) scanSeq++
                if (i.action == Intent.ACTION_SCREEN_OFF) face = 0
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching { ContextCompat.registerReceiver(ctx, rx, f, ContextCompat.RECEIVER_EXPORTED) }
        onDispose { runCatching { ctx.unregisterReceiver(rx) } }
    }

    LaunchedEffect(ev) {
        if (ev == null) {
            peek = false
        } else {
            peek = true; buzz(ctx)
            if (Prefs.autoDismiss || ev !is IslandEvent.Notif) {
                delay(if (ev is IslandEvent.Call) 30_000L else (Prefs.peekSec * 1000).toLong())
                peek = false; IslandBus.event = null
            }
        }
    }
    LaunchedEffect(open) { if (open) { delay((Prefs.expandSec * 1000).toLong()); open = false } }

    LaunchedEffect(Unit) {
        while (true) {
            tick = System.currentTimeMillis()
            IslandBus.timer?.let { t ->
                if (tick - t.startedAt >= t.totalSec * 1000L) {
                    IslandBus.timer = null
                    IslandBus.post(IslandEvent.Notif("Timer", "Timer finished", "", "", null), true)
                }
            }
            delay(if (IslandBus.media?.playing == true || IslandBus.timer != null || IslandBus.inCall != null || open) 500L else 1500L)
        }
    }
    if (Prefs.isOn(Act.Fps)) LaunchedEffect(Unit) {
        var n = 0
        var t0 = System.nanoTime()
        while (true) {
            withFrameNanos { }
            n++
            val t = System.nanoTime()
            if (t - t0 >= 1_000_000_000L) { IslandBus.fps = n; n = 0; t0 = t }
        }
    }

    // a padlock only makes sense when a passcode / pattern / PIN is set
    val secure = remember(lockedNow) { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure ?: true }
    val raw = slots(tick, lockedNow, unlockFlash, face, secure)
    val list = if (raw.size > 1) { val k = swap % raw.size; raw.drop(k) + raw.take(k) } else raw
    val le = last[0]
    val mode = when { peek -> Mode.Peek; open -> Mode.Open; else -> Mode.Idle }
    val hidden = !Prefs.alwaysPill && mode == Mode.Idle && list.isEmpty()
    val lines = Prefs.maxLines.toInt().coerceIn(1, 6)
    val faceBig = face != 0 && mode == Mode.Idle && lockIndicatorOn()
    // two activities on the idle island -> drawn as two separate bubbles (the big pill background fades out)
    val lockPair = list.size > 1 && list.all { it.lock != 0 }          // Face ID + padlock are always two bubbles
    val split = mode == Mode.Idle && ((Prefs.dual && Prefs.splitBubbles) || lockPair) && list.size > 1

    val tw: Dp = if (hidden) 0.dp else when (mode) {
        Mode.Open -> Prefs.expW.dp
        Mode.Peek -> when {
            le is IslandEvent.Call -> 340.dp
            le is IslandEvent.Notif && le.picture != null -> 320.dp
            else -> 300.dp
        }
        Mode.Idle -> if (list.isNotEmpty()) (Prefs.width + 40 + (if (faceBig) 24 else 0)).dp else Prefs.width.dp
    }
    val th: Dp = if (hidden) 0.dp else when (mode) {
        Mode.Open -> Prefs.expH.dp
        Mode.Peek -> when {
            le is IslandEvent.Call -> 116.dp
            le is IslandEvent.Notif && le.picture != null -> (210 + (if (le.actions.isNotEmpty()) 40 else 0)).dp
            le is IslandEvent.Notif -> (60 + (lines - 1) * 15 + (if (le.actions.isNotEmpty()) 40 else 0)).dp
            else -> 60.dp
        }
        Mode.Idle -> Prefs.height.dp + (if (faceBig) 14.dp else 0.dp)
    }

    val spec = when {
        mode == Mode.Peek || hidden -> curve<Dp>(Prefs.apBounce, Prefs.apSnap)
        mode == Mode.Idle && list.size > 1 -> curve<Dp>(Prefs.spBounce, Prefs.spSnap)
        else -> curve<Dp>(Prefs.exBounce, Prefs.exSnap)
    }
    // Smoothness: the animated size / corner / glow are kept as State objects and only read in the layout and draw
    // phases, so the island is NOT recomposed on every animation frame (that was what made it stutter).
    // The pill starts moving only after the window has been enlarged (aw/ah), see the LaunchedEffect below.
    var aw by remember { mutableStateOf(tw) }
    var ah by remember { mutableStateOf(th) }
    val wS = animateDpAsState(aw, spec, label = "w")
    val hS = animateDpAsState(ah, spec, label = "h")
    val rS = animateDpAsState(if (mode == Mode.Idle) Prefs.corner.dp else 32.dp, spec, label = "r")
    val glowS = animateFloatAsState(if (Prefs.glow && mode != Mode.Idle && Prefs.design != 0) 14f else 0f, label = "g")
    val vis by animateFloatAsState(if (hidden) 0f else 1f, label = "v")
    // the big pill is replaced at once by the cell drawing (SplitCells), which starts as the very same pill and divides
    val pillBg by animateFloatAsState(if (split) 0f else 1f, if (split) snap<Float>() else tween<Float>(160), label = "pillBg")
    val splitP = animateFloatAsState(if (split) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 170f), label = "splitP")
    val pressX by animateFloatAsState(if (pressed && Prefs.liquid) 1.05f else 1f, spring(0.45f, 500f), label = "px")
    val pressY by animateFloatAsState(if (pressed && Prefs.liquid) 0.93f else 1f, spring(0.45f, 500f), label = "py")
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(mode) { if (Prefs.bubble) { pulse.snapTo(1.06f); pulse.animateTo(1f, spring(0.4f, 320f)) } }
    val trackKey = IslandBus.media?.let { it.title + "\u0001" + it.artist }
    LaunchedEffect(trackKey) { if (trackKey != null && Prefs.bubble) { pulse.snapTo(1.045f); pulse.animateTo(1f, spring(0.35f, 300f)) } }

    // The window only changes size when growing (instantly) or after the shrink animation has settled,
    // so Android never has to re-layout the window on every animation frame -> much smoother.
    var outerW by remember { mutableStateOf(tw) }
    var outerH by remember { mutableStateOf(th) }
    LaunchedEffect(tw, th) {
        val grows = tw > outerW || th > outerH
        outerW = maxOf(outerW, tw); outerH = maxOf(outerH, th)     // 1. enlarge the window first
        if (grows) delay(45)                                      // 2. give Android a few frames to resize it (no black flash)
        aw = tw; ah = th                                          // 3. now animate the pill
        // 4. shrink the window only after the animation has really settled (a fixed delay cut off slow springs)
        snapshotFlow { abs(wS.value.value - tw.value) < 0.6f && abs(hS.value.value - th.value) < 0.6f }.first { it }
        delay(90)
        outerW = tw; outerH = th
    }

    val accent = Color(Prefs.accent)
    val shelf = Prefs.islandStyle == 1
    val shape: Shape = remember(shelf, rS) { PillShape(rS, shelf) }     // only used for the border; clip/shadow are in graphicsLayer below
    val design = Prefs.design
    val modeNow by rememberUpdatedState(mode)
    // lock screen (and Face ID scanning): the island can only be looked at, not used
    val onLockScreen = lockedNow || face != 0
    val lockedUi by rememberUpdatedState(onLockScreen)
    LaunchedEffect(onLockScreen) { if (onLockScreen) { open = false } }

    Box(Modifier.padding(top = if (shelf) 0.dp else Prefs.topOffset.dp).size(outerW + 40.dp, outerH + 24.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = pulse.value * pressX; scaleY = pulse.value * pressY
                    alpha = vis; transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .layout { m, c ->
                    val ww = wS.value.roundToPx().coerceIn(0, c.maxWidth)
                    val hh = hS.value.roundToPx().coerceIn(0, c.maxHeight)
                    val pl = m.measure(Constraints.fixed(ww, hh))
                    layout(ww, hh) { pl.place(0, 0) }
                }
                .graphicsLayer {
                    val rr = rS.value
                    this.shape = if (shelf) RoundedCornerShape(0.dp, 0.dp, rr, rr) else RoundedCornerShape(rr)
                    clip = true
                    shadowElevation = glowS.value.dp.toPx()
                    ambientShadowColor = accent; spotShadowColor = accent
                }
                .then(when (design) {
                    2 -> Modifier.background(Brush.verticalGradient(listOf(Color(0xE61F1F2B).copy(alpha = 0.90f * pillBg), Color(0xCC111118).copy(alpha = 0.80f * pillBg))))
                    else -> Modifier.background(Color(Prefs.color).copy(alpha = Prefs.bgAlpha * pillBg))
                })
                .then(when {
                    pillBg < 0.02f -> Modifier
                    design == 2 -> Modifier.border(1.dp, Color.White.copy(alpha = .28f * pillBg), shape)
                    Prefs.outline -> Modifier.border(1.dp, accent.copy(alpha = .6f * pillBg), shape)
                    else -> Modifier
                })
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { if (!lockedUi) { pressed = true; tryAwaitRelease(); pressed = false } },
                        onTap = {
                            if (!lockedUi) {
                                val e = last[0]
                                if (peek && e != null) { launchIntent(ctx, e); peek = false; IslandBus.event = null }
                                else open = !open
                                buzz(ctx)
                            }
                        })
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, d ->
                        if (lockedUi) return@detectVerticalDragGestures
                        if (d < -8) { open = false; peek = false; IslandBus.event = null } else if (d > 8) open = true
                    }
                }
                .pointerInput(Unit) {
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { acc = 0f },
                        onDragEnd = { if (!lockedUi && Prefs.swipeSwap && abs(acc) > 40f && modeNow == Mode.Idle) { swap++; buzz(ctx) } }
                    ) { _, d -> acc += d }
                }
        ) {
            AnimatedContent(mode, transitionSpec = {
                (fadeIn(tween(240, 70)) + scaleIn(spring(0.78f, 380f), initialScale = 0.86f, transformOrigin = TransformOrigin(0.5f, 0f))) togetherWith
                    (fadeOut(tween(110)) + scaleOut(tween(180), targetScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 0f)))
            }, label = "c") { m ->
                when (m) {
                    Mode.Idle -> Idle(list, splitP, swap)
                    Mode.Peek -> Peek(last[0])
                    Mode.Open -> Expanded(list, tick) { open = false }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- idle pill

@Composable private fun Idle(slots: List<Slot>, splitP: State<Float>, swapKey: Int) {
    // only the padlock: show it centred
    if (slots.size == 1 && slots[0].lock != 0) {
        val l = slots[0].lock
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AnimatedContent(l >= 3, transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(spring(0.55f, 520f), initialScale = 0.5f)) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.6f))
            }, label = "lk") { isFace ->
                if (isFace) FaceIdGlyph(l == 4, Modifier.size(28.dp)) else LockGlyph(Modifier.size(18.dp))
            }
        }
        return
    }
    // two activities: the pill divides like a cell into two separate bubbles
    if (((Prefs.dual && Prefs.splitBubbles) || slots.all { it.lock != 0 }) && slots.size > 1) {
        SplitCells(slots[0], slots[1], splitP, swapKey)
        return
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        val a = slots.firstOrNull()
        if (a != null) AnimatedContent(a,
            contentKey = { if (it.lock >= 3) "face" else if (it.lock != 0) "lock" else it.act.name },
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(spring(0.55f, 520f), initialScale = 0.5f)) togetherWith
                    (fadeOut(tween(100)) + scaleOut(targetScale = 0.6f))
            }, label = "ic") { SlotIcon(it) }
        else Spacer(Modifier.width(1.dp))
        val b = if (Prefs.dual) slots.getOrNull(1) else null
        when {
            b != null -> SlotTail(b)
            a != null && a.act == Act.Media && Prefs.albumEq -> EqBars(IslandBus.media?.playing == true)
            a != null && a.text.isNotEmpty() -> SlotText(a)
        }
    }
}

/**
 * Cell division: starts as the normal pill (p = 0), pinches in the middle (the neck thins out and snaps),
 * and the two halves spring apart with a little overshoot (p = 1). Body, neck and outline are ONE path,
 * so translucent colours never double up where the shapes overlap.
 */
@Composable private fun SplitCells(a: Slot, b: Slot, p: State<Float>, swapKey: Int) {
    val shelf = Prefs.islandStyle == 1
    val maxGap = (Prefs.width * 0.25f).coerceIn(20f, 60f)

    // Switching activities = two water drops colliding: the cells rush together (neck forms), merge into one drop,
    // the contents change places while merged, then the drop splits again with a wobble.
    val hit = remember { Animatable(0f) }     // 0 = apart, 1 = merged
    val kick = remember { Animatable(0f) }    // squash right after the impact
    var hold by remember { mutableStateOf(false) }
    var shownA by remember { mutableStateOf(a) }
    var shownB by remember { mutableStateOf(b) }
    val curA by rememberUpdatedState(a)
    val curB by rememberUpdatedState(b)
    val startKey = remember { swapKey }
    LaunchedEffect(swapKey) {
        if (swapKey == startKey) return@LaunchedEffect
        hold = true
        hit.animateTo(1f, tween(190, easing = FastOutLinearInEasing))   // attracted: speeds up into the collision
        shownA = curA; shownB = curB                                    // swap while they are one drop
        hold = false
        kick.snapTo(1f)
        launch { kick.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 260f)) }
        hit.animateTo(0f, spring(dampingRatio = 0.42f, stiffness = 190f))
    }
    LaunchedEffect(a, b) { if (!hold) { shownA = a; shownB = b } }

    val e = p.value.coerceAtLeast(0f) * (1f - hit.value.coerceIn(0f, 1f))    // how far apart the cells are
    val fade = (e / 0.35f).coerceIn(0f, 1f)
    Row(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleY = 1f - 0.12f * kick.value }
            .drawBehind {
                val w = size.width; val h = size.height
                val g = maxGap.dp.toPx() * e
                val bw = ((w - g) / 2f).coerceAtLeast(1f)
                val rad = (if (shelf) Prefs.corner.dp.toPx().coerceAtMost(h / 2f) else h / 2f).coerceAtMost(bw / 2f)
                val cr = CornerRadius(rad)
                val top = if (shelf) CornerRadius.Zero else cr
                fun cell(l: Float, r: Float) = RoundRect(l, 0f, r, h, top, top, cr, cr)
                var u = Path.combine(
                    PathOperation.Union,
                    Path().apply { addRoundRect(cell(0f, bw)) },
                    Path().apply { addRoundRect(cell(w - bw, w)) }
                )
                // the neck between the cells: full height when together, thins out and disappears around e = 0.6
                val t = (e / 0.6f).coerceIn(0f, 1f)
                val neck = 1f - t * t * (3f - 2f * t)
                if (neck > 0.02f) {
                    val nh = h * neck
                    val ny = if (shelf) 0f else (h - nh) / 2f
                    u = Path.combine(
                        PathOperation.Union, u,
                        Path().apply { addRoundRect(RoundRect(bw * 0.5f, ny, w - bw * 0.5f, ny + nh, CornerRadius(nh / 2f))) }
                    )
                }
                if (Prefs.design == 2)
                    drawPath(u, Brush.verticalGradient(listOf(Color(0xE61F1F2B), Color(0xCC111118)), 0f, h))
                else
                    drawPath(u, Color(Prefs.color).copy(alpha = Prefs.bgAlpha))
                if (Prefs.design == 2) drawPath(u, Color.White.copy(alpha = .28f), style = Stroke(1.dp.toPx()))
                else if (Prefs.outline) drawPath(u, Color(Prefs.accent).copy(alpha = .6f), style = Stroke(1.dp.toPx()))
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f).fillMaxHeight().graphicsLayer { this.alpha = fade }, contentAlignment = Alignment.Center) { SplitCellContent(shownA) }
        Spacer(Modifier.width((maxGap * e).dp))
        Box(Modifier.weight(1f).fillMaxHeight().graphicsLayer { this.alpha = fade }, contentAlignment = Alignment.Center) { SplitCellContent(shownB) }
    }
}

@Composable private fun SplitCellContent(s: Slot) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        SlotIcon(s)
        if (s.lock == 0 && (s.act == Act.Media || s.text.isNotEmpty())) { Spacer(Modifier.width(6.dp)); SlotTail(s) }
    }
}

/** Text of an activity; clock-like values roll up/down when they change. */
@Composable private fun SlotText(s: Slot) {
    val style = MaterialTheme.typography.labelSmall
    val c = s.tint ?: Color(Prefs.accent)
    if (s.act == Act.Timers || s.act == Act.Calls || s.act == Act.Alarms)
        AnimatedContent(s.text, transitionSpec = {
            (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(180))) togetherWith
                (slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
        }, label = "txt") { t -> Text(t, color = c, maxLines = 1, style = style) }
    else Text(s.text, color = c, maxLines = 1, style = style)
}

/** Face ID style glyph: corner brackets + face + sweeping scan line; becomes a green check ring on success. */
@Composable private fun FaceIdGlyph(success: Boolean, mod: Modifier) {
    val inf = rememberInfiniteTransition(label = "scan")
    val sweep by inf.animateFloat(0.2f, 0.8f,
        infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sweep")
    val ok by animateFloatAsState(if (success) 1f else 0f, tween(480, easing = FastOutSlowInEasing), label = "ok")
    val pop by animateFloatAsState(if (success) 1f else 0.92f, spring(0.4f, 420f), label = "pop")
    val scanColor = Color(0xFF64D2FF)
    val green = Color(0xFF30D158)
    Canvas(mod.graphicsLayer { scaleX = pop; scaleY = pop }) {
        val s = size.minDimension
        val sw = s * 0.075f
        val round = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val a = 1f - ok
        if (a > 0.01f) {
            val len = s * 0.30f
            val r = s * 0.17f
            val frame = Path().apply {
                moveTo(0f, len); lineTo(0f, r); arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false); lineTo(len, 0f)
                moveTo(s - len, 0f); lineTo(s - r, 0f); arcTo(Rect(s - 2 * r, 0f, s, 2 * r), 270f, 90f, false); lineTo(s, len)
                moveTo(s, s - len); lineTo(s, s - r); arcTo(Rect(s - 2 * r, s - 2 * r, s, s), 0f, 90f, false); lineTo(s - len, s)
                moveTo(len, s); lineTo(r, s); arcTo(Rect(0f, s - 2 * r, 2 * r, s), 90f, 90f, false); lineTo(0f, s - len)
            }
            val white = Color.White.copy(alpha = a)
            drawPath(frame, white, style = round)
            drawLine(white, Offset(s * .36f, s * .34f), Offset(s * .36f, s * .46f), sw, StrokeCap.Round)
            drawLine(white, Offset(s * .64f, s * .34f), Offset(s * .64f, s * .46f), sw, StrokeCap.Round)
            val nose = Path().apply { moveTo(s * .5f, s * .38f); lineTo(s * .5f, s * .56f); lineTo(s * .44f, s * .58f) }
            drawPath(nose, white, style = round)
            drawArc(white, 25f, 130f, false, Offset(s * .34f, s * .5f), Size(s * .32f, s * .24f), style = round)
            val y = s * sweep
            drawLine(scanColor.copy(alpha = a), Offset(s * .12f, y), Offset(s * .88f, y), sw * 0.8f, StrokeCap.Round)
        }
        if (ok > 0.01f) {
            drawCircle(green.copy(alpha = ok), radius = s * 0.46f * ok, style = Stroke(sw))
            val check = Path().apply { moveTo(s * .28f, s * .52f); lineTo(s * .44f, s * .67f); lineTo(s * .73f, s * .35f) }
            val pm = PathMeasure()
            pm.setPath(check, false)
            val seg = Path()
            pm.getSegment(0f, pm.length * ok, seg, true)
            drawPath(seg, green, style = round)
        }
    }
}

/** Padlock that pops into an open green padlock when the phone is unlocked. */
@Composable private fun LockGlyph(mod: Modifier) {
    val open = !IslandBus.locked
    AnimatedContent(open, mod,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(spring(0.45f, 500f), initialScale = 0.4f)) togetherWith
                (fadeOut(tween(110)) + scaleOut(targetScale = 0.4f))
        }, label = "lock") { o ->
        Icon(if (o) Icons.Default.LockOpen else Icons.Default.Lock, null, Modifier.fillMaxSize(),
            tint = if (o) Color(0xFF30D158) else Color.White)
    }
}

@Composable private fun SlotIcon(s: Slot) {
    val art = IslandBus.media?.art
    if (s.lock >= 3) FaceIdGlyph(s.lock == 4, Modifier.size(18.dp))
    else if (s.lock != 0) LockGlyph(Modifier.size(16.dp))
    else if (s.act == Act.Media && art != null)
        Crossfade(art, animationSpec = tween(420), label = "art") { b ->
            Image(b.asImageBitmap(), null, Modifier.size(22.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        }
    else Icon(s.icon, null, Modifier.size(16.dp), tint = s.tint ?: Color(Prefs.accent))
}

@Composable private fun SlotTail(s: Slot) {
    if (s.act == Act.Media) EqBars(IslandBus.media?.playing == true)
    else if (s.text.isNotEmpty()) SlotText(s)
    else Icon(s.icon, null, Modifier.size(16.dp), tint = s.tint ?: Color(Prefs.accent))
}

@Composable
fun EqBars(active: Boolean) {
    val inf = rememberInfiniteTransition(label = "eq")
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(4) { i ->
            val hgt by inf.animateFloat(4f, 16f,
                infiniteRepeatable(tween(400 + i * 130, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b$i")
            Box(Modifier.width(3.dp).height(if (active) hgt.dp else 4.dp).clip(CircleShape).background(Color(Prefs.accent)))
        }
    }
}

// ---------------------------------------------------------------- peek (alerts)

@Composable private fun Peek(ev: IslandEvent?) {
    when (ev) {
        is IslandEvent.Call -> CallPeek(ev)
        is IslandEvent.Notif -> NotifPeek(ev)
        else -> SimplePeek(ev)
    }
}

@Composable private fun SimplePeek(ev: IslandEvent?) {
    val (icon, a, b) = when (ev) {
        is IslandEvent.Charging -> Triple(Icons.Default.BatteryChargingFull,
            if (!ev.plugged) "Unplugged"
            else (if (ev.watts >= 18f) "Fast charging" else "Charging") + (if (ev.watts >= 1f) " • %.1f W".format(ev.watts) else ""),
            "${ev.level}%")
        is IslandEvent.Bluetooth -> Triple(Icons.Default.Bluetooth, ev.name,
            if (!ev.connected) "Disconnected" else if (ev.battery >= 0) "Connected • ${ev.battery}%" else "Connected")
        is IslandEvent.Ring -> when (ev.mode) {
            0 -> Triple(Icons.Default.VolumeOff, "Silent", "Ring mode")
            1 -> Triple(Icons.Default.Vibration, "Vibrate", "Ring mode")
            else -> Triple(Icons.Default.NotificationsActive, "Ring", "Ring mode")
        }
        is IslandEvent.Airplane -> Triple(Icons.Default.AirplanemodeActive, "Airplane mode", if (ev.on) "On" else "Off")
        is IslandEvent.Clip -> Triple(Icons.Default.ContentPaste, "Copied", ev.text)
        else -> Triple(Icons.Default.Info, "", "")
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color(Prefs.accent)); Spacer(Modifier.width(12.dp))
        Column {
            Text(a, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            if (b.isNotBlank()) Text(b, color = Color.White.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable private fun Avatar(av: Bitmap?, app: Bitmap?) {
    Box(Modifier.size(40.dp)) {
        if (av != null) Image(av.asImageBitmap(), null, Modifier.size(40.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        else if (app != null) Image(app.asImageBitmap(), null, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
        else Icon(Icons.Default.Notifications, null, Modifier.size(28.dp).align(Alignment.Center), tint = Color(Prefs.accent))
        if (av != null && app != null)
            Image(app.asImageBitmap(), null, Modifier.size(18.dp).align(Alignment.BottomEnd).clip(CircleShape))
    }
}

@Composable private fun NotifPeek(ev: IslandEvent.Notif) {
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(ev.avatar, ev.appIcon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ev.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                val body = ev.text.ifBlank { ev.app }
                if (body.isNotBlank())
                    Text(body, color = Color.White.copy(alpha = .7f), maxLines = Prefs.maxLines.toInt().coerceIn(1, 6),
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            }
        }
        val pic = ev.picture
        if (pic != null)
            Image(pic.asImageBitmap(), null, Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
        if (ev.actions.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ev.actions.forEach { (t, pi) ->
                FilledTonalButton({ runCatching { pi.send() }; IslandBus.event = null }, Modifier.weight(1f).height(32.dp),
                    contentPadding = PaddingValues(0.dp)) { Text(t, maxLines = 1, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable private fun CallPeek(ev: IslandEvent.Call) {
    val red = Regex("decline|reject|hang|dismiss|end|ปฏิเสธ|วาง|ตัด", RegexOption.IGNORE_CASE)
    val buttons: List<Pair<String, () -> Unit>> =
        if (ev.answer != null || ev.decline != null)
            listOfNotNull(ev.decline?.let { "Decline" to it }, ev.answer?.let { "Answer" to it })
        else ev.actions.map { (t, pi) -> t to { runCatching { pi.send() }; Unit } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (ev.avatar != null) Image(ev.avatar.asImageBitmap(), null, Modifier.size(36.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            else Icon(Icons.Default.Call, null, Modifier.size(28.dp), tint = Color(0xFF30D158))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(ev.who, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Text("Incoming call", color = Color.White.copy(alpha = .65f), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (buttons.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEach { (t, go) ->
                Button({ go(); IslandBus.event = null }, Modifier.weight(1f).height(36.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (red.containsMatchIn(t)) Color(0xFFFF453A) else Color(0xFF30D158)),
                    contentPadding = PaddingValues(0.dp)) {
                    Text(t, maxLines = 1, color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- expanded (pager of cards)

@Composable private fun Expanded(slots: List<Slot>, now: Long, onClose: () -> Unit) {
    val timerStart = Prefs.isOn(Act.Timers) && IslandBus.timer == null
    val hist = Prefs.notifHistory && IslandBus.history.isNotEmpty()     // notification stack is the first page
    val h = if (hist) 1 else 0
    val n = slots.size + h + if (timerStart) 1 else 0
    if (n == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing active", color = Color.White.copy(alpha = .6f)) }
        return
    }
    val pager = rememberPagerState { n }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            if (hist && i == 0) NotifStack(onClose)
            else if (i - h < slots.size) SlotCard(slots[i - h], now) else TimerStart()
        }
        if (n > 1) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(n) { i ->
                val sel = pager.currentPage == i
                val dw by animateDpAsState(if (sel) 14.dp else 5.dp, spring(0.6f, 500f), label = "dw$i")
                val dc by animateColorAsState(if (sel) Color(Prefs.accent) else Color.White.copy(alpha = .25f), tween(200), label = "dc$i")
                Box(Modifier.size(dw, 5.dp).clip(CircleShape).background(dc))
            }
        }
    }
}

/** Rounded pill whose corner radius is read from an animation State (so a changing radius only redraws). */
private class PillShape(private val r: State<Dp>, private val shelf: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rad = with(density) { r.value.toPx() }.coerceIn(0f, minOf(size.width, size.height) / 2f)
        val c = CornerRadius(rad)
        val top = if (shelf) CornerRadius.Zero else c
        return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, top, top, c, c))
    }
}

// ---------------------------------------------------------------- notification history (stack)

private fun ago(t: Long): String {
    val m = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
    return when { m < 1 -> "now"; m < 60 -> "${m}m"; m < 1440 -> "${m / 60}h"; else -> "${m / 1440}d" }
}

/** First page of the expanded island: recent notifications as a stack; tap the stack to open the full list. */
@Composable private fun NotifStack(onClose: () -> Unit) {
    val items = IslandBus.history
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Notifications, null, Modifier.size(14.dp), tint = Color(Prefs.accent))
            Spacer(Modifier.width(6.dp))
            Text("Notifications", color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.clip(CircleShape).background(Color(Prefs.accent)).padding(horizontal = 6.dp)) {
                Text("${items.size}", color = Color.Black, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.weight(1f))
            if (expanded) Text("Stack", color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(CircleShape).clickable { expanded = false }.padding(horizontal = 8.dp, vertical = 2.dp))
            Text("Clear", color = Color(Prefs.accent), style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(CircleShape).clickable { IslandBus.history.clear() }.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        AnimatedContent(expanded, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
            (fadeIn(tween(200, 60)) + scaleIn(spring(0.8f, 400f), initialScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 0f))) togetherWith
                (fadeOut(tween(120)) + scaleOut(tween(150), targetScale = 0.96f, transformOrigin = TransformOrigin(0.5f, 0f)))
        }, label = "ns") { ex ->
            if (ex) NotifList(items, onClose) else NotifStackCards(items) { expanded = true }
        }
    }
}

/** The collapsed stack: newest card in front, up to two more peeking out behind it. */
@Composable private fun NotifStackCards(items: List<IslandEvent.Notif>, onOpen: () -> Unit) {
    val shown = items.take(3)
    Box(Modifier.fillMaxSize().padding(top = 6.dp)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpen() }) {
        for (i in shown.indices.reversed()) {          // back cards first, so the newest ends up on top
            val n = shown[i]
            key(n.id) {
                val dy by animateDpAsState((i * 8).dp, spring(0.72f, 320f), label = "dy")
                val sc by animateFloatAsState(1f - 0.05f * i, spring(0.72f, 320f), label = "sc")
                val al by animateFloatAsState(1f - 0.28f * i, tween(220), label = "al")
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(58.dp).offset(y = dy)
                        .graphicsLayer { scaleX = sc; scaleY = sc; alpha = al; transformOrigin = TransformOrigin(0.5f, 0f) }
                        .clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = if (i == 0) .13f else .09f))
                ) { if (i == 0) NotifCardContent(n, Modifier.fillMaxSize().padding(horizontal = 10.dp)) }
            }
        }
    }
}

@Composable private fun NotifCardContent(n: IslandEvent.Notif, mod: Modifier, trailing: @Composable () -> Unit = {}) {
    Row(mod, verticalAlignment = Alignment.CenterVertically) {
        Avatar(n.avatar, n.appIcon)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            val body = n.text.ifBlank { n.app }
            if (body.isNotBlank())
                Text(body, color = Color.White.copy(alpha = .7f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.width(6.dp))
        Text(ago(n.time), color = Color.White.copy(alpha = .5f), style = MaterialTheme.typography.labelSmall)
        trailing()
    }
}

/** Full list: scroll through the history, tap a card to open the notification, X to remove it. */
@Composable private fun NotifList(items: List<IslandEvent.Notif>, onClose: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items, key = { it.id }) { n ->
            NotifCardContent(
                n,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .12f))
                    .clickable {
                        runCatching { n.intent?.send() }
                        IslandBus.history.remove(n)
                        onClose()
                    }
                    .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            ) {
                Box(Modifier.size(28.dp).clip(CircleShape).clickable { IslandBus.history.remove(n) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Close, null, Modifier.size(14.dp), tint = Color.White.copy(alpha = .6f))
                }
            }
        }
    }
}

@Composable private fun SlotCard(s: Slot, now: Long) {
    if (s.lock != 0) { LockCard(); return }
    when (s.act) {
        Act.Media -> IslandBus.media?.let { MediaSwap(it, now) }
        Act.Calls -> InCallCard(now)
        Act.Timers -> TimerCard(now)
        Act.Progress -> ProgressCard()
        Act.Flashlight -> TorchCard()
        else -> StatCard(s)
    }
}

/**
 * Wraps the media card so a new song slides / fades in while the old one slides out.
 * The old card keeps showing the OLD title and cover while it leaves; the live card always uses live data.
 */
@Composable private fun MediaSwap(live: MediaInfo, now: Long) {
    val track = remember(live.title, live.artist) { live }
    AnimatedContent(track, Modifier.fillMaxSize(),
        transitionSpec = {
            (slideInHorizontally(spring(0.82f, 320f)) { it / 3 } + fadeIn(tween(300, 80)) +
                scaleIn(spring(0.8f, 320f), initialScale = 0.94f)) togetherWith
                (slideOutHorizontally(tween(240)) { -it / 3 } + fadeOut(tween(180)) + scaleOut(tween(240), targetScale = 0.94f))
        }, label = "track") { t ->
        val isLive = t.title == live.title && t.artist == live.artist
        MediaCard(
            if (isLive) live else t.copy(playing = live.playing, position = live.position, stamp = live.stamp,
                duration = live.duration, next = live.next, prev = live.prev, toggle = live.toggle),
            now)
    }
}

@Composable private fun LockCard() {
    val locked = IslandBus.locked
    Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        LockGlyph(Modifier.size(30.dp)); Spacer(Modifier.width(14.dp))
        Column {
            Text("Lock screen", color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelMedium)
            Text(if (locked) "Locked" else "Unlocked", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable private fun InCallCard(now: Long) {
    val t = IslandBus.inCall ?: return
    Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Call, null, Modifier.size(30.dp), tint = Color(0xFF30D158)); Spacer(Modifier.width(12.dp))
            Column {
                Text("In call", color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelMedium)
                Text(fmtTime((now - t) / 1000), color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
        Button({ Monitors.endCall() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF453A))) { Text("End", color = Color.White) }
    }
}

@Composable private fun TimerCard(now: Long) {
    val t = IslandBus.timer ?: return
    val left = (t.totalSec - (now - t.startedAt) / 1000).coerceAtLeast(0)
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(fmtTime(left), color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator({ left / t.totalSec.toFloat() }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
        TextButton({ IslandBus.timer = null }) { Text("Cancel", color = Color.White.copy(alpha = .8f)) }
    }
}

@Composable private fun TimerStart() {
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Quick timer", color = Color.White.copy(alpha = .7f)); Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60, 300, 600, 1800).forEach { s ->
                AssistChip({ IslandBus.timer = TimerInfo(s, System.currentTimeMillis()) }, { Text("${s / 60}m", color = Color.White) })
            }
        }
    }
}

@Composable private fun ProgressCard() {
    val p = IslandBus.progress ?: return
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val ic = p.icon
            if (ic != null) { Image(ic.asImageBitmap(), null, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))); Spacer(Modifier.width(12.dp)) }
            Column {
                Text(p.app, color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Text(p.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.text.isNotBlank() && p.text != p.title)
                    Text(p.text, color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (p.max > 0 || p.indeterminate) {
            Spacer(Modifier.height(12.dp))
            if (p.max > 0) LinearProgressIndicator({ (p.value / p.max.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
            else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
        }
    }
}

@Composable private fun TorchCard() {
    Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.FlashlightOn, null, Modifier.size(30.dp), tint = Color(0xFFFFD740)); Spacer(Modifier.width(12.dp))
            Text("Flashlight on", color = Color.White, style = MaterialTheme.typography.titleSmall)
        }
        Button({ Monitors.toggleTorch() }) { Text("Turn off") }
    }
}

@Composable private fun StatCard(s: Slot) {
    val b = IslandBus
    var title = s.act.title
    var value = s.text
    var sub = ""
    var bar: Float? = null
    when (s.act) {
        Act.Charging -> { val c = b.charge; title = if ((c?.watts ?: 0f) >= 18f) "Fast charging" else "Charging"; value = "${c?.level ?: 0}%"
            val left = c?.minLeft ?: -1
            sub = (if (c?.full == true) "Fully charged" else if ((c?.watts ?: 0f) >= 1f) "%.1f W".format(c?.watts ?: 0f) else "Plugged in") +
                (if (left > 0) " • " + (if (left >= 60) "${left / 60}h " else "") + "${left % 60}m left" else "")
            bar = (c?.level ?: 0) / 100f }
        Act.Alarms -> title = "Next alarm"
        Act.Fps -> { title = "Frame rate"; value = "${b.fps} fps"; sub = "measured on the island window" }
        Act.Ram -> { title = "RAM usage"; value = "${b.ramPct}%"; bar = b.ramPct / 100f }
        Act.Steps -> { title = "Steps today"; value = "${b.steps}" }
        Act.Weather -> { val w = b.weather; title = wmo(w?.code ?: -1); value = "${w?.temp ?: 0}°C"; sub = Prefs.city }
        Act.Wifi -> { title = "Network"; value = "↓ ${speed(b.down)}"; sub = "↑ ${speed(b.up)}" }
        Act.ScreenRec -> { title = "Screen recording"; value = "Recording"; sub = "in progress" }
        else -> {}
    }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(s.icon, null, Modifier.size(30.dp), tint = s.tint ?: Color(Prefs.accent)); Spacer(Modifier.width(14.dp))
            Column {
                Text(title, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelMedium)
                Text(value, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.labelSmall)
            }
        }
        bar?.let {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator({ it.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = s.tint ?: Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
        }
    }
}

private fun launchIntent(ctx: android.content.Context, e: IslandEvent) {
    runCatching {
        when (e) {
            is IslandEvent.Notif -> e.intent?.send()
            is IslandEvent.Call -> e.intent?.send()
            is IslandEvent.Clip -> {
                val t = e.text.trim()
                val i = when {
                    t.startsWith("http://") || t.startsWith("https://") -> Intent(Intent.ACTION_VIEW, Uri.parse(t))
                    Regex("^[+0-9][0-9 ()-]{5,}$").matches(t) -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + t.replace(" ", "")))
                    else -> null
                }
                if (i != null) ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            else -> {}
        }
    }
}

private fun buzz(c: android.content.Context) {
    if (!Prefs.haptics) return
    runCatching {
        c.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
    }
}
