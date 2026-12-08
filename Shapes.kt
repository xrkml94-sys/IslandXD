package com.islandx

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The "Element shape" choices from Visuals: used for album art, avatars and the media buttons. */
object Shapes {
    val names = listOf("Circle", "Squircle", "Diamond", "Cookie", "Sunny", "Flower")

    /** A closed curve r(t) = R * (1 + a * cos(k * t)): k = number of bumps, a = how deep they are. */
    private fun radial(k: Int, a: Float): Shape = GenericShape { size, _ ->
        val cx = size.width / 2f
        val cy = size.height / 2f
        val base = min(size.width, size.height) / 2f / (1f + a)
        val n = 180
        for (i in 0..n) {
            val t = (2.0 * Math.PI * i / n).toFloat()
            val r = base * (1f + a * cos(k * t))
            val x = cx + r * cos(t)
            val y = cy + r * sin(t)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private val all: List<Shape> = listOf(
        CircleShape,
        RoundedCornerShape(percent = 30),
        radial(4, 0.16f),
        radial(6, 0.07f),
        radial(12, 0.06f),
        radial(8, 0.14f)
    )

    val count: Int get() = all.size

    fun of(i: Int): Shape = all[i.coerceIn(0, all.size - 1)]

    /** Shape for the wide media buttons (a flower in a wide box would look odd, so it stays a rounded rectangle). */
    fun button(): Shape = when (Prefs.shape) {
        0 -> RoundedCornerShape(50)
        1 -> RoundedCornerShape(20.dp)
        else -> RoundedCornerShape(26.dp)
    }
}
