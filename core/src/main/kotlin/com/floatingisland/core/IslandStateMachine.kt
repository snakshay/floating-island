package com.floatingisland.core

enum class IslandState { Resting, Compact, Expanded, Hidden }

enum class HideReason { Fullscreen, ExcludedApp, LockScreen }

/**
 * Hidden is not stored. [underlying] is always Resting, Compact or Expanded; the effective
 * state is Hidden while [hide] is non-empty (Requirements 2.9, 21.1).
 */
data class MachineState(
    val underlying: IslandState = IslandState.Resting,
    val hide: Set<HideReason> = emptySet(),
) {
    init {
        require(underlying != IslandState.Hidden) { "underlying must never be Hidden" }
    }

    val effective: IslandState get() = if (hide.isEmpty()) underlying else IslandState.Hidden
}

sealed interface MachineInput {
    data object EventSelected : MachineInput
    data object EventEndedQueueEmpty : MachineInput
    data object Expand : MachineInput
    data object Collapse : MachineInput
    data object AutoCollapse : MachineInput
    data class HideAdded(val reason: HideReason) : MachineInput
    data class HideRemoved(val reason: HideReason) : MachineInput
}

/** Inputs not valid for the current underlying state return [state] unchanged (Requirement 2.10). */
fun reduce(state: MachineState, input: MachineInput): MachineState {
    val u = state.underlying
    return when (input) {
        MachineInput.EventSelected -> when (u) {
            IslandState.Resting, IslandState.Expanded -> state.copy(underlying = IslandState.Compact)
            else -> state
        }
        MachineInput.EventEndedQueueEmpty -> when (u) {
            IslandState.Compact, IslandState.Expanded -> state.copy(underlying = IslandState.Resting)
            else -> state
        }
        MachineInput.Expand ->
            if (u == IslandState.Compact) state.copy(underlying = IslandState.Expanded) else state
        MachineInput.Collapse, MachineInput.AutoCollapse ->
            if (u == IslandState.Expanded) state.copy(underlying = IslandState.Compact) else state
        is MachineInput.HideAdded ->
            if (input.reason in state.hide) state else state.copy(hide = state.hide + input.reason)
        is MachineInput.HideRemoved ->
            if (input.reason !in state.hide) state else state.copy(hide = state.hide - input.reason)
    }
}
