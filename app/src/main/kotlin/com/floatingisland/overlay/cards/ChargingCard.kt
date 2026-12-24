package com.floatingisland.overlay.cards

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.floatingisland.R
import com.floatingisland.core.CardContent
import com.floatingisland.core.ChargeSpeed
import com.floatingisland.core.ProgressMath
import com.floatingisland.overlay.rememberSystemAnimationsOff
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private const val BubbleCount = 6

/** Charging card (Requirements 31.5-31.8). Orange while charging, green when full. */
@Composable
internal fun ChargingCard(c: CardContent.Charging, expanded: Boolean, fg: Color) {
    val level = c.levelPercent.coerceIn(0, 100)
    val fraction = ProgressMath.fillFraction(c.levelPercent)
    val accent = if (c.full) AccentGreen else AccentOrange
    val pct = "$level%"

    if (!expanded) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChargingFill(fraction, accent)
            CardText(pct, fg, bold = true)
            CardIcon(R.drawable.ic_bolt_fill, accent, size = 16.dp)
            Spacer(Modifier.weight(1f))
        }
        return
    }

    val powerW = c.powerMw?.let { it / 1000f }
    val title = when {
        c.full -> "Fully charged"
        powerW == null -> "Charging"
        else -> when (ChargeSpeed.of(powerW)) {
            ChargeSpeed.Fast -> "Fast charging"
            ChargeSpeed.Slow -> "Slow charging"
            ChargeSpeed.Normal -> "Charging"
        }
    }
    // Values are hidden entirely when power is unknown.
    val detail = powerW?.let { w ->
        val volts = c.voltageMv?.let { v -> String.format(Locale.US, " • %.1f V", v / 1000f) } ?: ""
        String.format(Locale.US, "%.1f W", w) + volts
    }

    Box(Modifier.fillMaxSize()) {
        ChargingWaves(fraction, accent, Modifier.fillMaxSize())
        Row(
            Modifier.fillMaxSize().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                CardText(title, fg, size = 15.sp, bold = true)
                if (detail != null) CardText(detail, fg.copy(alpha = 0.7f))
            }
            CardIcon(R.drawable.ic_bolt_fill, accent, size = 22.dp)
            CardText(pct, fg, size = 34.sp, bold = true)
        }
    }
}

/** Two sine layers drifting in opposite directions at the level height, plus rising bubbles. */
@Composable
private fun ChargingWaves(fraction: Float, accent: Color, modifier: Modifier) {
    val animationsOff = rememberSystemAnimationsOff()
    val t = rememberInfiniteTransition(label = "chargeWaves")
    val p1 by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart), label = "wave1",
    )
    val p2 by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(4600, easing = LinearEasing), RepeatMode.Restart), label = "wave2",
    )
    val pb by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(5000, easing = LinearEasing), RepeatMode.Restart), label = "bubbles",
    )
    val phase1 = if (animationsOff) 0f else p1
    val phase2 = if (animationsOff) 0f else p2

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val top = h * (1f - fraction.coerceIn(0f, 1f))
        val amp = h * 0.05f

        fun layer(phase: Float, direction: Float, alpha: Float, wavelength: Float) {
            val path = Path()
            path.moveTo(0f, h)
            var x = 0f
            while (x <= w) {
                val y = top + amp * sin((x / wavelength + direction * phase) * 2f * PI.toFloat())
                path.lineTo(x, y)
                x += 4f
            }
            path.lineTo(w, h)
            path.close()
            drawPath(path, accent.copy(alpha = alpha))
        }
        layer(phase1, 1f, 0.28f, w * 0.7f)
        layer(phase2, -1f, 0.20f, w * 0.5f)

        if (!animationsOff && fraction > 0.02f) {
            val depth = h - top
            for (i in 0 until BubbleCount) {
                val seed = (i * 0.618034f) % 1f
                val local = (pb + seed) % 1f
                val bx = w * (0.08f + 0.84f * ((i * 0.37f + 0.11f) % 1f))
                val by = h - depth * local
                val r = 2.5f + 3f * ((i * 0.53f) % 1f)
                drawCircle(Color.White.copy(alpha = 0.35f * (1f - local)), radius = r, center = Offset(bx, by))
            }
        }
    }
}
