package com.floatingisland.overlay.cards

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.floatingisland.overlay.rememberSystemAnimationsOff

/**
 * Text made of per-character slots. A digit that changes slides vertically: up when it
 * increases, down when it decreases. Uses tabular figures so the width does not jump
 * (Requirement 36.4). With system animations off the value is swapped without motion (36.7).
 *
 * Slots are aligned from the right, so the seconds digit keeps its slot when the text grows.
 */
@Composable
internal fun RollingNumber(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: TextUnit = 13.sp,
    bold: Boolean = false,
) {
    val animationsOff = rememberSystemAnimationsOff()
    val style = TextStyle(
        color = color,
        fontSize = size,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        fontFeatureSettings = "tnum",
    )
    Row(modifier) {
        for (i in text.indices) {
            val fromRight = text.length - 1 - i
            // Key by position from the right so existing digits keep their slot as the text grows.
            androidx.compose.runtime.key(fromRight) {
                val ch = text[i]
                if (animationsOff || !ch.isDigit()) {
                    BasicText(ch.toString(), style = style)
                } else {
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val up = targetState > initialState
                            val enter: EnterTransition =
                                slideInVertically(tween(250)) { if (up) it else -it } + fadeIn(tween(250))
                            val exit: ExitTransition =
                                slideOutVertically(tween(250)) { if (up) -it else it } + fadeOut(tween(250))
                            enter togetherWith exit
                        },
                        modifier = Modifier.clipToBounds(),
                        label = "digit",
                    ) { d ->
                        BasicText(d.toString(), style = style)
                    }
                }
            }
        }
    }
}
