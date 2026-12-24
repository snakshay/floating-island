package com.floatingisland.overlay.cards

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.floatingisland.core.ContentColor
import com.floatingisland.core.GlassTint

/** Neutral tint used when a card has no accent color. */
private const val NEUTRAL_TINT: Int = 0xFF1C1C1E.toInt()

/** Edge length in px of the downscaled artwork used on API 29 and 30. */
private const val FALLBACK_ARTWORK_PX = 16

/** Content color (white or black) chosen for the current glass tint. */
val LocalGlassContentColor = compositionLocalOf { Color.White }

/**
 * A translucent glass surface: tint at [GlassTint.alpha], a white 8% to 0% highlight gradient,
 * an edge, and an optional blurred artwork underlay (Requirements 33.2 to 33.8).
 *
 * @param accent ARGB accent color, or null for the neutral `#1C1C1E` tint.
 * @param opacityPercent opacity setting, 20 to 100.
 * @param outlineDp edge width when above 0; otherwise a 1 dp edge at 20% alpha.
 * @param artwork optional artwork drawn under the tint.
 * @param content receives [LocalGlassContentColor] set to white or black via [ContentColor.on].
 */
@Composable
fun GlassCard(
    accent: Int?,
    opacityPercent: Int,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    outlineDp: Int = 0,
    artwork: Bitmap? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val tint = accent ?: NEUTRAL_TINT
    val contentArgb = ContentColor.on(tint or (0xFF shl 24))
    val contentColor = Color(contentArgb)
    val tintColor = Color(tint or (0xFF shl 24)).copy(alpha = GlassTint.alpha(opacityPercent))
    val shape = RoundedCornerShape(cornerRadius.coerceAtLeast(0.dp))
    val edge = if (outlineDp > 0) outlineDp.dp else 1.dp
    val edgeAlpha = if (outlineDp > 0) 1f else 0.2f
    val highlight = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0f)),
    )

    Box(
        modifier
            .clip(shape)
            .border(edge, contentColor.copy(alpha = edgeAlpha), shape),
    ) {
        // Artwork sits under the tint so the tint still controls legibility.
        if (artwork != null) ArtworkUnderlay(artwork)
        Box(Modifier.matchParentSize().background(tintColor).background(highlight))
        CompositionLocalProvider(LocalGlassContentColor provides contentColor) { content() }
    }
}

@Composable
private fun BoxScope.ArtworkUnderlay(artwork: Bitmap) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val image = remember(artwork) { artwork.asImageBitmap() }
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().blur(40.dp),
        )
    } else {
        // API 29 and 30 have no RenderEffect: stretch a tiny bitmap up so bilinear filtering blurs it.
        val small = remember(artwork) {
            Bitmap.createScaledBitmap(artwork, FALLBACK_ARTWORK_PX, FALLBACK_ARTWORK_PX, true).asImageBitmap()
        }
        Image(
            bitmap = small,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = Modifier.matchParentSize(),
        )
    }
}
