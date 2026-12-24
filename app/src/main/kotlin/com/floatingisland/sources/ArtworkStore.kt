package com.floatingisland.sources

import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory map from artwork key to bitmap. Holds one entry per media event and is cleared
 * when the event ends. Artwork never reaches disk (Requirements 32.1, 26.3).
 */
object ArtworkStore {
    private val map = ConcurrentHashMap<String, Bitmap>()

    fun put(key: String, bitmap: Bitmap) {
        map[key] = bitmap
    }

    fun get(key: String?): Bitmap? = if (key == null) null else map[key]

    fun remove(key: String?) {
        if (key != null) map.remove(key)
    }

    fun clear() = map.clear()
}
