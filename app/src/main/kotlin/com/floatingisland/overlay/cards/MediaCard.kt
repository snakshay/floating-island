package com.floatingisland.overlay.cards

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.floatingisland.R
import com.floatingisland.core.CardContent
import com.floatingisland.core.DurationFormat
import com.floatingisland.core.MediaPosition
import com.floatingisland.overlay.rememberSystemAnimationsOff
import com.floatingisland.sources.ArtworkStore
import kotlin.random.Random

private val DefaultAccent = AccentGreen

private fun accentOf(c: CardContent.Media): Color =
    c.accentColor?.let { Color(it or (0xFF shl 24)) } ?: DefaultAccent

/**
 * Media Card (Requirements 32.3 to 32.7).
 *
 * Compact: artwork thumbnail and an accent-tinted equaliser. Expanded: a [GlassCard] with the
 * artwork underlay, a seek bar, elapsed and remaining time, and filled transport buttons.
 */
@Composable
internal fun MediaCard(
    c: CardContent.Media,
    expanded: Boolean,
    fg: Color,
    callbacks: CardCallbacks,
    opacityPercent: Int = 100,
    cornerRadius: Dp = 20.dp,
    outlineDp: Int = 0,
) {
    val artwork = ArtworkStore.get(c.artworkKey)
    val accent = accentOf(c)
    if (!expanded) {
        MediaCompact(c, artwork, accent, fg)
        return
    }
    GlassCard(
        accent = c.accentColor,
        opacityPercent = opacityPercent,
        cornerRadius = cornerRadius,
        modifier = Modifier.fillMaxSize(),
        outlineDp = outlineDp,
        artwork = artwork,
    ) {
        MediaExpanded(c, artwork, accent, LocalGlassContentColor.current, callbacks)
    }
}

@Composable
private fun MediaCompact(c: CardContent.Media, artwork: Bitmap?, accent: Color, fg: Color) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ArtworkThumb(artwork, fg, Modifier.size(24.dp), RoundedCornerShape(6.dp))
        Box(Modifier.weight(1f))
        MediaEqualiser(c.playing, accent, Modifier.size(18.dp))
    }
}

@Composable
private fun MediaExpanded(
    c: CardContent.Media,
    artwork: Bitmap?,
    accent: Color,
    fg: Color,
    callbacks: CardCallbacks,
) {
    var dragFraction by remember(c.artworkKey, c.title) { mutableStateOf<Float?>(null) }
    val now by rememberNowMs(active = c.playing && dragFraction == null, intervalMs = 500L)
    val duration = c.durationMs.coerceAtLeast(0L)
    val livePos = MediaPosition.at(now, c)
    val liveFraction = if (duration > 0) livePos.toFloat() / duration else 0f
    val shownFraction = dragFraction ?: liveFraction
    val shownPos = if (duration > 0) (shownFraction * duration).toLong() else livePos
    val remaining = (duration - shownPos).coerceAtLeast(0L)

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ArtworkThumb(artwork, fg, Modifier.size(56.dp), RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f)) {
                CardText(c.title.ifBlank { "Media" }, fg, size = 16.sp, bold = true)
                if (c.artist.isNotBlank()) CardText(c.artist, fg.copy(alpha = 0.7f))
            }
            MediaEqualiser(c.playing, accent, Modifier.size(20.dp))
        }
        SeekBar(
            fraction = shownFraction,
            color = fg,
            canSeek = c.canSeek && duration > 0,
            onDrag = { dragFraction = it },
            onRelease = { f ->
                dragFraction = null
                callbacks.onSeekTo((f * duration).toLong())
            },
            onCancel = { dragFraction = null },
        )
        Row(Modifier.fillMaxWidth()) {
            CardText(DurationFormat.format(shownPos / 1000), fg.copy(alpha = 0.7f), size = 11.sp)
            Box(Modifier.weight(1f))
            if (duration > 0) {
                CardText("-" + DurationFormat.format(remaining / 1000), fg.copy(alpha = 0.7f), size = 11.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            RoundButton(R.drawable.ic_skip_previous_fill, "Previous", Color.Transparent, fg, callbacks.onPrevious, size = 44.dp)
            RoundButton(
                if (c.playing) R.drawable.ic_pause_fill else R.drawable.ic_play_arrow_fill,
                if (c.playing) "Pause" else "Play",
                Color.White, Color.Black, callbacks.onPlayPause,
                modifier = Modifier.padding(horizontal = 12.dp), size = 56.dp,
            )
            RoundButton(R.drawable.ic_skip_next_fill, "Next", Color.Transparent, fg, callbacks.onNext, size = 44.dp)
        }
    }
}

/** Artwork cropped to [shape], or a music-note placeholder when there is none (Requirement 32.7). */
@Composable
private fun ArtworkThumb(artwork: Bitmap?, fg: Color, modifier: Modifier, shape: RoundedCornerShape) {
    Box(modifier.clip(shape).background(fg.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        if (artwork != null) {
            val image = remember(artwork) { artwork.asImageBitmap() }
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            CardIcon(R.drawable.ic_music_note_fill, fg.copy(alpha = 0.8f), size = 20.dp)
        }
    }
}

/**
 * Seek bar. Keeps the dragged position locally and reports it once on release. With [canSeek]
 * false it is a progress-only bar with no gestures (Requirement 32.5).
 */
@Composable
private fun SeekBar(
    fraction: Float,
    color: Color,
    canSeek: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: (Float) -> Unit,
    onCancel: () -> Unit,
) {
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val cancel by rememberUpdatedState(onCancel)
    val latest by rememberUpdatedState(fraction)
    var m = Modifier.fillMaxWidth().height(if (canSeek) 24.dp else 6.dp)
    if (canSeek) {
        m = m
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val f = (p.x / size.width.toFloat()).coerceIn(0f, 1f)
                    release(f)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { p -> drag((p.x / size.width.toFloat()).coerceIn(0f, 1f)) },
                    onDragEnd = { release(latest) },
                    onDragCancel = { cancel() },
                ) { change, _ ->
                    drag((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
    }
    Canvas(m) {
        val h = 6.dp.toPx()
        val y = (size.height - h) / 2f
        drawRoundRect(color.copy(alpha = 0.25f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0f) drawRoundRect(color, Offset(0f, y), Size(w, h), CornerRadius(h / 2f))
        if (canSeek) drawCircle(color, radius = 6.dp.toPx(), center = Offset(w.coerceIn(0f, size.width), size.height / 2f))
    }
}

/** Four equaliser bars with random phases, tinted with [color]. Static when paused or animations are off. */
@Composable
private fun MediaEqualiser(playing: Boolean, color: Color, modifier: Modifier) {
    val animationsOff = rememberSystemAnimationsOff()
    val running = playing && !animationsOff
    val offsets = remember { List(4) { Random.nextInt(0, 600) } }
    val t = rememberInfiniteTransition(label = "eq")
    val phases = offsets.mapIndexed { i, offset ->
        t.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(durationMillis = 450 + i * 70, easing = LinearEasing),
                RepeatMode.Reverse,
                initialStartOffset = StartOffset(offset),
            ),
            label = "eq$i",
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
