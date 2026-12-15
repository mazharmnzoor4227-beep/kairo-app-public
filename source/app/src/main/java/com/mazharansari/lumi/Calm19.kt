package com.mazharansari.lumi

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** v1.9 home hero: the Lumi mark at 44dp with a very slow, low-alpha indigo breathing glow. */
@Composable
fun LumiHero(modifier: Modifier = Modifier) {
    val c = Coral
    val inf = rememberInfiniteTransition(label = "hero")
    val b by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
    Box(modifier.size(132.dp).drawBehind {
        val r = size.minDimension / 2f * (0.72f + 0.16f * b)
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.10f + 0.06f * b), Color.Transparent), center, r), r, center)
    }, contentAlignment = Alignment.Center) { LumiMark(44.dp) }
}
