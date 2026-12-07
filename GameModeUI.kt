package com.islandx

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun tempColor(t: Float) = when {
    t >= 42f -> Color(0xFFFF453A)   // hot
    t >= 38f -> Color(0xFFFFB020)   // warm
    else -> Color(0xFF30D158)       // ok
}

/**
 * Show this INSTEAD of the normal island while GameMode.active is true:
 *   if (GameMode.active) GameModeIsland() else NormalIsland()
 * Tap the droplet to open the stats, tap the card to close it.
 */
@Composable
fun GameModeIsland(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        FpsMeter.start()
        try { GameMode.sampler(ctx) { open } } finally { FpsMeter.stop() }
    }

    val noRipple = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .animateContentSize()
            .clip(if (open) RoundedCornerShape(22.dp) else CircleShape)
            .background(Color.Black)
            .clickable(interactionSource = noRipple, indication = null) { open = !open },
        contentAlignment = Alignment.Center
    ) {
        if (!open) {
            Box(Modifier.padding(6.dp).size(12.dp).clip(CircleShape).background(tempColor(GameMode.temp)))
        } else {
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Stat("TEMP", "${"%.1f".format(GameMode.temp)}°", tempColor(GameMode.temp))
                Stat("BAT", "${GameMode.battery}%" + if (GameMode.charging) "⚡" else "", Color.White)
                Stat("CPU", if (GameMode.cpu < 0) "N/A" else "${GameMode.cpu}%", Color.White)
                Stat("FPS", "${GameMode.fps}", Color(0xFF30D158))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(value, style = TextStyle(color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold))
        BasicText(label, style = TextStyle(color = Color(0xFF8E8E93), fontSize = 9.sp))
    }
}
