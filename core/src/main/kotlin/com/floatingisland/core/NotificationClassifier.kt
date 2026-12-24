package com.floatingisland.core

/**
 * Android-free snapshot of a status-bar notification. The listener maps
 * StatusBarNotification to this type, using empty strings and null for missing fields.
 */
data class NotificationInfo(
    val key: String = "",
    val packageName: String,
    val title: String = "",
    val text: String = "",
    /** Android NotificationManager importance of the channel (IMPORTANCE_DEFAULT = 3). */
    val importance: Int = IMPORTANCE_DEFAULT,
    /** Posted without sound and vibration. */
    val isSilent: Boolean = false,
    val isOngoing: Boolean = false,
    val isMediaStyle: Boolean = false,
    /** Call-style or CATEGORY_CALL notification. */
    val isCall: Boolean = false,
    /** CATEGORY_NAVIGATION. */
    val isNavigation: Boolean = false,
    /** Chronometer shown (EXTRA_SHOW_CHRONOMETER). */
    val hasChronometer: Boolean = false,
    /** Maximum of the progress bar; 0 when none. */
    val progressMax: Int = 0,
    val progress: Int = 0,
    val progressIndeterminate: Boolean = false,
    val actions: List<ActionInfo> = emptyList(),
) {
    val hasProgress: Boolean get() = progressIndeterminate || progressMax > 0

    companion object {
        const val IMPORTANCE_DEFAULT = 3
    }
}

/** Filter settings used by [NotificationClassifier]. */
data class NotificationFilters(
    val filterSilent: Boolean = true,
    val filterLowPriority: Boolean = true,
)

/** Where a notification goes. */
enum class Decision { Ignore, Notification, Timer, Transfer, Navigation, Call }

object NotificationClassifier {
    /**
     * Ignore when the package is not allowed, when an enabled filter matches, or when the
     * notification is media-style (the media source handles it). Otherwise route to the
     * Event_Source for its kind: Call, Navigation, Timer, Transfer, else a plain Notification.
     */
    fun classify(
        info: NotificationInfo,
        filters: NotificationFilters,
        allowList: Set<String>,
    ): Decision {
        // Ongoing navigation (Maps and similar) is a live status, not a message, so it does not
        // need the app to be in the Allow_List. Everything else still does (Requirement 4.2).
        val ongoingNavigation = info.isNavigation && info.isOngoing && !info.isCall
        if (!ongoingNavigation && info.packageName !in allowList) return Decision.Ignore
        // Maps posts turn-by-turn on a quiet channel, so the silent and low-priority filters
        // would otherwise drop it.
        if (!ongoingNavigation && filters.filterSilent && info.isSilent) return Decision.Ignore
        if (!ongoingNavigation && filters.filterLowPriority && info.importance < NotificationInfo.IMPORTANCE_DEFAULT) {
            return Decision.Ignore
        }
        if (info.isMediaStyle) return Decision.Ignore
        return when {
            info.isCall -> Decision.Call
            info.isNavigation && info.isOngoing -> Decision.Navigation
            info.hasChronometer && info.isOngoing -> Decision.Timer
            info.hasProgress -> Decision.Transfer
            else -> Decision.Notification
        }
    }
}

object NotificationActions {
    const val MAX_VISIBLE = 3

    /** First three actions, original order. */
    fun visible(actions: List<ActionInfo>): List<ActionInfo> = actions.take(MAX_VISIBLE)
}
