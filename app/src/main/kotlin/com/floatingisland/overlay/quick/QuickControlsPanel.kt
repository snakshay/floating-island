package com.floatingisland.overlay.quick

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.floatingisland.R
import com.floatingisland.core.RingerMode

/** Expanded quick controls (Requirement 14). Reads and writes through [controls]. */
@Composable
fun QuickControlsPanel(controls: QuickControls, modifier: Modifier = Modifier) {
    val state by controls.state.collectAsState()
    val torchOn by controls.torchOn.collectAsState()

    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SliderRow(
            iconRes = R.drawable.ic_volume_up,
            label = stringResource(R.string.quick_volume),
            value = state.volume,
            enabled = true,
            onChange = controls::setVolume,
        )

        SliderRow(
            iconRes = R.drawable.ic_brightness_medium,
            label = stringResource(R.string.quick_brightness),
            value = state.brightness,
            enabled = state.canWriteSettings,
            onChange = { controls.setBrightness(it) },
            trailing = if (!state.canWriteSettings) {
                {
                    IconButton(onClick = controls::openWriteSettings) {
                        Icon(
                            painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.quick_open_settings),
                        )
                    }
                }
            } else null,
        )
        if (!state.canWriteSettings) {
            Text(
                stringResource(R.string.quick_brightness_needs_access),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (ringerIcon, ringerLabel) = when (state.ringer) {
                RingerMode.Normal -> R.drawable.ic_notifications to R.string.quick_ringer_normal
                RingerMode.Vibrate -> R.drawable.ic_vibration to R.string.quick_ringer_vibrate
                RingerMode.Silent -> R.drawable.ic_volume_off to R.string.quick_ringer_silent
            }
            val ringerText = stringResource(ringerLabel)
            FilledTonalIconButton(onClick = controls::cycleRinger) {
                Icon(painterResource(ringerIcon), contentDescription = ringerText)
            }
            Text(ringerText, style = MaterialTheme.typography.labelLarge)

            if (state.hasTorch) {
                val torchText = stringResource(R.string.quick_torch)
                FilledTonalIconButton(onClick = { controls.toggleTorch() }) {
                    Icon(
                        painterResource(R.drawable.ic_flashlight_on),
                        contentDescription = torchText,
                        tint = if (torchOn) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(torchText, style = MaterialTheme.typography.labelLarge)
            }
        }

        if (state.showDndHint) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_do_not_disturb_on), contentDescription = null)
                Text(
                    stringResource(R.string.quick_dnd_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TextButton(onClick = controls::openDndAccess) {
                    Text(stringResource(R.string.quick_grant_access))
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    iconRes: Int,
    label: String,
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    // Local value keeps the thumb under the finger while the system value round-trips.
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(painterResource(iconRes), contentDescription = label)
        Slider(
            value = if (dragging.isNaN()) value else dragging,
            onValueChange = { dragging = it; onChange(it) },
            onValueChangeFinished = { dragging = Float.NaN },
            enabled = enabled,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        trailing?.invoke()
    }
}
