package com.islandx

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp

private val CardW = 270.dp
private val CardH = 52.dp
private val DotBox = 26.dp

private fun tempColor(t: Float) = when {
    t >= 42f -> Color(0xFFFF453A)   // hot
    t >= 38f -> Color(0xFFFFB020)   // warm
    else -> Color(0xFF30D158)       // ok
}

/**
 * Shown INSTEAD of the normal island while GameMode.active is true.
 * Tap the droplet to open the stats, tap again to close.
 *
 * Smoothness: the window size never changes (fixed box). Only one animated number (expand 0..1) drives the
 * pill size, corner radius and content fade, and it is read in layout/draw phases, so nothing recomposes per frame.
 */
@Composable
fun GameModeIsland(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        shown = true
        FpsMeter.start()
        try { GameMode.sampler(ctx) { open } } finally { FpsMeter.stop() }
    }

    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()

    val expand = animateFloatAsState(
        if (open) 1f else 0f,
        spring(dampingRatio = 0.82f, stiffness = 300f), label = "expand"
    )
    val appear = animateFloatAsState(
        if (shown) 1f else 0f,
        spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow), label = "appear"
    )
    val press = animateFloatAsState(
        if (pressed) 0.94f else 1f,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), label = "press"
    )
    val dotColor by animateColorAsState(tempColor(GameMode.temp), tween(700), label = "dotColor")

    // Fixed-size host box: the overlay window does not resize while animating (that is what made it look jerky).
    Box(modifier.size(CardW + 20.dp, CardH + 12.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .graphicsLayer {
                    val s = appear.value * press.value
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
                .layout { m, _ ->
                    val p = expand.value
                    val w = lerp(DotBox.roundToPx(), CardW.roundToPx(), p).coerceAtLeast(1)
                    val h = lerp(DotBox.roundToPx(), CardH.roundToPx(), p).coerceAtLeast(1)
                    val pl = m.measure(Constraints.fixed(w, h))
                    layout(w, h) { pl.place(0, 0) }
                }
                .drawBehind { drawRoundRect(Color.Black, cornerRadius = CornerRadius(size.height / 2f)) }
                .clipToBounds()
                .clickable(interactionSource = src, indication = null) { open = !open },
            contentAlignment = Alignment.Center
        ) {
            // droplet dot (fades out as the pill opens)
            Box(
                Modifier
                    .graphicsLayer { alpha = (1f - expand.value * 2f).coerceIn(0f, 1f) }
                    .size(12.dp)
                    .background(dotColor, CircleShape)
            )
            // stats (fade in during the second half of the opening)
            Box(
                Modifier
                    .requiredWidth(CardW)
                    .graphicsLayer { alpha = ((expand.value - 0.45f) / 0.55f).coerceIn(0f, 1f) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Stat("TEMP", "${"%.1f".format(GameMode.temp)}°", dotColor)
                    Stat("BAT", "${GameMode.battery}%" + if (GameMode.charging) "⚡" else "", Color.White)
                    Stat("CPU", if (GameMode.cpu < 0) "N/A" else "${GameMode.cpu}%", Color.White)
                    Stat("FPS", "${GameMode.fps}", Color(0xFF30D158))
                }
            }
        }
    }
}

/** Fixed width + tabular digits so numbers changing never shift the layout. */
@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column(Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            value,
            style = TextStyle(
                color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, fontFeatureSettings = "tnum"
            ),
            maxLines = 1
        )
        BasicText(label, style = TextStyle(color = Color(0xFF8E8E93), fontSize = 9.sp), maxLines = 1)
    }
}
