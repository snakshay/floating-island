package com.floatingisland.core

/** Plain pixel rectangle. [right] and [bottom] are exclusive. */
data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class IntSize(val width: Int, val height: Int)

enum class DisplayOrientation { Portrait, Landscape }

/** Picks the layout saved for [orientation] (Requirements 1.5, 1.6). */
fun Settings.forOrientation(orientation: DisplayOrientation): LayoutSettings =
    when (orientation) {
        DisplayOrientation.Portrait -> layoutPortrait
        DisplayOrientation.Landscape -> layoutLandscape
    }

object IslandLayout {
    /**
     * Computes the island rectangle in screen pixels (Requirements 1.1, 1.2, 1.7).
     *
     * Size: settings width/height, or the cutout size when 0. Without a cutout the default is
     * a quarter of the screen width and a height of screenWidth/14 (at least 1).
     * Alignment: the island's left, center or right edge lines up with the same edge of the
     * cutout (or of the full-width top strip when there is no cutout). Then offsets apply and
     * the result is clamped so the rectangle lies fully inside the screen.
     */
    fun compute(screen: IntSize, cutout: IntRect?, settings: LayoutSettings): IntRect {
        val sw = maxOf(screen.width, 1)
        val sh = maxOf(screen.height, 1)
        val validCutout = cutout?.takeIf { it.width > 0 && it.height > 0 }

        val defaultW = validCutout?.width ?: (sw / 4)
        val defaultH = validCutout?.height ?: (sw / 14)
        val w = (if (settings.width > 0) settings.width else defaultW).coerceIn(1, sw)
        val h = (if (settings.height > 0) settings.height else defaultH).coerceIn(1, sh)

        val anchor = validCutout ?: IntRect(0, 0, sw, h)
        val baseX: Long = when (settings.alignment) {
            Alignment.Left -> anchor.left.toLong()
            Alignment.Center -> anchor.left.toLong() + (anchor.width - w) / 2
            Alignment.Right -> anchor.right.toLong() - w
        }
        val baseY: Long = anchor.top.toLong() + (anchor.height - h) / 2

        val x = (baseX + settings.offsetX).coerceIn(0L, (sw - w).toLong()).toInt()
        val y = (baseY + settings.offsetY).coerceIn(0L, (sh - h).toLong()).toInt()
        return IntRect(x, y, x + w, y + h)
    }
}
