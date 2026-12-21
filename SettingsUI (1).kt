package com.islandx

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val PanelColor = Color(0xFF1E1A36)
private val Peach = Color(0xFFC9BDFF)
private val PeachText = Color(0xFFDAD2FF)

// ------------------------------------------------------------------ building blocks

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = PanelColor) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }

@Composable
fun SCard(content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = PanelColor) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

@Composable
fun SectionTitle(t: String) =
    Text(t, Modifier.padding(top = 12.dp, start = 4.dp), style = MaterialTheme.typography.titleMedium, color = PeachText)

@Composable
fun SwitchRow(icon: ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Panel(Modifier.heightIn(min = 58.dp)) {
        Icon(icon, null, tint = PeachText); Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked, onChange)
    }

@Composable
fun NavRow(icon: ImageVector, title: String, subtitle: String = "", onClick: () -> Unit) =
    Panel(Modifier.clickable(onClick = onClick)) {
        Icon(icon, null, tint = PeachText); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
        }
        Icon(Icons.Default.ChevronRight, null)
    }

@Composable
fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String, steps: Int = 0, onChange: (Float) -> Unit) =
    SCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF3A3463)) {
                Text(label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, valueRange = range, steps = steps)
    }

@Composable
fun Seg(options: List<String>, sel: Int, onSel: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, t ->
            Surface(Modifier.weight(1f).height(46.dp).clickable { onSel(i) }, shape = RoundedCornerShape(24.dp),
                color = if (i == sel) Peach else Color(0xFF2B2650)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(t, color = if (i == sel) Color(0xFF2A1F5C) else Color(0xFFC4BCEE), maxLines = 1, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }

@Composable
fun SubHeader(t: String, back: () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
        Text(t, style = MaterialTheme.typography.headlineSmall)
    }

@Composable
fun SetupRow(title: String, sub: String, onGrant: () -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Color(0xFF3A1F1F)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = Color(0xFFFF8A80)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); Text(sub, style = MaterialTheme.typography.labelSmall) }
            FilledTonalButton(onGrant) { Text("Grant") }
        }
    }

@Composable
fun ActRow(a: Act, reorder: Boolean) {
    val step = with(LocalDensity.current) { 66.dp.toPx() }
    Panel(Modifier.heightIn(min = 58.dp)) {
        if (reorder) {
            Icon(Icons.Default.DragHandle, null, Modifier.pointerInput(Unit) {
                var acc = 0f
                detectDragGestures(onDragStart = { acc = 0f }, onDragEnd = { acc = 0f }) { change, d ->
                    change.consume(); acc += d.y
                    val i = Prefs.ordered().indexOf(a)
                    if (acc > step && i < Prefs.ordered().size - 1) { Prefs.move(i, i + 1); acc -= step }
                    else if (acc < -step && i > 0) { Prefs.move(i, i - 1); acc += step }
                }
            })
            Spacer(Modifier.width(12.dp))
        }
        Icon(actIcon(a), null, tint = PeachText); Spacer(Modifier.width(12.dp))
        Text(a.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(Prefs.isOn(a), { Prefs.setOn(a, it) })
    }
}

@Composable
fun Swatches(colors: List<Long>, current: Int, onPick: (Int) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { c ->
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(c))
                .border(if (c.toInt() == current) 3.dp else 1.dp, Color.White.copy(alpha = if (c.toInt() == current) 1f else .3f), CircleShape)
                .clickable { onPick(c.toInt()) })
        }
    }

@Composable
fun BottomPill(sel: Int, onSel: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp, top = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(50), color = Color(0xFFD3CAFF)) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Icons.Default.Settings to "Settings", Icons.Default.Smartphone to "Device Info", Icons.Default.CloudDownload to "Updates")
                    .forEachIndexed { i, (ic, t) ->
                        val on = i == sel
                        Surface(Modifier.clickable { onSel(i) }, shape = RoundedCornerShape(50), color = if (on) Color(0xFF2D2560) else Color.Transparent) {
                            Row(Modifier.padding(horizontal = if (on) 18.dp else 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(ic, null, tint = if (on) Color.White else Color(0xFF3B3366))
                                if (on) { Spacer(Modifier.width(8.dp)); Text(t, color = Color.White, style = MaterialTheme.typography.labelLarge) }
                            }
                        }
                    }
            }
        }
    }
}

// ------------------------------------------------------------------ pages

@Composable
fun DimensionsPage(back: () -> Unit) {
    SubHeader("Island Dimensions", back)
    SliderRow("Width", Prefs.width, 60f..220f, "${Prefs.width.toInt()} dp") { Prefs.width = it }
    SliderRow("Height", Prefs.height, 20f..60f, "${Prefs.height.toInt()} dp") { Prefs.height = it }
    SliderRow("Top offset (align with camera)", Prefs.topOffset, 0f..60f, "${Prefs.topOffset.toInt()} dp") { Prefs.topOffset = it }
    SliderRow("Corner radius", Prefs.corner, 6f..40f, "${Prefs.corner.toInt()} dp") { Prefs.corner = it }
    SliderRow("Expanded width", Prefs.expW, 260f..380f, "${Prefs.expW.toInt()} dp") { Prefs.expW = it }
    SliderRow("Expanded height", Prefs.expH, 140f..280f, "${Prefs.expH.toInt()} dp") { Prefs.expH = it }
}

private val FontNames = listOf("System Default", "Serif", "Mono", "Script")

@Composable
fun VisualsPage(back: () -> Unit, openMedia: () -> Unit) {
    SubHeader("Visuals", back)
    var fontOpen by remember { mutableStateOf(false) }
    var bubbleOpen by remember { mutableStateOf(false) }

    SCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Palette, null, tint = PeachText); Spacer(Modifier.width(14.dp))
            Text("Design Language", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF4A4472)) {
                Text("Experimental", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall, color = PeachText)
            }
        }
        Seg(listOf("Material 3", "Droidbubble", "Glass"), Prefs.design) { Prefs.design = it }
    }
    SliderRow("Opacity", Prefs.bgAlpha, 0.4f..1f, "${(Prefs.bgAlpha * 100).toInt()}%") { Prefs.bgAlpha = it }

    SCard {
        Text("Element shape", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in 0 until Shapes.count) {
                val on = Prefs.shape == i
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (on) Color(0xFF4A4472) else Color(0xFF2B2650)).clickable { Prefs.shape = i },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).clip(Shapes.of(i)).background(if (on) Peach else Color(0xFF8A82C2)))
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StyleCard("Classic", Prefs.islandStyle == 0, false, Modifier.weight(1f)) { Prefs.islandStyle = 0 }
        StyleCard("Shelf", Prefs.islandStyle == 1, true, Modifier.weight(1f)) { Prefs.islandStyle = 1 }
    }

    Panel(Modifier.clickable { fontOpen = !fontOpen }) {
        Box(Modifier.size(40.dp).clip(Shapes.of(3)).background(Color(0xFF4A4472)), contentAlignment = Alignment.Center) {
            Text("A", color = PeachText, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Change Font", style = MaterialTheme.typography.titleMedium)
            Text(FontNames[Prefs.font.coerceIn(0, 3)], style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
        }
        Icon(if (fontOpen) Icons.Default.ExpandLess else Icons.Default.ChevronRight, null)
    }
    if (fontOpen) SCard { Seg(FontNames, Prefs.font) { Prefs.font = it } }

    SwitchRow(Icons.Default.CropSquare, "Island Outline", Prefs.outline) { Prefs.outline = it }

    Panel(Modifier.clickable { bubbleOpen = !bubbleOpen }) {
        Icon(Icons.Default.BubbleChart, null, tint = PeachText); Spacer(Modifier.width(14.dp))
        Text("Bubble Effect", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(if (bubbleOpen) Icons.Default.ExpandLess else Icons.Default.ChevronRight, null)
    }
    if (bubbleOpen) SwitchRow(Icons.Default.BubbleChart, "Pulse when activity changes", Prefs.bubble) { Prefs.bubble = it }

    SwitchRow(Icons.Default.TouchApp, "Liquid Touch Effect", Prefs.liquid) { Prefs.liquid = it }
    SwitchRow(Icons.Default.Dashboard, "Dual Activity on Minimised Island", Prefs.dual) { Prefs.dual = it }
    if (Prefs.dual) SwitchRow(Icons.Default.BubbleChart, "Split into two separate bubbles", Prefs.splitBubbles) { Prefs.splitBubbles = it }
    SwitchRow(Icons.Default.Fullscreen, "Always Show Pill", Prefs.alwaysPill) { Prefs.alwaysPill = it }
    NavRow(Icons.Default.MusicNote, "Media Player Customisation", "Preview, controls alignment, layer order & animations", openMedia)
    CurvesCard()
    SectionTitle("Colors")
    SCard {
        Text("Background", style = MaterialTheme.typography.titleSmall)
        Swatches(listOf(0xFF000000, 0xFF1C1C2E, 0xFF2B1B3D, 0xFF001B2E, 0xFF2A0A12, 0xFF0D2B1A, 0xFF1A1A1A, 0xFF3B0A0A), Prefs.color) { Prefs.color = it }
        Text("Accent", style = MaterialTheme.typography.titleSmall)
        Swatches(listOf(0xFF7C4DFF, 0xFF00E5FF, 0xFFFF4081, 0xFF69F0AE, 0xFFFFD740, 0xFFFF453A, 0xFF0A84FF, 0xFFC9BDFF, 0xFFFFFFFF), Prefs.accent) { Prefs.accent = it }
    }
    SwitchRow(Icons.Default.Lightbulb, "Glow", Prefs.glow) { Prefs.glow = it }
}

/** "Classic" = floating pill, "Shelf" = pill hanging from the top edge. Small line drawing of a phone top, like the video. */
@Composable
private fun StyleCard(label: String, selected: Boolean, shelf: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (selected) Peach else Color(0xFF2B2650)
    val fg = if (selected) Color(0xFF2A1F5C) else Color(0xFFB4ACDC)
    Surface(modifier.height(112.dp).clickable(onClick = onClick), shape = RoundedCornerShape(30.dp), color = bg) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.size(width = 92.dp, height = 56.dp).clipToBounds()) {
                val st = Stroke(width = 3.dp.toPx())
                drawRoundRect(fg, Offset(2.dp.toPx(), 6.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height * 2f),
                    CornerRadius(22.dp.toPx()), style = st)
                if (!shelf) {
                    drawRoundRect(fg, Offset(size.width * .30f, 18.dp.toPx()), Size(size.width * .30f, 9.dp.toPx()), CornerRadius(5.dp.toPx()))
                    drawCircle(fg, 4.5.dp.toPx(), Offset(size.width * .72f, 22.5.dp.toPx()))
                } else {
                    drawRoundRect(fg, Offset(size.width * .26f, 6.dp.toPx()), Size(size.width * .48f, 16.dp.toPx()), CornerRadius(8.dp.toPx()), style = st)
                    drawRoundRect(fg, Offset(size.width * .38f, 12.dp.toPx()), Size(size.width * .24f, 5.dp.toPx()), CornerRadius(3.dp.toPx()))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = fg, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun setBounce(tab: Int, v: Float) { when (tab) { 0 -> Prefs.exBounce = v; 1 -> Prefs.apBounce = v; else -> Prefs.spBounce = v } }
private fun setSnap(tab: Int, v: Float) { when (tab) { 0 -> Prefs.exSnap = v; 1 -> Prefs.apSnap = v; else -> Prefs.spSnap = v } }

@Composable
private fun CurvesCard() {
    var tab by remember { mutableIntStateOf(0) }
    val bounce = when (tab) { 0 -> Prefs.exBounce; 1 -> Prefs.apBounce; else -> Prefs.spBounce }
    val snap = when (tab) { 0 -> Prefs.exSnap; 1 -> Prefs.apSnap; else -> Prefs.spSnap }
    SCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Animation Curves", style = MaterialTheme.typography.titleMedium)
            TextButton({ Prefs.resetCurves() }) { Text("Reset") }
        }
        Seg(listOf("Expand", "Appear", "Split"), tab) { tab = it }
        CurveGraph(bounce, snap, Prefs.animSpeed,
            Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2548)))
        SliderRow("Bounce", bounce * 100f, 0f..100f, "${(bounce * 100).toInt()}%") { setBounce(tab, it / 100f) }
        SliderRow("Snap", snap, 100f..1500f, "${snap.toInt()}") { setSnap(tab, it) }
        SliderRow("Animation Speed", Prefs.animSpeed, 0.5f..2f, "%.1fx".format(Prefs.animSpeed)) { Prefs.animSpeed = it }
    }
}

/** Draws the step response of the spring so you can see what bounce / snap do. */
@Composable
private fun CurveGraph(bounce: Float, snap: Float, speed: Float, modifier: Modifier) {
    val accent = Color(Prefs.accent)
    Canvas(modifier) {
        val z = damping(bounce).toDouble()
        val k = (snap * speed).toDouble().coerceAtLeast(60.0)
        val c = 2 * z * Math.sqrt(k)
        var x = 0.0
        var v = 0.0
        val dt = 1.0 / 240
        val steps = 240
        val maxY = 1.4f
        val pad = 12f
        val h = size.height - 2 * pad
        val path = Path()
        for (i in 0..steps) {
            val px = size.width * i / steps
            val py = pad + h * (1f - (x.toFloat() / maxY)).coerceIn(0f, 1f)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            val a = -k * (x - 1.0) - c * v
            v += a * dt
            x += v * dt
        }
        val ty = pad + h * (1f - 1f / maxY)
        drawLine(Color.White.copy(alpha = .3f), Offset(0f, ty), Offset(size.width, ty), strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f)))
        drawPath(path, accent, style = Stroke(width = 5f))
    }
}

@Composable
fun MediaPage(back: () -> Unit) {
    SubHeader("Media Player", back)
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); delay(500) } }
    val sample = MediaInfo("Sample song", "Sample artist", true, null, tick % 180_000, 180_000, SystemClock.elapsedRealtime(), null, null, null)
    val m = IslandBus.media ?: sample
    SectionTitle("Preview")
    Box(Modifier.fillMaxWidth().height(Prefs.expH.dp).clip(RoundedCornerShape(32.dp)).background(Color.Black)) { MediaCard(m, tick) }

    SectionTitle("Controls Alignment")
    Seg(listOf("Left", "Center", "Right"), Prefs.ctrlAlign) { Prefs.ctrlAlign = it }

    SectionTitle("Layer Order")
    val names = mapOf("slider" to "Media slider", "cover" to "Album cover and title", "controls" to "Control buttons")
    Prefs.layerList().forEachIndexed { i, k ->
        Panel {
            Text(names[k] ?: k, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconButton({ Prefs.moveLayer(i, -1) }, enabled = i > 0) { Icon(Icons.Default.KeyboardArrowUp, null) }
            IconButton({ Prefs.moveLayer(i, 1) }, enabled = i < 2) { Icon(Icons.Default.KeyboardArrowDown, null) }
        }
    }

    SectionTitle("Options & Animations")
    SwitchRow(Icons.Default.GraphicEq, "Ambient Album Wave", Prefs.ambientWave) { Prefs.ambientWave = it }
    SwitchRow(Icons.Default.Timeline, "Wavy Progress Scrubber", Prefs.wavyScrub) { Prefs.wavyScrub = it }
    SwitchRow(Icons.Default.Album, "Spinning Vinyl Cover", Prefs.vinyl) { Prefs.vinyl = it }
    SwitchRow(Icons.Default.Subtitles, "1-Line Karaoke Lyrics (needs internet)", Prefs.karaoke) { Prefs.karaoke = it }
    SwitchRow(Icons.Default.BlurOn, "Blurred Album Art Background", Prefs.blurBg) { Prefs.blurBg = it }
    SwitchRow(Icons.Default.Image, "Full Cover Background", Prefs.fullCover) { Prefs.fullCover = it }
    SwitchRow(Icons.Default.GraphicEq, "Album Blur Equalizer", Prefs.albumEq) { Prefs.albumEq = it }
    SwitchRow(Icons.Default.MusicNote, "Show album art", Prefs.mediaArt) { Prefs.mediaArt = it }
    SwitchRow(Icons.Default.Timeline, "Show progress", Prefs.mediaProgress) { Prefs.mediaProgress = it }

    SectionTitle("Sizing")
    SliderRow("Control Buttons Size", Prefs.ctrlSize, 0.8f..1.6f, "%.1f x".format(Prefs.ctrlSize)) { Prefs.ctrlSize = it }
    SliderRow("Lyrics Size", Prefs.lyricSize, 0.6f..1.6f, "%.1f x".format(Prefs.lyricSize)) { Prefs.lyricSize = it }
    SliderRow("Album art corner radius", Prefs.artCorner, 0f..26f, "${Prefs.artCorner.toInt()} dp") { Prefs.artCorner = it }
}

@Composable
fun BehaviourPage(back: () -> Unit) {
    val ctx = LocalContext.current
    SubHeader("Behaviour", back)
    SectionTitle("Display & Behavior")
    SwitchRow(Icons.Default.Lock, "Hide on Lock Screen (padlock stays)", Prefs.hideLock) { Prefs.hideLock = it }
    SwitchRow(Icons.Default.ScreenRotation, "Show in Landscape", Prefs.showLandscape) { Prefs.showLandscape = it }
    SwitchRow(Icons.Default.TouchApp, "Swipe to Swap Activities", Prefs.swipeSwap) { Prefs.swipeSwap = it }
    SectionTitle("Interaction & Feedback")
    SwitchRow(Icons.Default.Vibration, "Haptic Feedback", Prefs.haptics) { Prefs.haptics = it }
    SectionTitle("Notifications")
    SwitchRow(Icons.Default.Timer, "Auto-Dismiss Notifications", Prefs.autoDismiss) { Prefs.autoDismiss = it }
    SwitchRow(Icons.Default.History, "Notification history (tap the island)", Prefs.notifHistory) { Prefs.notifHistory = it }
    SliderRow("Notification Max Lines", Prefs.maxLines, 1f..6f, "${Prefs.maxLines.toInt()} lines", steps = 4) { Prefs.maxLines = it }
    SliderRow("Alert duration", Prefs.peekSec, 1f..10f, "${Prefs.peekSec.toInt()} s") { Prefs.peekSec = it }
    SliderRow("Expanded auto-close", Prefs.expandSec, 3f..30f, "${Prefs.expandSec.toInt()} s") { Prefs.expandSec = it }
    SectionTitle("Services & Features")
    SwitchRow(Icons.Default.MusicNote, "Dismiss Media on Pause", Prefs.dismissOnPause) { Prefs.dismissOnPause = it }
    WeatherLocation()
    SliderRow("Charge limit alert", Prefs.chargeLimit, 0f..100f, if (Prefs.chargeLimit < 50f) "Off" else "${Prefs.chargeLimit.toInt()}%") {
        Prefs.chargeLimit = if (it < 50f) 0f else it
    }
    OutlinedButton({ ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
        Text("Disable battery optimization (recommended)")
    }
    OutlinedButton({ Prefs.reset() }) { Text("Reset all settings") }
}

@Composable
private fun WeatherLocation() {
    var text by remember { mutableStateOf(Prefs.city) }
    var msg by remember { mutableStateOf("") }
    SCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.WbSunny, null, tint = PeachText); Spacer(Modifier.width(14.dp))
            Column {
                Text("Weather Location", style = MaterialTheme.typography.titleSmall)
                Text(if (Prefs.city.isBlank()) "Using GPS" else Prefs.city, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), singleLine = true, label = { Text("City") })
            Button({ msg = "Searching…"; Monitors.searchCity(text) { r -> msg = if (r != null) "Set to $r" else "City not found" } }) { Text("Set") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ Prefs.city = ""; text = ""; msg = ""; Monitors.instance?.refresh() }) { Text("Use GPS instead") }
            if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.labelMedium)
        }
    }
}

// ------------------------------------------------------------------ device info + battery

@Composable
private fun InfoRow(icon: ImageVector, title: String, value: String) =
    Panel(Modifier.heightIn(min = 58.dp)) {
        Icon(icon, null, tint = PeachText); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
        }
    }

@Composable
private fun BarCard(icon: ImageVector, title: String, sub: String, frac: Float) =
    SCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = PeachText); Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
            }
            Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF3A3463)) {
                Text("${(frac * 100).toInt()}%", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        LinearProgressIndicator({ frac.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = Peach, trackColor = Color(0xFF4A4472))
    }

private fun gb(v: Long) = "%.1f GB".format(v / 1_073_741_824.0)

@Composable
fun DevicePage() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
    val refresh = tick

    val mi = ActivityManager.MemoryInfo()
    (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
    val ramUsed = mi.totalMem - mi.availMem
    val stat = StatFs(Environment.getDataDirectory().path)
    val total = stat.blockCountLong * stat.blockSizeLong
    val free = stat.availableBlocksLong * stat.blockSizeLong
    val dm = ctx.resources.displayMetrics
    val hz = runCatching { (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate.toInt() }.getOrDefault(60)
    val up = SystemClock.elapsedRealtime() / 60_000
    val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

    Text(Build.MODEL, Modifier.padding(top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.displaySmall)
    SectionTitle("Storage & Memory")
    BarCard(Icons.Default.Memory, "Memory (RAM)", "${gb(ramUsed)} used of ${gb(mi.totalMem)} (${gb(mi.availMem)} free)",
        if (mi.totalMem > 0) ramUsed.toFloat() / mi.totalMem else 0f)
    BarCard(Icons.Default.Storage, "Internal Storage", "${gb(total - free)} used of ${gb(total)} (${gb(free)} free)",
        if (total > 0) (total - free).toFloat() / total else 0f)

    SectionTitle("Device")
    InfoRow(Icons.Default.Business, "Manufacturer", Build.MANUFACTURER.replaceFirstChar { it.uppercase() })
    InfoRow(Icons.Default.PhoneAndroid, "Model", "${Build.MODEL} (${Build.DEVICE})")
    InfoRow(Icons.Default.DeveloperBoard, "Hardware & Board", "${Build.HARDWARE} • ${Build.BOARD}")
    InfoRow(Icons.Default.Fullscreen, "Display", "${dm.widthPixels} × ${dm.heightPixels} px • ${dm.densityDpi} dpi • $hz Hz")

    SectionTitle("Android & System")
    InfoRow(Icons.Default.Android, "Android Version", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    InfoRow(Icons.Default.Security, "Security Patch", Build.VERSION.SECURITY_PATCH)
    InfoRow(Icons.Default.Build, "Build Number", Build.DISPLAY)
    InfoRow(Icons.Default.Code, "CPU Architecture & Kernel", Build.SUPPORTED_ABIS.joinToString(", ") + " • " + (System.getProperty("os.version") ?: ""))
    InfoRow(Icons.Default.Schedule, "System Uptime", "${up / 1440}d ${(up / 60) % 24}h ${up % 60}m")

    SectionTitle("Battery")
    if (bi != null) {
        val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
        val st = when (bi.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        val health = when (bi.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }
        val tempC = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        val volt = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0
        val cur = kotlin.math.abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)) / 1000
        val cnt = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) / 1000
        val cycles = if (Build.VERSION.SDK_INT >= 34) bi.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) else -1
        BarCard(Icons.Default.BatteryChargingFull, "Level & State", st, lvl / 100f)
        InfoRow(Icons.Default.Thermostat, "Temperature", "%.1f°C • %.1f°F".format(tempC, tempC * 9 / 5 + 32))
        InfoRow(Icons.Default.Bolt, "Voltage & Current", "%.2f V • %d mA".format(volt, cur))
        InfoRow(Icons.Default.Favorite, "Health & Chemistry", health + " • " + (bi.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "?"))
        InfoRow(Icons.Default.BatteryFull, "Charge", "$cnt mAh" + if (cycles >= 0) " • $cycles cycles" else "")
    }
    @Suppress("UNUSED_VARIABLE") val keep = refresh
    Spacer(Modifier.height(16.dp))
}

@Composable
fun UpdatesPage() {
    val ctx = LocalContext.current
    Text("Updates", Modifier.padding(top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.displaySmall)
    InfoRow(Icons.Default.Info, "Installed version", Updater.installedName(ctx))
    SCard {
        Text("GitHub releases", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(Prefs.repo, { Prefs.repo = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Repo (owner/name)") }, placeholder = { Text("xrkml94-sys/IslandXD") })
        OutlinedTextField(Prefs.token, { Prefs.token = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Token (only for a private repo)") }, visualTransformation = PasswordVisualTransformation())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ Updater.check(ctx) }, enabled = !Updater.busy) { Text("Check for updates") }
            if (Updater.available)
                Button({ Updater.install(ctx) }, enabled = !Updater.busy) { Text("Download & install") }
        }
        if (Updater.status.isNotEmpty()) Text(Updater.status, style = MaterialTheme.typography.labelLarge)
        if (Updater.url.isNotBlank())
            TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Updater.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open release page") }
        Text("Publish a GitHub release whose tag is higher than the installed version (e.g. v1.0.1). The build attaches the APK automatically.",
            style = MaterialTheme.typography.labelMedium, color = Color(0xFFB4ACDC))
    }
}
