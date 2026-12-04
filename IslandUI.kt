package com.islandx

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.roundToInt

private enum class Mode { Idle, Peek, Open }
private data class Slot(val act: Act, val icon: ImageVector, val text: String, val tint: Color? = null)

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
private fun curveF(b: Float, snap: Float): SpringSpec<Float> =
    spring(damping(b), (snap * Prefs.animSpeed).coerceAtLeast(60f), 0.05f)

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
private fun slots(now: Long): List<Slot> {
    val out = ArrayList<Slot>()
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
                out.add(Slot(a, ic, if (p.max > 0) "${p.value * 100 / p.max}%" else "…"))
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
    if ((!Prefs.showLandscape && landscape) || (Prefs.hideLock && IslandBus.locked)) return
    MaterialTheme(colorScheme = darkColorScheme(), typography = islandTypography()) { IslandContent() }
}

/** Target size of the island for a mode. Content is always laid out at THIS size (never squeezed mid-animation). */
private fun sizeFor(m: Mode, le: IslandEvent?, hasList: Boolean, lines: Int): Pair<Dp, Dp> = when (m) {
    Mode.Open -> Prefs.expW.dp to Prefs.expH.dp
    Mode.Peek -> when {
        le is IslandEvent.Call -> 340.dp to 116.dp
        le is IslandEvent.Notif && le.picture != null -> 320.dp to 210.dp
        le is IslandEvent.Notif -> 300.dp to (60 + (lines - 1) * 15).dp
        else -> 300.dp to 60.dp
    }
    Mode.Idle -> (if (hasList) Prefs.width + 40 else Prefs.width).dp to Prefs.height.dp
}

/** Tap / press / drag handling shared by the main island and the split bubble. */
@Composable
private fun Modifier.islandTouch(
    onPress: (Boolean) -> Unit, onTap: () -> Unit, onDown: () -> Unit, onUp: () -> Unit, onSwipeSide: () -> Unit
): Modifier {
    val tap by rememberUpdatedState(onTap)
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val side by rememberUpdatedState(onSwipeSide)
    val press by rememberUpdatedState(onPress)
    return this
        .pointerInput(Unit) {
            detectTapGestures(onPress = { press(true); tryAwaitRelease(); press(false) }, onTap = { tap() })
        }
        .pointerInput(Unit) {
            var acc = 0f
            var fired = false
            detectVerticalDragGestures(onDragStart = { acc = 0f; fired = false }) { _, d ->
                acc += d
                if (!fired && abs(acc) > 24f) { fired = true; if (acc > 0) down() else up() }
            }
        }
        .pointerInput(Unit) {
            var acc = 0f
            detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = { if (abs(acc) > 40f) side() }) { _, d -> acc += d }
        }
}

@Composable
private fun IslandContent() {
    val ctx = LocalContext.current
    val ev = IslandBus.event
    var open by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf(false) }
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var swap by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    var pressedB by remember { mutableStateOf(false) }
    var startPage by remember { mutableIntStateOf(0) }
    val last = remember { arrayOfNulls<IslandEvent>(1) }   // keeps the content on screen while the peek fades out
    if (ev != null) last[0] = ev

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
            delay(500)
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

    val raw = slots(tick)
    val list = if (raw.size > 1) { val k = swap % raw.size; raw.drop(k) + raw.take(k) } else raw
    val le = last[0]
    val mode = when { peek -> Mode.Peek; open -> Mode.Open; else -> Mode.Idle }
    val hidden = !Prefs.alwaysPill && mode == Mode.Idle && list.isEmpty()
    val lines = Prefs.maxLines.toInt().coerceIn(1, 6)

    // ---- split: 2 activities -> main pill + detached bubble (like iOS). Merges back for peek / expanded.
    val splitOn = Prefs.split && mode == Mode.Idle && list.size >= 2 && !hidden
    val secKeep = remember { arrayOfNulls<Slot>(1) }
    if (splitOn) secKeep[0] = list[1]
    val sec = if (splitOn) list[1] else secKeep[0]

    val (tw, th) = if (hidden) 0.dp to 0.dp else sizeFor(mode, le, list.isNotEmpty(), lines)

    val spec = when {
        mode == Mode.Peek || hidden -> curveF(Prefs.apBounce, Prefs.apSnap)
        mode == Mode.Idle && list.size > 1 -> curveF(Prefs.spBounce, Prefs.spSnap)
        else -> curveF(Prefs.exBounce, Prefs.exSnap)
    }
    // NOTE: these are State<Float> and are only READ inside layout / graphicsLayer / draw lambdas below,
    // so an animation frame re-lays-out and re-draws but never re-composes -> far less work per frame.
    val wS = animateFloatAsState(tw.value, spec, label = "w")
    val hS = animateFloatAsState(th.value, spec, label = "h")
    val rS = animateFloatAsState(if (mode == Mode.Idle) Prefs.corner else 32f, spec, label = "r")
    val glowS = animateFloatAsState(if (Prefs.glow && mode != Mode.Idle && Prefs.design != 0) 14f else 0f, label = "g")
    val visS = animateFloatAsState(if (hidden) 0f else 1f, tween(180), label = "v")
    val splitS = animateFloatAsState(
        if (splitOn) 1f else 0f,
        spring(0.62f, (Prefs.spSnap * Prefs.animSpeed).coerceAtLeast(60f), 0.002f), label = "split")
    val pressX = animateFloatAsState(if (pressed && Prefs.liquid) 1.05f else 1f, spring(0.45f, 500f), label = "px")
    val pressY = animateFloatAsState(if (pressed && Prefs.liquid) 0.93f else 1f, spring(0.45f, 500f), label = "py")
    val pressBX = animateFloatAsState(if (pressedB && Prefs.liquid) 1.1f else 1f, spring(0.45f, 500f), label = "pbx")
    val pressBY = animateFloatAsState(if (pressedB && Prefs.liquid) 0.9f else 1f, spring(0.45f, 500f), label = "pby")
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(mode) { if (Prefs.bubble) { pulse.snapTo(1.06f); pulse.animateTo(1f, spring(0.4f, 320f)) } }

    // The window only changes size when growing (instantly) or once the springs have really settled,
    // so Android never has to re-layout the window on every animation frame.
    val needW = tw + if (splitOn) Prefs.splitGap.dp + 96.dp else 0.dp
    var outerW by remember { mutableStateOf(needW) }
    var outerH by remember { mutableStateOf(th) }
    LaunchedEffect(needW, th) {
        outerW = maxOf(outerW, needW); outerH = maxOf(outerH, th)
        if (outerW != needW || outerH != th) {
            withTimeoutOrNull(1800) {
                snapshotFlow {
                    abs(wS.value - tw.value) < 0.5f && abs(hS.value - th.value) < 0.5f &&
                        abs(splitS.value - (if (splitOn) 1f else 0f)) < 0.01f
                }.first { it }
            }
            delay(80)
            outerW = needW; outerH = th
        }
    }

    val accent = Color(Prefs.accent)
    val design = Prefs.design
    val bgBrush: Brush = when (design) {
        2 -> Brush.verticalGradient(listOf(Color(0xE61F1F2B), Color(0xCC111118)))
        0 -> SolidColor(Color(0xFF2B2930))
        else -> SolidColor(Color(Prefs.color).copy(alpha = Prefs.bgAlpha))
    }
    val strokeColor: Color? = when { design == 2 -> Color.White.copy(alpha = .28f); Prefs.outline -> accent.copy(alpha = .6f); else -> null }

    Box(Modifier.padding(top = Prefs.topOffset.dp).size(outerW + 40.dp, outerH + 24.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true), verticalAlignment = Alignment.Top) {

            // ---------------------------------------------------------------- main island
            Box(
                Modifier
                    .graphicsLayer {
                        val s = pulse.value
                        scaleX = s * pressX.value; scaleY = s * pressY.value
                        alpha = visS.value
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        shadowElevation = glowS.value.dp.toPx()
                        ambientShadowColor = accent; spotShadowColor = accent
                        shape = RoundedCornerShape(rS.value.dp); clip = true
                    }
                    .background(bgBrush)
                    .drawWithContent {
                        drawContent()
                        val sc = strokeColor
                        if (sc != null) {
                            val sw = 1.dp.toPx()
                            drawRoundRect(sc, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw),
                                CornerRadius(rS.value.dp.toPx()), style = Stroke(sw))
                        }
                    }
                    .islandTouch(
                        onPress = { pressed = it },
                        onTap = {
                            val e = last[0]
                            if (peek && e != null) { launchIntent(e); peek = false; IslandBus.event = null }
                            else { startPage = 0; open = !open }
                            buzz(ctx)
                        },
                        onDown = { startPage = 0; open = true },
                        onUp = { open = false; peek = false; IslandBus.event = null },
                        onSwipeSide = { if (Prefs.swipeSwap && mode == Mode.Idle) { swap++; buzz(ctx) } })
                    .layout { m, _ ->
                        val wp = wS.value.dp.roundToPx().coerceAtLeast(0)
                        val hp = hS.value.dp.roundToPx().coerceAtLeast(0)
                        val p = m.measure(Constraints.fixed(wp, hp))
                        layout(wp, hp) { p.place(0, 0) }
                    },
                contentAlignment = Alignment.TopCenter
            ) {
                AnimatedContent(
                    mode, Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter,
                    transitionSpec = { (fadeIn(tween(220, 70)) togetherWith fadeOut(tween(110))).apply { sizeTransform = null } },
                    label = "c"
                ) { m ->
                    val (cw, ch) = sizeFor(m, last[0], list.isNotEmpty(), lines)
                    Box(Modifier.requiredSize(cw, ch)) {
                        when (m) {
                            Mode.Idle -> Idle(list, Prefs.split)
                            Mode.Peek -> Peek(last[0])
                            Mode.Open -> Expanded(list, tick, startPage)
                        }
                    }
                }
            }

            // ---------------------------------------------------------------- detached bubble (2nd activity)
            val bubble = sec
            if (bubble != null) {
                Box(Modifier.layout { m, _ ->
                    val t = splitS.value
                    val gp = (Prefs.splitGap.dp.toPx() * t).roundToInt()
                    val p = m.measure(Constraints())
                    layout(gp + p.width, p.height) { p.place(gp, 0) }
                }) {
                    Box(
                        Modifier
                            .graphicsLayer {
                                val t = splitS.value
                                alpha = (t * visS.value).coerceIn(0f, 1f)
                                val sc = (0.55f + 0.45f * t)
                                scaleX = sc * pressBX.value; scaleY = sc * pressBY.value
                                transformOrigin = TransformOrigin(0.2f, 0f)
                                shape = CircleShape; clip = true
                            }
                            .background(bgBrush)
                            .then(if (strokeColor != null) Modifier.border(1.dp, strokeColor, CircleShape) else Modifier)
                            .islandTouch(
                                onPress = { pressedB = it },
                                onTap = { startPage = 1; open = true; buzz(ctx) },
                                onDown = { startPage = 1; open = true },
                                onUp = { open = false; peek = false; IslandBus.event = null },
                                onSwipeSide = { if (Prefs.swipeSwap) { swap++; buzz(ctx) } })
                            .layout { m, _ ->
                                val t = splitS.value
                                val hp = Prefs.height.dp.roundToPx()
                                val p = m.measure(Constraints(maxHeight = hp))
                                val ww = (max(p.width, hp) * t).roundToInt()
                                layout(ww, hp) { p.place((ww - p.width) / 2, (hp - p.height) / 2) }
                            }
                    ) { SlotBubble(bubble) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- idle pill

@Composable private fun Idle(slots: List<Slot>, split: Boolean) {
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        val a = slots.firstOrNull()
        if (a != null) SlotIcon(a) else Spacer(Modifier.width(1.dp))
        val b = if (Prefs.dual && !(split && slots.size >= 2)) slots.getOrNull(1) else null
        when {
            b != null -> SlotTail(b)
            a != null && a.act == Act.Media && Prefs.albumEq -> EqBars(IslandBus.media?.playing == true)
            a != null && a.text.isNotEmpty() ->
                Text(a.text, color = a.tint ?: Color(Prefs.accent), maxLines = 1, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable private fun SlotIcon(s: Slot) {
    val art = IslandBus.media?.art
    if (s.act == Act.Media && art != null)
        Image(art.asImageBitmap(), null, Modifier.size(22.dp).clip(CircleShape), contentScale = ContentScale.Crop)
    else Icon(s.icon, null, Modifier.size(16.dp), tint = s.tint ?: Color(Prefs.accent))
}

@Composable private fun SlotBubble(s: Slot) {
    Row(Modifier.padding(horizontal = 10.dp).animateContentSize(spring(stiffness = Spring.StiffnessMedium)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        when {
            s.act == Act.Media -> { SlotIcon(s); if (Prefs.albumEq && IslandBus.media?.playing == true) EqBars(true) }
            s.text.isNotEmpty() ->
                Text(s.text, color = s.tint ?: Color(Prefs.accent), maxLines = 1, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            else -> SlotIcon(s)
        }
    }
}

@Composable private fun SlotTail(s: Slot) {
    if (s.act == Act.Media) EqBars(IslandBus.media?.playing == true)
    else if (s.text.isNotEmpty())
        Text(s.text, color = s.tint ?: Color(Prefs.accent), maxLines = 1, style = MaterialTheme.typography.labelSmall)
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
        is IslandEvent.Charging -> Triple(Icons.Default.BatteryChargingFull, if (ev.plugged) "Charging" else "Unplugged", "${ev.level}%")
        is IslandEvent.Bluetooth -> Triple(Icons.Default.Bluetooth, ev.name, if (ev.connected) "Connected" else "Disconnected")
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

@Composable private fun Expanded(slots: List<Slot>, now: Long, startPage: Int = 0) {
    val timerStart = Prefs.isOn(Act.Timers) && IslandBus.timer == null
    val n = slots.size + if (timerStart) 1 else 0
    if (n == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Nothing active", color = Color.White.copy(alpha = .6f)) }
        return
    }
    val pager = rememberPagerState(initialPage = startPage.coerceIn(0, n - 1)) { n }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            if (i < slots.size) SlotCard(slots[i], now) else TimerStart()
        }
        if (n > 1) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(n) { i ->
                Box(Modifier.size(5.dp).clip(CircleShape)
                    .background(if (pager.currentPage == i) Color(Prefs.accent) else Color.White.copy(alpha = .25f)))
            }
        }
    }
}

@Composable private fun SlotCard(s: Slot, now: Long) {
    when (s.act) {
        Act.Media -> IslandBus.media?.let { MediaCard(it, now) }
        Act.Calls -> InCallCard(now)
        Act.Timers -> TimerCard(now)
        Act.Progress -> ProgressCard()
        Act.Flashlight -> TorchCard()
        else -> StatCard(s)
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
        Text(p.app, color = Color.White.copy(alpha = .6f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(p.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        if (p.max > 0) LinearProgressIndicator({ (p.value / p.max.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
        else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .15f))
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
        Act.Charging -> { val c = b.charge; title = "Charging"; value = "${c?.level ?: 0}%"
            sub = if (c?.full == true) "Fully charged" else "Plugged in"; bar = (c?.level ?: 0) / 100f }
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

private fun launchIntent(e: IslandEvent) {
    val pi = when (e) { is IslandEvent.Notif -> e.intent; is IslandEvent.Call -> e.intent; else -> null }
    runCatching { pi?.send() }
}

private fun buzz(c: android.content.Context) {
    if (!Prefs.haptics) return
    runCatching {
        c.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
    }
}
