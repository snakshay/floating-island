package com.floatingisland.overlay.cards

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.floatingisland.overlay.rememberSystemAnimationsOff

/** Animated equaliser bars for the Media card (Requirement 6.2). Static when paused or animations are off. */
@Composable
internal fun PlaybackBars(playing: Boolean, color: Color, modifier: Modifier = Modifier.size(18.dp)) {
    val animationsOff = rememberSystemAnimationsOff()
    val running = playing && !animationsOff
    val t = rememberInfiniteTransition(label = "bars")
    val phases = listOf(0, 150, 300, 450).map { offset ->
        t.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = 600, delayMillis = 0, easing = LinearEasing),
                RepeatMode.Reverse,
                initialStartOffset = androidx.compose.animation.core.StartOffset(offset),
            ),
            label = "bar$offset",
        )
    }
    Canvas(modifier) {
        val n = phases.size
        val gap = size.width * 0.12f
        val barW = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val f = if (running) phases[i].value else if (playing) 0.6f else 0.3f
            val h = size.height * f
            drawRoundRect(
                color,
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f),
            )
        }
    }
}

/** Battery outline with a fill that follows [fraction] (Requirement 7.2). */
@Composable
internal fun ChargingFill(fraction: Float, color: Color, modifier: Modifier = Modifier.size(width = 28.dp, height = 14.dp)) {
    val f = fraction.coerceIn(0f, 1f)
    Canvas(modifier) {
        val stroke = size.height * 0.12f
        val nubW = size.width * 0.08f
        val bodyW = size.width - nubW
        val radius = CornerRadius(size.height * 0.25f)
        drawRoundRect(
            color.copy(alpha = 0.9f),
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(bodyW - stroke, size.height - stroke),
            cornerRadius = radius,
            style = Stroke(stroke),
        )
        drawRoundRect(
            color,
            topLeft = Offset(size.width - nubW, size.height * 0.3f),
            size = Size(nubW, size.height * 0.4f),
            cornerRadius = CornerRadius(nubW / 2f),
        )
        val inset = stroke * 1.8f
        val fillW = (bodyW - inset * 2) * f
        if (fillW > 0f) {
            drawRoundRect(
                color,
                topLeft = Offset(inset, inset),
                size = Size(fillW, size.height - inset * 2),
                cornerRadius = CornerRadius(radius.x * 0.5f),
            )
        }
    }
}

/** Pulsing record dot (Requirement 11.2). Static when system animations are off. */
@Composable
internal fun RecordingPulse(color: Color, modifier: Modifier = Modifier.size(18.dp)) {
    val animationsOff = rememberSystemAnimationsOff()
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseP",
    )
    val phase = if (animationsOff) 0f else p
    Canvas(modifier) {
        val c = center
        val dot = size.minDimension * 0.28f
        val maxR = size.minDimension / 2f
        val w = size.minDimension * 0.06f
        if (animationsOff) {
            // Static image: dot with a fixed thin ring.
            drawCircle(color.copy(alpha = 0.5f), radius = maxR - w, center = c, style = Stroke(w))
        } else {
            // Two pulsing rings, half a cycle apart.
            for (shift in floatArrayOf(0f, 0.5f)) {
                val ph = (phase + shift) % 1f
                drawCircle(
                    color.copy(alpha = (1f - ph) * 0.7f),
                    radius = dot + (maxR - w - dot) * ph,
                    center = c,
                    style = Stroke(w),
                )
            }
        }
        drawCircle(color, radius = dot, center = c)
    }
}

/** Progress ring for transfers (Requirements 9.3, 9.4). Spins while indeterminate, shows a check when done. */
@Composable
internal fun TransferRing(
    fraction: Float,
    indeterminate: Boolean,
    done: Boolean,
    color: Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    val animationsOff = rememberSystemAnimationsOff()
    val t = rememberInfiniteTransition(label = "ring")
    val spin by t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
        label = "ringSpin",
    )
    Canvas(modifier) {
        val w = size.minDimension * 0.14f
        val inset = w / 2f
        val arcSize = Size(size.width - w, size.height - w)
        val topLeft = Offset(inset, inset)
        drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
        when {
            done -> {
                drawArc(color, 0f, 360f, false, topLeft, arcSize, style = Stroke(w))
                val check = Path().apply {
                    moveTo(size.width * 0.30f, size.height * 0.52f)
                    lineTo(size.width * 0.45f, size.height * 0.66f)
                    lineTo(size.width * 0.72f, size.height * 0.36f)
                }
                drawPath(check, color, style = Stroke(w, cap = StrokeCap.Round))
            }
            indeterminate -> {
                // Gradient sweep ring: the tail fades into the head. Static when animations are off.
                val start = if (animationsOff) -90f else spin - 90f
                sweepArc(color, start, 100f, topLeft, arcSize, w)
            }
            else -> sweepArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), topLeft, arcSize, w)
        }
    }
}

/** Arc starting at [startAngle] whose stroke is a sweep gradient from faint tail to solid head. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.sweepArc(
    color: Color,
    startAngle: Float,
    sweep: Float,
    topLeft: Offset,
    arcSize: Size,
    strokeWidth: Float,
) {
    if (sweep <= 0.5f) return
    val end = (sweep / 360f).coerceIn(0.01f, 1f)
    val brush = Brush.sweepGradient(
        0f to color.copy(alpha = 0.3f),
        end to color,
        1f to color,
        center = center,
    )
    rotate(startAngle, pivot = center) {
        drawArc(brush, 0f, sweep, false, topLeft, arcSize, style = Stroke(strokeWidth, cap = StrokeCap.Round))
    }
}

/**
 * Thin horizontal bar. When [onSeek] is set a tap reports the tapped fraction (0..1).
 */
@Composable
internal fun LinearFill(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    thickness: Dp = 4.dp,
    onSeek: ((Float) -> Unit)? = null,
) {
    var m = modifier.fillMaxWidth().height(if (onSeek != null) thickness + 12.dp else thickness)
    if (onSeek != null) {
        m = m.pointerInput(onSeek) {
            detectTapGestures { pos -> onSeek((pos.x / size.width.toFloat()).coerceIn(0f, 1f)) }
        }
    }
    Canvas(m) {
        val h = thickness.toPx()
        val y = (size.height - h) / 2f
        drawRoundRect(color.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, Offset(0f, y), Size(w, h), CornerRadius(h / 2f))
    }
}
