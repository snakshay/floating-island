package com.floatingisland.data

import com.floatingisland.core.CardContent
import com.floatingisland.core.CardType
import com.floatingisland.core.IslandEvent
import com.floatingisland.core.RouterAction
import com.floatingisland.core.SystemKind
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Single entry point for event sources and the settings UI. The controller collects [actions]. */
class IslandHub(private val clock: () -> Long = System::currentTimeMillis) {

    private val _actions = MutableSharedFlow<RouterAction>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val actions: SharedFlow<RouterAction> = _actions.asSharedFlow()

    fun submit(event: IslandEvent) {
        _actions.tryEmit(RouterAction.Submit(event, clock()))
    }

    fun end(key: String) {
        _actions.tryEmit(RouterAction.End(key))
    }

    fun tick() {
        _actions.tryEmit(RouterAction.Tick(clock()))
    }

    /** Injects a sample event of [type] for the preview and "Send test" buttons. */
    fun injectSample(type: CardType) {
        val now = clock()
        submit(sampleEvent(type, now))
    }

    companion object {
        const val SAMPLE_DURATION_MS = 5_000L

        fun sampleEvent(type: CardType, nowMs: Long): IslandEvent {
            val content: CardContent = when (type) {
                CardType.Call -> CardContent.Call("Sample caller", incoming = true, connectedAtMs = null)
                CardType.Navigation -> CardContent.Navigation("Turn left", "Main Street")
                CardType.Media -> CardContent.Media(
                    title = "Sample song", artist = "Sample artist", playing = true,
                    positionMs = 30_000, positionUpdatedAtMs = nowMs, speed = 1f, durationMs = 180_000,
                )
                CardType.Timer -> CardContent.Timer(baseTimeMs = nowMs + 60_000, countDown = true)
                CardType.Recording -> CardContent.Recording(startedAtMs = nowMs)
                CardType.Transfer -> CardContent.Transfer(progress = 40, max = 100, indeterminate = false, done = false)
                CardType.Charging -> CardContent.Charging(levelPercent = 80, full = false)
                CardType.Notification -> CardContent.Notification(
                    appPackage = "com.floatingisland", title = "Test notification",
                    text = "This is a sample message.", isPrivate = false,
                    actions = emptyList(), hasImage = false,
                )
                CardType.System -> CardContent.System(SystemKind.Wifi, "Wi-Fi", on = true)
            }
            return IslandEvent(
                key = "sample:${type.name}",
                type = type,
                content = content,
                postedAtMs = nowMs,
                durationMs = SAMPLE_DURATION_MS,
            )
        }
    }
}
