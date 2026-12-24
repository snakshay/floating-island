package com.floatingisland.core

enum class RingerMode { Normal, Vibrate, Silent }

object RingerCycle {
    /** normal -> vibrate -> silent -> normal. Silent is skipped without DND access (Requirement 14.6). */
    fun next(current: RingerMode, dndGranted: Boolean): RingerMode = when (current) {
        RingerMode.Normal -> RingerMode.Vibrate
        RingerMode.Vibrate -> if (dndGranted) RingerMode.Silent else RingerMode.Normal
        RingerMode.Silent -> RingerMode.Normal
    }
}

object GestureDispatcher {
    fun actionFor(map: GestureMap, gesture: Gesture): GestureAction = map.actionFor(gesture)
}

object ListReorder {
    /** Moves the item at [from] to index [to]. Out-of-range indices return the list unchanged. */
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        val result = list.toMutableList()
        result.add(to, result.removeAt(from))
        return result
    }
}

object LockScreenRedaction {
    const val HIDDEN_TITLE = "Notification"
    const val HIDDEN_TEXT = "Content hidden"

    fun apply(content: CardContent.Notification, keyguardShowing: Boolean): CardContent.Notification =
        if (keyguardShowing && content.isPrivate) {
            content.copy(title = HIDDEN_TITLE, text = HIDDEN_TEXT)
        } else {
            content
        }
}
