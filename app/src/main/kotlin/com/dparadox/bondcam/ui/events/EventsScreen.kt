package com.dparadox.bondcam.ui.events

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dparadox.bondcam.BuildConfig
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.ui.components.HeaderPill
import com.dparadox.bondcam.ui.components.ProtoCard
import com.dparadox.bondcam.ui.components.TabHeader
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Events tab: what needs a look first, as cards with a coloured icon, a red dot while unseen and an Acknowledge pill. */
@Composable
fun EventsScreen(viewModel: EventsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val testTitle = stringResource(R.string.events_test_title)
    val testMessage = stringResource(R.string.events_test_message)
    var onlyNew by rememberSaveable { mutableStateOf(false) }
    val all = (state as? EventsUiState.Ready)?.events.orEmpty()
    val unseen = all.count { !it.acknowledged }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TabHeader(
            stringResource(R.string.nav_events),
            stringResource(if (unseen > 0) R.string.events_need_look else R.string.events_none_need_look, unseen),
            action = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = { viewModel.onRecordTestEvent(testTitle, testMessage) }) { Text(stringResource(R.string.events_add_test)) }
                    }
                    HeaderPill(stringResource(R.string.events_all), Icons.Filled.DoneAll, { viewModel.onAcknowledgeAll() })
                }
            },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EventChip(!onlyNew, { onlyNew = false }, stringResource(R.string.events_filter_all))
            EventChip(onlyNew, { onlyNew = true }, stringResource(R.string.events_filter_new))
        }
        when (state) {
            EventsUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            is EventsUiState.Ready -> {
                val shown = if (onlyNew) all.filter { !it.acknowledged } else all
                if (shown.isEmpty()) {
                    EmptyEvents()
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(shown, key = { it.id }) { event ->
                            EventRow(event = event, onAcknowledge = { viewModel.onAcknowledge(event.id) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventChip(selected: Boolean, onClick: () -> Unit, label: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = CircleShape,
        leadingIcon = if (selected) { { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@Composable
private fun EmptyEvents() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.events_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.events_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EventRow(event: Event, onAcknowledge: () -> Unit) {
    val whenText = eventTime(event.timestamp)
    val tint = when (event.severity) {
        EventSeverity.CRITICAL -> BondStatusColors.Live
        EventSeverity.WARNING -> BondStatusColors.Warning
        EventSeverity.INFO -> MaterialTheme.colorScheme.primary
    }
    ProtoCard(Modifier.fillMaxWidth().alpha(if (event.acknowledged) 0.62f else 1f), tint = tint) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(eventIcon(event), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(event.title, style = MaterialTheme.typography.titleSmall)
                    Text(event.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!event.acknowledged) Box(Modifier.padding(top = 4.dp).size(8.dp).background(BondStatusColors.Live, CircleShape))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    event.type.name.lowercase().replaceFirstChar { it.uppercase() } + " \u00B7 " + whenText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (event.acknowledged) {
                    Row(
                        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.events_acknowledged), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Row(
                        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onAcknowledge)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.events_ack), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private fun eventIcon(e: Event): ImageVector = when (e.type) {
    EventType.RECORDING -> Icons.Outlined.Videocam
    EventType.UPLOAD -> Icons.Outlined.CloudUpload
    EventType.BACKUP, EventType.RESTORE -> Icons.Outlined.Storage
    EventType.STORAGE -> Icons.Outlined.SdStorage
    EventType.THERMAL -> Icons.Outlined.Thermostat
    EventType.SECURITY -> Icons.Outlined.Shield
    EventType.TELEGRAM -> Icons.Outlined.Send
    EventType.SYSTEM -> when (e.severity) {
        EventSeverity.CRITICAL -> Icons.Outlined.ErrorOutline
        EventSeverity.WARNING -> Icons.Outlined.WarningAmber
        EventSeverity.INFO -> Icons.Outlined.Info
    }
}

/** "Today 01:09", "Yesterday 22:05", or the date for older events. */
@Composable
private fun eventTime(ts: Long): String {
    val time = remember(ts) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts)) }
    val dayDiff = remember(ts) {
        val a = Calendar.getInstance().apply { timeInMillis = ts }
        val b = Calendar.getInstance()
        (b.get(Calendar.YEAR) * 366 + b.get(Calendar.DAY_OF_YEAR)) - (a.get(Calendar.YEAR) * 366 + a.get(Calendar.DAY_OF_YEAR))
    }
    return when (dayDiff) {
        0 -> stringResource(R.string.events_today, time)
        1 -> stringResource(R.string.events_yesterday, time)
        else -> remember(ts) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts)) }
    }
}
