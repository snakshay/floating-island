package com.floatingisland.ui.screens

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment as UiAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.floatingisland.AppGraph
import com.floatingisland.R
import com.floatingisland.core.Alignment
import com.floatingisland.core.Appearance
import com.floatingisland.core.AnimStyle
import com.floatingisland.core.AppearanceLimits
import com.floatingisland.core.LayoutSettings
import com.floatingisland.core.Settings
import com.floatingisland.core.ThemeMode
import kotlinx.coroutines.launch
import java.util.Locale

private val Swatches = listOf(
    0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF1E1E1E.toInt(), 0xFFE53935.toInt(),
    0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(),
    0xFF8E24AA.toInt(), 0xFFEC407A.toInt(),
)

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
            onChange = { t ->
                scope.launch {
                    repo.updateLandscapeLayout { AppearanceLimits.coerceLayout(t(it), longSide, shortSide) }
                }
            },
        )

        SectionTitle(stringResource(R.string.ap_section_colors))
        ColorPicker(stringResource(R.string.ap_background), a.background) { c ->
            updateAppearance { it.copy(background = c) }
        }
        ColorPicker(stringResource(R.string.ap_content), a.content) { c ->
            updateAppearance { it.copy(content = c) }
        }
        ColorPicker(stringResource(R.string.ap_outline_color), a.outlineColor) { c ->
            updateAppearance { it.copy(outlineColor = c) }
        }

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
    onChange: ((LayoutSettings) -> LayoutSettings) -> Unit,
) {
    val auto = stringResource(R.string.ap_auto_size)
    SliderRow(
        label = stringResource(R.string.ap_width, if (layout.width <= 0) auto else "${layout.width} px"),
        value = layout.width.toFloat(),
        range = 0f..screenW.toFloat(),
        onCommit = { v -> onChange { it.copy(width = v.toInt()) } },
    )
    SliderRow(
        label = stringResource(R.string.ap_height, if (layout.height <= 0) auto else "${layout.height} px"),
        value = layout.height.toFloat(),
        range = 0f..(screenH / 4f),
        onCommit = { v -> onChange { it.copy(height = v.toInt()) } },
    )
    SliderRow(
        label = stringResource(R.string.ap_offset_x, layout.offsetX),
        value = layout.offsetX.toFloat(),
        range = -(screenW / 2f)..(screenW / 2f),
        onCommit = { v -> onChange { it.copy(offsetX = v.toInt()) } },
    )
    SliderRow(
        label = stringResource(R.string.ap_offset_y, layout.offsetY),
        value = layout.offsetY.toFloat(),
        range = 0f..screenH.toFloat(),
        onCommit = { v -> onChange { it.copy(offsetY = v.toInt()) } },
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

@Composable
private fun ColorPicker(label: String, argb: Int, onPick: (Int) -> Unit) {
    var hex by remember(argb) { mutableStateOf(String.format(Locale.US, "%06X", argb and 0xFFFFFF)) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Swatches.forEach { c ->
                val name = String.format(Locale.US, "#%06X", c and 0xFFFFFF)
                val selected = c == argb
                Row(
                    Modifier
                        .size(28.dp)
                        .background(Color(c), CircleShape)
                        .border(
                            if (selected) 3.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            CircleShape,
                        )
                        .clickable { onPick(c) }
                        .semantics { contentDescription = name },
                ) {}
            }
        }
        OutlinedTextField(
            value = hex,
            onValueChange = { raw ->
                val clean = raw.removePrefix("#").uppercase(Locale.US).filter { it in "0123456789ABCDEF" }.take(6)
                hex = clean
                if (clean.length == 6) onPick((0xFF000000L or clean.toLong(16)).toInt())
            },
            label = { Text(stringResource(R.string.ap_hex_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
