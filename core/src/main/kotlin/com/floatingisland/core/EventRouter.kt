package com.floatingisland.core

data class RouterConfig(val cardOrder: List<CardType>, val enabled: Set<CardType>)

data class RouterState(
    val active: Map<String, IslandEvent> = emptyMap(),
    val expiresAt: Map<String, Long> = emptyMap(),
) {
    /** Highest priority event; ties go to the newest postedAtMs, then the smallest key. */
    fun displayed(config: RouterConfig): IslandEvent? =
        active.values.minWithOrNull(
            compareBy<IslandEvent> { priorityOf(it.type, config.cardOrder) }
                .thenByDescending { it.postedAtMs }
                .thenBy { it.key },
        )

    /** Earliest expiry among active events, or null when none expires. */
    fun nextExpiryMs(): Long? = expiresAt.values.minOrNull()
}

sealed interface RouterAction {
    /** Add or update in place by key. */
    data class Submit(val event: IslandEvent, val nowMs: Long) : RouterAction
    data class End(val key: String) : RouterAction
    /** Removes expired events. */
    data class Tick(val nowMs: Long) : RouterAction
}

/** Rank of [type] in [order]: 0 is the highest priority. Types missing from [order] rank last. */
fun priorityOf(type: CardType, order: List<CardType>): Int {
    val i = order.indexOf(type)
    return if (i >= 0) i else order.size
}

fun reduce(state: RouterState, action: RouterAction, config: RouterConfig): RouterState = when (action) {
    is RouterAction.Submit -> {
        val e = action.event
        if (e.type !in config.enabled) {
            state
        } else {
            val d = e.durationMs
            RouterState(
                active = state.active + (e.key to e),
                expiresAt = if (d != null) state.expiresAt + (e.key to action.nowMs + d)
                else state.expiresAt - e.key,
            )
        }
    }
    is RouterAction.End -> RouterState(state.active - action.key, state.expiresAt - action.key)
    is RouterAction.Tick -> {
        val expired = state.expiresAt.filterValues { it <= action.nowMs }.keys
        if (expired.isEmpty()) state
        else RouterState(state.active - expired, state.expiresAt - expired)
    }
}
