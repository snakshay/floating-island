package com.floatingisland.ui.screens

import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment as UiAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.R
import com.floatingisland.core.Alignment
import com.floatingisland.core.Appearance
import com.floatingisland.core.AnimStyle
import com.floatingisland.core.AppearanceLimits
import com.floatingisland.core.HapticPattern
import com.floatingisland.core.IntRect
import com.floatingisland.core.IntSize
import com.floatingisland.core.IslandLayout
import com.floatingisland.core.LayoutSettings
import com.floatingisland.core.LayoutStepper
import com.floatingisland.core.Settings
import com.floatingisland.core.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val HOLD_TIMEOUT_MS = 400L
private const val HOLD_INTERVAL_MS = 100L

@Composable
fun AppearanceScreen(
    graph: AppGraph,
    settings: Settings,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val repo = graph.settings
    val metrics = Resources.getSystem().displayMetrics
    val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
    val longSide = maxOf(metrics.widthPixels, metrics.heightPixels)
    val a = settings.appearance

    // Display cutout of the current orientation, used to derive the "Auto" size.
    val view = LocalView.current
    val currentLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val cutout: IntRect? = view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()
        .filter { !it.isEmpty }
        .minByOrNull { it.top }
        ?.let { IntRect(it.left, it.top, it.right, it.bottom) }

    val tick: () -> Unit = {
        if (settings.haptics.enabled) graph.haptics.play(HapticPattern.Tick)
    }

    fun updateAppearance(t: (Appearance) -> Appearance) {
        scope.launch { repo.updateAppearance(t) }
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(stringResource(R.string.ap_section_portrait))
        LayoutControls(
            layout = settings.layoutPortrait,
            screenW = shortSide,
            screenH = longSide,
            cutout = cutout.takeIf { !currentLandscape },
            onStepHaptic = tick,
            onChange = { t ->
                scope.launch {
                    repo.updatePortraitLayout { AppearanceLimits.coerceLayout(t(it), shortSide, longSide) }
                }
            },
        )

        SectionTitle(stringResource(R.string.ap_section_landscape))
        LayoutControls(
            layout = settings.layoutLandscape,
            screenW = longSide,
            screenH = shortSide,
            cutout = cutout.takeIf { currentLandscape },
            onStepHaptic = tick,
            onChange = { t ->
                scope.launch {
                    repo.updateLandscapeLayout { AppearanceLimits.coerceLayout(t(it), longSide, shortSide) }
                }
            },
        )

        SectionTitle(stringResource(R.string.ap_section_shape))
        SliderRow(
            label = stringResource(R.string.ap_opacity, a.opacityPercent),
            value = a.opacityPercent.toFloat(),
            range = AppearanceLimits.OPACITY_MIN.toFloat()..AppearanceLimits.OPACITY_MAX.toFloat(),
            onCommit = { v -> updateAppearance { it.copy(opacityPercent = v.toInt()) } },
        )
        SliderRow(
            label = stringResource(R.string.ap_outline, a.outlineDp),
            value = a.outlineDp.toFloat(),
            range = AppearanceLimits.OUTLINE_MIN_DP.toFloat()..AppearanceLimits.OUTLINE_MAX_DP.toFloat(),
            steps = AppearanceLimits.OUTLINE_MAX_DP - AppearanceLimits.OUTLINE_MIN_DP - 1,
            onCommit = { v -> updateAppearance { it.copy(outlineDp = v.toInt()) } },
        )
        SliderRow(
            label = stringResource(R.string.ap_corner, a.cornerRadiusDp),
            value = a.cornerRadiusDp.toFloat(),
            range = 0f..60f,
            onCommit = { v ->
                val h = settings.layoutPortrait.height
                updateAppearance { it.copy(cornerRadiusDp = AppearanceLimits.coerceCornerRadius(v.toInt(), h)) }
            },
        )

        SectionTitle(stringResource(R.string.ap_section_theme))
        ChipRow(
            options = listOf(
                ThemeMode.System to stringResource(R.string.ap_theme_system),
                ThemeMode.Light to stringResource(R.string.ap_theme_light),
                ThemeMode.Dark to stringResource(R.string.ap_theme_dark),
            ),
            selected = a.theme,
            onSelect = { m -> updateAppearance { it.copy(theme = m) } },
        )

        SectionTitle(stringResource(R.string.ap_section_animation))
        Text(stringResource(R.string.ap_anim_style), style = MaterialTheme.typography.bodyMedium)
        ChipRow(
            options = listOf(
                AnimStyle.Smooth to stringResource(R.string.ap_anim_smooth),
                AnimStyle.Bouncy to stringResource(R.string.ap_anim_bouncy),
                AnimStyle.Snappy to stringResource(R.string.ap_anim_snappy),
            ),
            selected = a.animStyle,
            onSelect = { s -> updateAppearance { it.copy(animStyle = s) } },
        )
        SliderRow(
            label = stringResource(R.string.ap_speed, String.format(Locale.getDefault(), "%.1f", a.animSpeed)),
            value = a.animSpeed,
            range = AppearanceLimits.SPEED_MIN..AppearanceLimits.SPEED_MAX,
            onCommit = { v -> updateAppearance { it.copy(animSpeed = AppearanceLimits.coerceSpeed(v)) } },
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = UiAlignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.ap_auto_collapse), style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = a.autoCollapse,
                onCheckedChange = { on -> updateAppearance { it.copy(autoCollapse = on) } },
            )
        }
        if (a.autoCollapse) {
            SliderRow(
                label = stringResource(R.string.ap_auto_collapse_after, a.autoCollapseSec),
                value = a.autoCollapseSec.toFloat(),
                range = AppearanceLimits.AUTO_COLLAPSE_MIN_SEC.toFloat()..AppearanceLimits.AUTO_COLLAPSE_MAX_SEC.toFloat(),
                onCommit = { v -> updateAppearance { it.copy(autoCollapseSec = v.toInt()) } },
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun LayoutControls(
    layout: LayoutSettings,
    screenW: Int,
    screenH: Int,
    cutout: IntRect?,
    onStepHaptic: () -> Unit,
    onChange: ((LayoutSettings) -> LayoutSettings) -> Unit,
) {
    val auto = stringResource(R.string.ap_auto_size)
    // Size the island has right now. For "Auto" it is derived from the cutout (Requirement 29.x).
    val derived = IslandLayout.compute(IntSize(screenW, screenH), cutout, layout)
    val effW = if (layout.width > 0) layout.width else derived.width
    val effH = if (layout.height > 0) layout.height else derived.height
    val maxOffsetX = ((screenW - effW) / 2).coerceAtLeast(0)
    val maxOffsetY = (screenH - effH).coerceAtLeast(0)

    StepperSliderRow(
        label = stringResource(
            R.string.ap_width,
            if (layout.width <= 0) "$auto (${stringResource(R.string.ap_size_px, effW)})"
            else stringResource(R.string.ap_size_px, layout.width),
        ),
        value = effW,
        min = AppearanceLimits.MIN_SIZE_PX,
        max = screenW.coerceAtLeast(AppearanceLimits.MIN_SIZE_PX),
        onSet = { v -> onChange { it.copy(width = v) } },
        onStepHaptic = onStepHaptic,
        decreaseDescription = stringResource(R.string.ap_step_width_dec),
        increaseDescription = stringResource(R.string.ap_step_width_inc),
    )
    StepperSliderRow(
        label = stringResource(
            R.string.ap_height,
            if (layout.height <= 0) "$auto (${stringResource(R.string.ap_size_px, effH)})"
            else stringResource(R.string.ap_size_px, layout.height),
        ),
        value = effH,
        min = AppearanceLimits.MIN_SIZE_PX,
        max = screenH.coerceAtLeast(AppearanceLimits.MIN_SIZE_PX),
        onSet = { v -> onChange { it.copy(height = v) } },
        onStepHaptic = onStepHaptic,
        decreaseDescription = stringResource(R.string.ap_step_height_dec),
        increaseDescription = stringResource(R.string.ap_step_height_inc),
    )
    StepperSliderRow(
        label = stringResource(R.string.ap_offset_x, layout.offsetX),
        value = layout.offsetX,
        min = -maxOffsetX,
        max = maxOffsetX,
        onSet = { v -> onChange { it.copy(offsetX = v) } },
        onStepHaptic = onStepHaptic,
        decreaseDescription = stringResource(R.string.ap_step_x_dec),
        increaseDescription = stringResource(R.string.ap_step_x_inc),
    )
    StepperSliderRow(
        label = stringResource(R.string.ap_offset_y, layout.offsetY),
        value = layout.offsetY,
        min = 0,
        max = maxOffsetY,
        onSet = { v -> onChange { it.copy(offsetY = v) } },
        onStepHaptic = onStepHaptic,
        decreaseDescription = stringResource(R.string.ap_step_y_dec),
        increaseDescription = stringResource(R.string.ap_step_y_inc),
    )
    Text(stringResource(R.string.ap_alignment), style = MaterialTheme.typography.bodyMedium)
    ChipRow(
        options = listOf(
            Alignment.Left to stringResource(R.string.ap_align_left),
            Alignment.Center to stringResource(R.string.ap_align_center),
            Alignment.Right to stringResource(R.string.ap_align_right),
        ),
        selected = layout.alignment,
        onSelect = { al -> onChange { it.copy(alignment = al) } },
    )
}

/**
 * A slider with a minus and a plus [RepeatingStepButton]. Every step is written at once through
 * [onSet], so the live island follows. The slider writes once on release.
 */
@Composable
private fun StepperSliderRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onSet: (Int) -> Unit,
    onStepHaptic: () -> Unit,
    decreaseDescription: String,
    increaseDescription: String,
) {
    val scope = rememberCoroutineScope()
    // Latest value written by a step, until the stored value catches up.
    var pending by remember { mutableStateOf<Int?>(null) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val current = pending ?: value
    val currentState = rememberUpdatedState(current)

    fun stepBy(delta: Int): Boolean {
        val next = LayoutStepper.step(currentState.value, delta, min, max)
        if (next == currentState.value) return false
        pending = next
        onSet(next)
        onStepHaptic()
        return true
    }

    fun released() {
        scope.launch {
            delay(500)
            pending = null
        }
    }

    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = UiAlignment.CenterVertically) {
            RepeatingStepButton(
                symbol = "−",
                description = decreaseDescription,
                enabled = LayoutStepper.canStep(current, -LayoutStepper.TAP_STEP, min, max),
                onStep = { hold -> stepBy(if (hold) -LayoutStepper.HOLD_STEP else -LayoutStepper.TAP_STEP) },
                onRelease = ::released,
            )
            val lo = min.toFloat()
            val hi = max.toFloat().coerceAtLeast(lo + 1f)
            Slider(
                value = (dragging ?: current.toFloat()).coerceIn(lo, hi),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { onSet(it.toInt().coerceIn(min, max)) }
                    dragging = null
                },
                valueRange = lo..hi,
                modifier = Modifier.weight(1f),
            )
            RepeatingStepButton(
                symbol = "+",
                description = increaseDescription,
                enabled = LayoutStepper.canStep(current, LayoutStepper.TAP_STEP, min, max),
                onStep = { hold -> stepBy(if (hold) LayoutStepper.HOLD_STEP else LayoutStepper.TAP_STEP) },
                onRelease = ::released,
            )
        }
    }
}

/**
 * Tap steps by 1. Holding for 400 ms steps by 5 at once and then every 100 ms until release.
 * [onStep] gets `true` for hold steps and returns false when the limit is reached.
 */
@Composable
private fun RepeatingStepButton(
    symbol: String,
    description: String,
    enabled: Boolean,
    onStep: (hold: Boolean) -> Boolean,
    onRelease: () -> Unit,
) {
    val step = rememberUpdatedState(onStep)
    val release = rememberUpdatedState(onRelease)
    val isEnabled = rememberUpdatedState(enabled)
    Box(
        Modifier
            .size(48.dp)
            .semantics {
                role = Role.Button
                contentDescription = description
                if (!enabled) disabled()
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (!isEnabled.value) {
                        waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    down.consume()
                    val up = withTimeoutOrNull(HOLD_TIMEOUT_MS) { waitForUpOrCancellation() }
                    if (up != null) {
                        step.value(false)
                        release.value()
                        return@awaitEachGesture
                    }
                    // Still held after the long-press timeout.
                    var held = step.value(true)
                    var released = false
                    while (held && !released) {
                        val end = withTimeoutOrNull(HOLD_INTERVAL_MS) { waitForUpOrCancellation() }
                        if (end != null || currentEvent.changes.none { it.pressed }) {
                            released = true
                        } else {
                            held = step.value(true)
                        }
                    }
                    if (!released && currentEvent.changes.any { it.pressed }) waitForUpOrCancellation()
                    release.value()
                }
            },
        contentAlignment = UiAlignment.Center,
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleLarge,
            color = if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

/** Keeps a local value while dragging and writes once on release. */
@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
    steps: Int = 0,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = (dragging ?: value).coerceIn(range.start, range.endInclusive),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let(onCommit)
                dragging = null
            },
            valueRange = range,
            steps = steps.coerceAtLeast(0),
        )
    }
}

@Composable
private fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(text) },
            )
        }
    }
}
