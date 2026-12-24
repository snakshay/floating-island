package com.floatingisland.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object LayoutStepper {
    const val TAP_STEP = 1
    const val HOLD_STEP = 5

    fun step(value: Int, delta: Int, min: Int, max: Int): Int =
        (value + delta).coerceIn(min, max)

    fun canStep(value: Int, delta: Int, min: Int, max: Int): Boolean =
        step(value, delta, min, max) != value

    /** Steps fired while a button is held: none before [timeoutMs], one at it, then one per [intervalMs]. */
    fun stepsForHold(heldMs: Long, timeoutMs: Long = 400, intervalMs: Long = 100): Int =
        if (heldMs < timeoutMs) 0 else (1 + (heldMs - timeoutMs) / intervalMs).toInt()
}

object ChargePower {
    fun watts(currentRaw: Int?, voltageMv: Int?): Float? {
        if (currentRaw == null || voltageMv == null || voltageMv <= 0) return null
        val mag = abs(currentRaw.toLong())
        val amps = if (mag >= 10_000) mag / 1_000_000.0 else mag / 1_000.0
        val w = amps * (voltageMv / 1_000.0)
        if (w < 0.1 || w > 200.0) return null
        return w.toFloat()
    }
}

object ColorMath {
    private fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}

object ContentColor {
    const val WHITE: Int = 0xFFFFFFFF.toInt()
    const val BLACK: Int = 0xFF000000.toInt()

    fun on(tint: Int): Int =
        if (ColorMath.contrast(tint, WHITE) >= ColorMath.contrast(tint, BLACK)) WHITE else BLACK
}

object AccentColor {
    private const val MIN_L = 0.18
    private const val MAX_L = 0.42

    fun from(pixels: IntArray): Int? {
        val counts = HashMap<Int, Int>()
        for (p in pixels) {
            val a = (p ushr 24) and 0xFF
            if (a < 128) continue
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            if (lo > 235) continue      // near white
            if (hi < 20) continue       // near black
            if (hi - lo < 24) continue  // grey
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            counts[key] = (counts[key] ?: 0) + 1
        }
        if (counts.isEmpty()) return null
        var bestKey = -1
        var bestWeight = -1.0
        for ((key, n) in counts) {
            val r = ((key shr 8) and 0xF) * 16 + 8
            val g = ((key shr 4) and 0xF) * 16 + 8
            val b = (key and 0xF) * 16 + 8
            val hi = max(r, max(g, b)).toDouble()
            val lo = min(r, min(g, b)).toDouble()
            val sat = if (hi == 0.0) 0.0 else (hi - lo) / hi
            val w = n * sat
            if (w > bestWeight || (w == bestWeight && key < bestKey)) {
                bestWeight = w
                bestKey = key
            }
        }
        val r = ((bestKey shr 8) and 0xF) * 16 + 8
        val g = ((bestKey shr 4) and 0xF) * 16 + 8
        val b = (bestKey and 0xF) * 16 + 8
        val (h, s, l) = toHsl(r, g, b)
        var light = l.coerceIn(MIN_L, MAX_L)
        var color = fromHsl(h, s, light)
        // Lower lightness until white content is legible (bright hues such as yellow).
        while (ContentColor.on(color) != ContentColor.WHITE && light > 0.02) {
            light -= 0.01
            color = fromHsl(h, s, light)
        }
        return color
    }

    private fun toHsl(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val rf = r / 255.0
        val gf = g / 255.0
        val bf = b / 255.0
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val l = (mx + mn) / 2
        val d = mx - mn
        if (d == 0.0) return Triple(0.0, 0.0, l)
        val s = d / (1 - abs(2 * l - 1))
        val h = when (mx) {
            rf -> ((gf - bf) / d).mod(6.0)
            gf -> (bf - rf) / d + 2
            else -> (rf - gf) / d + 4
        } * 60
        return Triple(h, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Int {
        val c = (1 - abs(2 * l - 1)) * s
        val x = c * (1 - abs((h / 60).mod(2.0) - 1))
        val m = l - c / 2
        val (r, g, b) = when ((h / 60).toInt().coerceIn(0, 5)) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun ch(v: Double) = ((v + m) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}

object GlassTint {
    /** Maps opacity setting 20..100 to alpha 0.55..0.92. */
    fun alpha(opacityPercent: Int): Float {
        val p = opacityPercent.coerceIn(20, 100)
        return 0.55f + (p - 20) / 80f * (0.92f - 0.55f)
    }
}

object ForegroundFilter {
    fun accept(pkg: String?, ownPackage: String, ignored: Set<String>): Boolean =
        !pkg.isNullOrEmpty() && pkg != ownPackage && pkg != "com.android.systemui" && pkg !in ignored
}
