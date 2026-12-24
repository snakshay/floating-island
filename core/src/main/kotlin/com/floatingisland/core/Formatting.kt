package com.floatingisland.core

/** `m:ss` below one hour, `h:mm:ss` from one hour (Requirements 8.2, 12.4). */
object DurationFormat {
    fun format(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) {
            "$h:${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
        } else {
            "$m:${sec.toString().padStart(2, '0')}"
        }
    }

    /** Parses `m:ss` or `h:mm:ss`. Returns null for malformed text. */
    fun parse(text: String): Long? {
        val parts = text.split(":")
        if (parts.size !in 2..3) return null
        if (parts.any { it.isEmpty() || it.length > 9 || !it.all { c -> c in '0'..'9' } }) return null
        val nums = parts.map { it.toLong() }
        return if (parts.size == 2) {
            if (parts[1].length != 2 || nums[1] > 59) return null
            nums[0] * 60 + nums[1]
        } else {
            if (parts[1].length != 2 || parts[2].length != 2 || nums[1] > 59 || nums[2] > 59) return null
            nums[0] * 3600 + nums[1] * 60 + nums[2]
        }
    }
}

/** Conversions that always stay in range (Requirements 7.2, 9.3, 14.2). */
object ProgressMath {
    /** Integer percent 0..100. Non-positive max yields 0. */
    fun percent(progress: Int, max: Int): Int {
        if (max <= 0) return 0
        val p = progress.toLong().coerceIn(0L, max.toLong())
        return (p * 100 / max).toInt()
    }

    /** Battery level 0..100 mapped to 0f..1f. */
    fun fillFraction(level: Int): Float = level.coerceIn(0, 100) / 100f

    /** Maps a slider fraction to a stream index in [min, max]. */
    fun volumeIndex(fraction: Float, min: Int, max: Int): Int {
        if (max <= min) return min
        val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        val idx = min + Math.round(f.toDouble() * (max - min)).toInt()
        return idx.coerceIn(min, max)
    }
}

/** Playback position extrapolation (Requirement 6.5). */
object MediaPosition {
    fun at(nowMs: Long, content: CardContent.Media): Long {
        val upper = content.durationMs.coerceAtLeast(0L)
        val base = content.positionMs
        val pos = if (content.playing) {
            val elapsed = (nowMs - content.positionUpdatedAtMs).coerceAtLeast(0L)
            base + (elapsed * content.speed.toDouble()).toLong()
        } else {
            base
        }
        return pos.coerceIn(0L, upper)
    }
}
