package io.github.aedev.flow.ui.screens.settings.about

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.wellbeing.YouTubeBanPolicy
import io.github.aedev.flow.data.wellbeing.YouTubeBanSettings
import io.github.aedev.flow.data.wellbeing.YouTubeBanStore
import io.github.aedev.flow.ui.components.shared.FlowAlertDialog
import io.github.aedev.flow.ui.screens.settings.wellbeing.ReminderTimeDialog
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

private enum class QuietTimeTarget { START, END }

@HiltViewModel
internal class QuietScheduleViewModel
    @Inject
    constructor(
        private val store: YouTubeBanStore,
    ) : ViewModel() {
        val settings: StateFlow<YouTubeBanSettings> =
            store.settings.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = YouTubeBanSettings(),
            )

        fun setEnabled(enabled: Boolean) {
            update(settings.value.copy(enabled = enabled))
        }

        fun setStart(time: LocalTime) {
            update(settings.value.copy(startMinuteOfDay = YouTubeBanPolicy.minuteOfDay(time)))
        }

        fun setEnd(time: LocalTime) {
            update(settings.value.copy(endMinuteOfDay = YouTubeBanPolicy.minuteOfDay(time)))
        }

        fun resetDefault() {
            update(YouTubeBanSettings())
        }

        private fun update(next: YouTubeBanSettings) {
            viewModelScope.launch { store.setSettings(next) }
        }

        private companion object {
            const val STOP_TIMEOUT_MS = 5_000L
        }
    }

@Composable
internal fun QuietScheduleDialog(
    onDismiss: () -> Unit,
    viewModel: QuietScheduleViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    val startTime = remember(settings.startMinuteOfDay) { YouTubeBanPolicy.localTimeOf(settings.startMinuteOfDay) }
    val endTime = remember(settings.endMinuteOfDay) { YouTubeBanPolicy.localTimeOf(settings.endMinuteOfDay) }
    var pickingTarget by rememberSaveable { mutableStateOf<QuietTimeTarget?>(null) }

    FlowAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quiet_window_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.quiet_window_enabled),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(R.string.quiet_window_summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = viewModel::setEnabled,
                    )
                }

                if (settings.enabled) {
                    QuietTimeRow(
                        label = stringResource(R.string.quiet_window_start),
                        value = startTime.format(timeFormatter),
                        onClick = { pickingTarget = QuietTimeTarget.START },
                    )
                    QuietTimeRow(
                        label = stringResource(R.string.quiet_window_end),
                        value = endTime.format(timeFormatter),
                        onClick = { pickingTarget = QuietTimeTarget.END },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::resetDefault) {
                Text(stringResource(R.string.quiet_window_reset))
            }
        },
    )

    when (pickingTarget) {
        QuietTimeTarget.START -> {
            ReminderTimeDialog(
                title = stringResource(R.string.quiet_window_start),
                initial = startTime,
                is24Hour = DateFormat.is24HourFormat(context),
                onConfirm = viewModel::setStart,
                onDismiss = { pickingTarget = null },
            )
        }

        QuietTimeTarget.END -> {
            ReminderTimeDialog(
                title = stringResource(R.string.quiet_window_end),
                initial = endTime,
                is24Hour = DateFormat.is24HourFormat(context),
                onConfirm = viewModel::setEnd,
                onDismiss = { pickingTarget = null },
            )
        }

        null -> {
            Unit
        }
    }
}

@Composable
private fun QuietTimeRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
