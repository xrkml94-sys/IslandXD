package com.islandx

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

private fun fmtMs(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** The expanded media player. Fully driven by Prefs (layer order, alignment, backgrounds, vinyl, lyrics...). */
@Composable
fun MediaCard(m: MediaInfo, now: Long, modifier: Modifier = Modifier) {
    @Suppress("UNUSED_VARIABLE") val tickKey = now
    val pos = if (m.playing) m.position + (SystemClock.elapsedRealtime() - m.stamp) else m.position
    Box(modifier.fillMaxSize()) {
        val art = m.art
        if (art != null && (Prefs.fullCover || Prefs.blurBg)) {
            val blurMod = if (Prefs.blurBg) Modifier.blur(28.dp, BlurredEdgeTreatment.Unbounded) else Modifier
            Image(art.asImageBitmap(), null, Modifier.matchParentSize().then(blurMod),
                contentScale = ContentScale.Crop, alpha = if (Prefs.fullCover) 0.6f else 0.45f)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .15f), Color.Black.copy(alpha = .65f)))))
        }
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            for (k in Prefs.layerList()) {
                when (k) {
                    "slider" -> if (Prefs.mediaProgress) Scrubber(m, pos)
                    "cover" -> CoverRow(m, pos)
                    "controls" -> Controls(m)
                }
            }
        }
    }
}

@Composable
private fun Scrubber(m: MediaInfo, pos: Long) {
    val frac = if (m.duration > 0) (pos.toFloat() / m.duration).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(fmtMs(pos), Modifier.widthIn(min = 34.dp), color = Color.White.copy(alpha = .75f), maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).height(20.dp), contentAlignment = Alignment.Center) {
            if (Prefs.wavyScrub) WavyBar(frac, m.playing)
            else LinearProgressIndicator({ frac }, Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .2f))
        }
        Spacer(Modifier.width(8.dp))
        Text(fmtMs(m.duration), Modifier.widthIn(min = 34.dp), color = Color.White.copy(alpha = .75f), maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelSmall)
    }
}

/** Material-style wavy progress: wavy played part, straight remaining track, round thumb. Straight when paused. */
@Composable
private fun WavyBar(frac: Float, playing: Boolean) {
    val inf = rememberInfiniteTransition(label = "wave")
    val phase by inf.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "ph")
    val color = Color(Prefs.accent)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val mid = size.height / 2
        val sw = 3.dp.toPx()
        val amp = if (playing) 2.5.dp.toPx() else 0f
        val len = 16.dp.toPx()
        val edge = 12.dp.toPx()
        val gap = 5.dp.toPx()
        val x = sw + (w - 2 * sw) * frac            // thumb centre
        if (x + gap < w)
            drawLine(Color.White.copy(alpha = .25f), Offset(x + gap, mid), Offset(w - sw / 2, mid), strokeWidth = sw, cap = StrokeCap.Round)
        val end = x - gap
        if (end > 0f) {
            val path = Path()
            var px = 0f
            var first = true
            while (px <= end) {
                val ramp = (px / edge).coerceIn(0f, 1f) * ((end - px) / edge).coerceIn(0f, 1f)
                val y = mid + sin(px / len * 2f * Math.PI.toFloat() + phase) * amp * ramp
                if (first) { path.moveTo(px, y); first = false } else path.lineTo(px, y)
                px += 2f
            }
            drawPath(path, color, style = Stroke(width = sw, cap = StrokeCap.Round))
        }
        drawLine(color, Offset(x, mid - 7.dp.toPx()), Offset(x, mid + 7.dp.toPx()), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
    }
}

@Composable
private fun CoverRow(m: MediaInfo, pos: Long) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (Prefs.mediaArt) { Cover(m); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(m.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(m.artist, color = Color.White.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            val line = if (Prefs.karaoke) Lyrics.current(pos) else ""
            if (line.isNotEmpty())
                Text(line, color = Color(Prefs.accent), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = (12 * Prefs.lyricSize).sp, fontWeight = FontWeight.Bold)
        }
        if (Prefs.albumEq) EqBars(m.playing)
    }
}

@Composable
private fun Cover(m: MediaInfo) {
    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        if (Prefs.ambientWave && m.playing) AmbientGlow()
        if (Prefs.vinyl && m.playing) VinylArt(m) else StaticArt(m, 0f)
    }
}

@Composable
private fun AmbientGlow() {
    val inf = rememberInfiniteTransition(label = "glow")
    val s by inf.animateFloat(1f, 1.28f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "gs")
    Box(Modifier.size(52.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = 0.35f }.background(Color(Prefs.accent), CircleShape))
}

@Composable
private fun VinylArt(m: MediaInfo) {
    val inf = rememberInfiniteTransition(label = "vinyl")
    val rot by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(8000, easing = LinearEasing)), label = "rot")
    Box(Modifier.graphicsLayer { rotationZ = rot }) { StaticArt(m, 0f) }
}

@Composable
private fun StaticArt(m: MediaInfo, @Suppress("UNUSED_PARAMETER") unused: Float) {
    val shape = when {
        Prefs.vinyl -> CircleShape
        Prefs.shape == 1 -> RoundedCornerShape(Prefs.artCorner.dp)   // squircle keeps the custom corner radius
        else -> Shapes.of(Prefs.shape)
    }
    val mod = Modifier.size(56.dp).clip(shape)
    val art = m.art
    if (art != null) Image(art.asImageBitmap(), null, mod, contentScale = ContentScale.Crop)
    else Box(mod.background(Color.White.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.MusicNote, null, tint = Color.White)
    }
}

@Composable
private fun Controls(m: MediaInfo) {
    val s = Prefs.ctrlSize
    val align = when (Prefs.ctrlAlign) { 0 -> Alignment.Start; 2 -> Alignment.End; else -> Alignment.CenterHorizontally }
    val fill = Prefs.ctrlAlign == 1                      // centred -> three buttons share the whole row, like the video
    val h = (46 * s).dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, align), verticalAlignment = Alignment.CenterVertically) {
        CtrlButton(Icons.Default.FastRewind, false, fill, h) { m.prev?.invoke() }
        CtrlButton(if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow, true, fill, h) { m.toggle?.invoke() }
        CtrlButton(Icons.Default.FastForward, false, fill, h) { m.next?.invoke() }
    }
}

@Composable
private fun RowScope.CtrlButton(icon: androidx.compose.ui.graphics.vector.ImageVector, primary: Boolean, fill: Boolean,
                                h: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val base = if (fill) Modifier.weight(if (primary) 1.35f else 1f) else Modifier.width(if (primary) 84.dp else 60.dp)
    val bg = if (primary) Color(Prefs.accent).copy(alpha = .45f) else Color.White.copy(alpha = .13f)
    Box(base.height(h).clip(Shapes.button()).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size((if (primary) 28 else 24).dp), tint = Color.White)
    }
}
