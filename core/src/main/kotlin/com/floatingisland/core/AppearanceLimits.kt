package com.floatingisland.core

/** Pure range clamping for user-adjustable appearance and layout values. */
object AppearanceLimits {
    const val OPACITY_MIN = 20
    const val OPACITY_MAX = 100
    const val OUTLINE_MIN_DP = 0
    const val OUTLINE_MAX_DP = 4
    const val SPEED_MIN = 0.5f
    const val SPEED_MAX = 2f
    const val AUTO_COLLAPSE_MIN_SEC = 2
    const val AUTO_COLLAPSE_MAX_SEC = 30
    const val DISPLAY_MIN_SEC = 2
    const val DISPLAY_MAX_SEC = 30
    const val BLUR_MIN_DP = 0
    const val BLUR_MAX_DP = 32

    /** Smallest overlay width/height in px when an explicit size is set (0 = derive from cutout). */
    const val MIN_SIZE_PX = 1

    fun coerceSpeed(speed: Float): Float =
        if (speed.isNaN()) 1f else speed.coerceIn(SPEED_MIN, SPEED_MAX)

    /** Corner radius is limited to half the height; a height of 0 (derived) only enforces >= 0. */
    fun coerceCornerRadius(radius: Int, height: Int): Int {
        val lower = radius.coerceAtLeast(0)
        return if (height > 0) lower.coerceAtMost(height / 2) else lower
    }

    fun coerceBlur(radiusDp: Int): Int = radiusDp.coerceIn(BLUR_MIN_DP, BLUR_MAX_DP)

    /**
     * Keeps the overlay fully on screen. Width and height of 0 mean "derive" and stay 0.
     * Offsets are limited so that the rectangle, placed per [LayoutSettings.alignment]
     * around the centre, does not leave the screen.
     */
    fun coerceLayout(layout: LayoutSettings, screenWidth: Int, screenHeight: Int): LayoutSettings {
        val sw = screenWidth.coerceAtLeast(0)
        val sh = screenHeight.coerceAtLeast(0)
        val w = if (layout.width <= 0) 0 else layout.width.coerceIn(MIN_SIZE_PX, maxOf(MIN_SIZE_PX, sw))
        val h = if (layout.height <= 0) 0 else layout.height.coerceIn(MIN_SIZE_PX, maxOf(MIN_SIZE_PX, sh))
        val maxX = ((sw - w) / 2).coerceAtLeast(0)
        val maxY = (sh - h).coerceAtLeast(0)
        return layout.copy(
            width = w,
            height = h,
            offsetX = layout.offsetX.coerceIn(-maxX, maxX),
            offsetY = layout.offsetY.coerceIn(0, maxY),
        )
    }

    fun coerce(settings: Settings): Settings {
        val a = settings.appearance
        return settings.copy(
            appearance = a.copy(
                opacityPercent = a.opacityPercent.coerceIn(OPACITY_MIN, OPACITY_MAX),
                outlineDp = a.outlineDp.coerceIn(OUTLINE_MIN_DP, OUTLINE_MAX_DP),
                cornerRadiusDp = a.cornerRadiusDp.coerceAtLeast(0),
                animSpeed = coerceSpeed(a.animSpeed),
                autoCollapseSec = a.autoCollapseSec.coerceIn(AUTO_COLLAPSE_MIN_SEC, AUTO_COLLAPSE_MAX_SEC),
            ),
            notifications = settings.notifications.copy(
                displaySec = settings.notifications.displaySec.coerceIn(DISPLAY_MIN_SEC, DISPLAY_MAX_SEC),
            ),
        )
    }
}

data class SpringSpec(val dampingRatio: Float, val stiffness: Float)

object AnimationScale {
    // Values match Compose DampingRatioNoBouncy / MediumBouncy and StiffnessMediumLow / Medium / High.
    private const val NO_BOUNCY = 1f
    private const val MEDIUM_BOUNCY = 0.5f
    private const val STIFFNESS_MEDIUM_LOW = 400f
    private const val STIFFNESS_MEDIUM = 1500f
    private const val STIFFNESS_HIGH = 10_000f

    /** `baseMs / coerce(speed)`, rounded. */
    fun scaledMs(baseMs: Long, speed: Float): Long =
        Math.round(baseMs.toDouble() / AppearanceLimits.coerceSpeed(speed).toDouble())

    fun duration(baseMs: Long, speed: Float): Long = scaledMs(baseMs, speed)

    /** Spring damping ratio for [style]; speed does not change damping. */
    fun damping(style: AnimStyle): Float = when (style) {
        AnimStyle.Smooth, AnimStyle.Snappy -> NO_BOUNCY
        AnimStyle.Bouncy -> MEDIUM_BOUNCY
    }

    /** Spring stiffness for [style], multiplied by the clamped speed factor. */
    fun stiffness(style: AnimStyle, speed: Float): Float {
        val base = when (style) {
            AnimStyle.Smooth -> STIFFNESS_MEDIUM_LOW
            AnimStyle.Bouncy -> STIFFNESS_MEDIUM
            AnimStyle.Snappy -> STIFFNESS_HIGH
        }
        return base * AppearanceLimits.coerceSpeed(speed)
    }

    fun spring(style: AnimStyle, speed: Float): SpringSpec =
        SpringSpec(damping(style), stiffness(style, speed))
}
