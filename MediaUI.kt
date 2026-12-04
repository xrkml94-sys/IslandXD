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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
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
        Text(fmtMs(pos), color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).height(14.dp), contentAlignment = Alignment.Center) {
            if (Prefs.wavyScrub && m.playing) WavyBar(frac)
            else LinearProgressIndicator({ frac }, Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = Color(Prefs.accent), trackColor = Color.White.copy(alpha = .2f))
        }
        Spacer(Modifier.width(8.dp))
        Text(fmtMs(m.duration), color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun WavyBar(frac: Float) {
    val inf = rememberInfiniteTransition(label = "wave")
    val phase by inf.animateFloat(0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "ph")
    val color = Color(Prefs.accent)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val mid = size.height / 2
        val sw = 3.dp.toPx()
        drawLine(Color.White.copy(alpha = .2f), Offset(0f, mid), Offset(w, mid), strokeWidth = sw, cap = StrokeCap.Round)
        val end = w * frac
        val path = Path()
        path.moveTo(0f, mid)
        var px = 0f
        while (px <= end) {
            path.lineTo(px, mid + sin(px / 9.dp.toPx() + phase) * 3.dp.toPx())
            px += 3f
        }
        drawPath(path, color, style = Stroke(width = sw, cap = StrokeCap.Round))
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
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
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
    val shape = if (Prefs.vinyl) CircleShape else RoundedCornerShape(Prefs.artCorner.dp)
    val mod = Modifier.size(50.dp).clip(shape)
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, align), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ m.prev?.invoke() }, Modifier.size((44 * s).dp)) {
            Icon(Icons.Default.SkipPrevious, null, Modifier.size((26 * s).dp), tint = Color.White)
        }
        IconButton({ m.toggle?.invoke() }, Modifier.size((52 * s).dp).background(Color.White.copy(alpha = .14f), CircleShape)) {
            Icon(if (m.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size((30 * s).dp), tint = Color.White)
        }
        IconButton({ m.next?.invoke() }, Modifier.size((44 * s).dp)) {
            Icon(Icons.Default.SkipNext, null, Modifier.size((26 * s).dp), tint = Color.White)
        }
    }
}
