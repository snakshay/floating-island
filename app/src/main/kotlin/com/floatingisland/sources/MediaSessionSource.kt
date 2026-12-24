package com.floatingisland.sources

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import com.floatingisland.IslandNotificationListener
import com.floatingisland.core.AccentColor
import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.IslandEvent
import com.floatingisland.data.IslandHub

/**
 * Emits a Media event for the active media session and sends transport commands
 * (Requirements 6.1, 6.4, 6.6, 6.7). Position is reported once with its update time and
 * extrapolated by the UI, so the session is never polled (Requirement 6.5).
 *
 * Listing sessions needs notification-listener access; without it [start] returns false
 * and the source stays idle.
 */
class MediaSessionSource(
    private val context: Context,
    private val hub: IslandHub,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var listening = false
    private var controller: MediaController? = null
    private var showing = false
    private var artworkKey: String? = null
    private var artworkAccent: Int? = null
    private var artworkSource: Bitmap? = null
    private var artworkSeq = 0

    private val component = ComponentName(context, IslandNotificationListener::class.java)

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(pick(list))
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = detach()
    }

    /** Returns false when notification access is missing or the manager is unavailable. */
    fun start(): Boolean {
        if (listening) return true
        return try {
            val m = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return false
            m.addOnActiveSessionsChangedListener(sessionsListener, component, handler)
            manager = m
            listening = true
            attach(pick(m.getActiveSessions(component)))
            true
        } catch (_: SecurityException) {
            // Notification listener access not granted (Requirement 22.7: other sources keep working).
            stopQuietly()
            false
        } catch (_: Exception) {
            stopQuietly()
            false
        }
    }

    fun stop() {
        stopQuietly()
        if (showing) hub.end(KEY)
        showing = false
        clearArtwork()
    }

    private fun stopQuietly() {
        try {
            manager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        manager = null
        listening = false
        try {
            controller?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = null
    }

    // Transport commands (Requirement 6.4). Each is a no-op without an active session.

    fun playPause() = send { c ->
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() = send { it.transportControls.skipToNext() }

    fun previous() = send { it.transportControls.skipToPrevious() }

    fun seekTo(positionMs: Long) = send { it.transportControls.seekTo(positionMs.coerceAtLeast(0L)) }

    private fun send(block: (MediaController) -> Unit) {
        val c = controller ?: return
        try {
            block(c)
        } catch (_: DeadObjectException) {
            detach()
        } catch (_: Exception) {
        }
    }

    /** Prefer a session that is playing, otherwise the highest-priority one the system lists first. */
    private fun pick(list: List<MediaController>?): MediaController? {
        if (list.isNullOrEmpty()) return null
        return list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.first()
    }

    private fun attach(next: MediaController?) {
        val current = controller
        if (next == null) {
            detach()
            return
        }
        if (current != null && current.sessionToken == next.sessionToken) {
            publish()
            return
        }
        try {
            current?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = next
        try {
            next.registerCallback(callback, handler)
        } catch (_: Exception) {
            detach()
            return
        }
        publish()
    }

    private fun detach() {
        try {
            controller?.unregisterCallback(callback)
        } catch (_: Exception) {
        }
        controller = null
        if (showing) hub.end(KEY)
        showing = false
        clearArtwork()
    }

    private fun clearArtwork() {
        ArtworkStore.remove(artworkKey)
        artworkKey = null
        artworkSource = null
        artworkAccent = null
    }

    /** Loads artwork only when the source bitmap changed, so playback updates stay cheap. */
    private fun updateArtwork(meta: MediaMetadata?, pkg: String?) {
        val raw = meta?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
        if (raw === artworkSource) return
        ArtworkStore.remove(artworkKey)
        artworkKey = null
        artworkAccent = null
        artworkSource = raw
        if (raw == null || raw.isRecycled || raw.width <= 0 || raw.height <= 0) return
        try {
            val scale = minOf(1f, MAX_ARTWORK_PX.toFloat() / maxOf(raw.width, raw.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else raw
            val small = Bitmap.createScaledBitmap(scaled, ACCENT_PX, ACCENT_PX, true)
            val pixels = IntArray(ACCENT_PX * ACCENT_PX)
            small.getPixels(pixels, 0, ACCENT_PX, 0, 0, ACCENT_PX, ACCENT_PX)
            if (small !== scaled && small !== raw) small.recycle()
            artworkAccent = AccentColor.from(pixels)
            val key = "media-art-${++artworkSeq}-${pkg.orEmpty()}"
            ArtworkStore.put(key, scaled)
            artworkKey = key
        } catch (_: Exception) {
            // Decode or memory failure: no artwork, neutral tint (design error handling).
            artworkKey = null
            artworkAccent = null
        } catch (_: OutOfMemoryError) {
            artworkKey = null
            artworkAccent = null
        }
    }

    private fun publish() {
        val c = controller ?: return
        try {
            val state = c.playbackState
            val code = state?.state ?: PlaybackState.STATE_NONE
            // Requirement 6.6: a stopped or empty session ends the card.
            if (state == null || code == PlaybackState.STATE_NONE || code == PlaybackState.STATE_STOPPED) {
                if (showing) hub.end(KEY)
                showing = false
                clearArtwork()
                return
            }
            val meta = c.metadata
            updateArtwork(meta, c.packageName)
            val canSeek = (state.actions and PlaybackState.ACTION_SEEK_TO) != 0L
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty()
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty()
            val duration = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
            val playing = code == PlaybackState.STATE_PLAYING
            val updatedAt = if (state.lastPositionUpdateTime > 0L) {
                // lastPositionUpdateTime uses elapsedRealtime; convert to the wall clock.
                clock() - (android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime)
            } else {
                clock()
            }
            showing = true
            hub.submit(
                IslandEvent(
                    key = KEY,
                    type = CardType.Media,
                    content = CardContent.Media(
                        title = title.orEmpty(),
                        artist = artist.orEmpty(),
                        playing = playing,
                        positionMs = state.position.coerceAtLeast(0L),
                        positionUpdatedAtMs = updatedAt,
                        speed = if (playing) state.playbackSpeed else 0f,
                        durationMs = duration,
                        artworkKey = artworkKey,
                        accentColor = artworkAccent,
                        canSeek = canSeek,
                    ),
                    postedAtMs = clock(),
                    durationMs = null,
                    sourcePackage = c.packageName,
                ),
            )
        } catch (_: DeadObjectException) {
            detach()
        } catch (_: Exception) {
            // One failing session must not stop other sources. Content is never logged.
        }
    }

    private companion object {
        const val KEY = "media"
        const val MAX_ARTWORK_PX = 256
        const val ACCENT_PX = 32
    }
}
