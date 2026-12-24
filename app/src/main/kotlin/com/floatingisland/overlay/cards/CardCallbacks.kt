package com.floatingisland.overlay.cards

/** Buttons on the Call card. Task 9.5 maps each to a notification action index. */
enum class CallButton { Answer, Decline, HangUp }

/**
 * Everything a card can ask the host to do. Task 9.5 wires these to
 * `NotificationActionsBridge`, `MediaSessionSource` and `OverlayController`.
 *
 * - [onAction], [onReply], [onDismiss], [onOpenContent] map to `sendAction`, `reply`,
 *   `dismiss` and `openContent` (Requirements 5.2 to 5.6).
 * - [onCallAction] goes through the same action path (Requirement 12.3).
 * - [onRequestFocus] toggles window focusability for the inline reply field (Requirement 5.3).
 *   Cards call it with true when the field opens and false when it closes or leaves the
 *   composition.
 * - Media callbacks map to `MediaSessionSource` (Requirement 6.4).
 */
data class CardCallbacks(
    val onOpenContent: (eventKey: String) -> Unit = {},
    val onAction: (eventKey: String, index: Int) -> Unit = { _, _ -> },
    val onReply: (eventKey: String, index: Int, text: String) -> Unit = { _, _, _ -> },
    val onDismiss: (eventKey: String) -> Unit = {},
    val onRequestFocus: (Boolean) -> Unit = {},
    val onCallAction: (eventKey: String, button: CallButton) -> Unit = { _, _ -> },
    val onPlayPause: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onSeekTo: (positionMs: Long) -> Unit = {},
) {
    companion object {
        val None = CardCallbacks()
    }
}
