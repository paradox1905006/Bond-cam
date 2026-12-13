package com.dparadox.bondcam.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.BuildConfig
import com.dparadox.bondcam.R
import com.dparadox.bondcam.backup.DbBackupManager
import com.dparadox.bondcam.backup.RestoreReport
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.logic.CapacityInput
import com.dparadox.bondcam.logic.CapacityPlanner
import com.dparadox.bondcam.runtime.HealthMonitor
import com.dparadox.bondcam.runtime.NetworkKind
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.InfoRow
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.SectionTitle
import com.dparadox.bondcam.ui.components.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val gateway: TelegramGateway,
    private val toolkit: MediaToolkit,
    private val health: HealthMonitor,
) : ViewModel() {
    val healthState = health.state
    val auth = gateway.authState
    val uploadLimit = gateway.uploadLimitBytes
    val toolkitName: String get() = toolkit.name
    val toolkitAvailable: Boolean get() = toolkit.available
}

@Composable
fun DiagnosticsScreen(viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val health by viewModel.healthState.collectAsStateWithLifecycle()
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val limit by viewModel.uploadLimit.collectAsStateWithLifecycle()

    var cameras by remember { mutableStateOf("2") }
    var bitrate by remember { mutableStateOf("2000") }
    var uplink by remember { mutableStateOf("10") }
    var storage by remember { mutableStateOf("64") }
    val plan = remember(cameras, bitrate, uplink, storage) {
        val c = cameras.toIntOrNull(); val b = bitrate.toIntOrNull(); val u = uplink.toDoubleOrNull(); val s = storage.toDoubleOrNull()
        if (c != null && b != null && u != null && s != null && c > 0 && b > 0 && u > 0) {
            CapacityPlanner.plan(CapacityInput(c, b, 24.0, u, s))
        } else null
    }

    ScreenScaffold(title = R.string.diag_title) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionTitle(R.string.diag_system)
            InfoRow(stringResource(R.string.diag_version), BuildConfig.VERSION_NAME)
            InfoRow(stringResource(R.string.diag_ffmpeg), if (viewModel.toolkitAvailable) viewModel.toolkitName else stringResource(R.string.diag_missing))
            InfoRow(
                stringResource(R.string.diag_telegram),
                stringResource(
                    when (auth) {
                        AuthState.NotInstalled -> R.string.diag_missing
                        AuthState.Ready -> R.string.sum_logged_in
                        AuthState.Connecting -> R.string.diag_tg_connecting
                        else -> R.string.sum_not_logged_in
                    },
                ),
            )
            if (limit > 0) InfoRow(stringResource(R.string.diag_upload_limit), formatBytes(limit))
            health?.let { h ->
                InfoRow(stringResource(R.string.diag_battery), "${h.device.batteryPercent}%")
                InfoRow(
                    stringResource(R.string.diag_thermal),
                    stringResource(
                        when {
                            h.device.thermalStatus <= 1 -> R.string.diag_thermal_ok
                            h.device.thermalStatus == 2 -> R.string.diag_thermal_warm
                            else -> R.string.diag_thermal_hot
                        },
                    ),
                )
                InfoRow(
                    stringResource(R.string.diag_network),
                    stringResource(
                        when (h.device.network) {
                            NetworkKind.WIFI -> R.string.diag_net_wifi
                            NetworkKind.CELLULAR -> R.string.diag_net_cellular
                            NetworkKind.NONE -> R.string.diag_net_none
                            NetworkKind.OTHER -> R.string.diag_net_other
                        },
                    ),
                )
                InfoRow(stringResource(R.string.diag_free), formatBytes(h.storage.freeBytes))
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle(R.string.diag_planner)
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.diag_planner_help), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(cameras, { cameras = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.planner_cameras)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(bitrate, { bitrate = it.filter(Char::isDigit) }, label = { Text(stringResource(R.string.planner_bitrate)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(uplink, { uplink = it }, label = { Text(stringResource(R.string.planner_uplink)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(storage, { storage = it }, label = { Text(stringResource(R.string.planner_storage)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                plan?.let { p ->
                    Text(stringResource(R.string.planner_result_gb, "%.1f".format(p.gbPerDay)))
                    Text(stringResource(R.string.planner_result_hours, "%.1f".format(p.uploadHoursPerDay)))
                    if (p.backlogGrowsDaily) {
                        ErrorText(stringResource(R.string.planner_backlog, "%.1f".format(p.backlogGbPerDay), p.daysUntilLocalFull?.let { "%.1f".format(it) } ?: "-"))
                    } else Text(stringResource(R.string.planner_ok), color = MaterialTheme.colorScheme.primary)
                }
            }

        }
    }
}
