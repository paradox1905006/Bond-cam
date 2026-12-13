package com.dparadox.bondcam.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.backup.DbBackupManager
import com.dparadox.bondcam.backup.RestoreOptions
import com.dparadox.bondcam.backup.RestoreReport
import com.dparadox.bondcam.backup.RestoreSource
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.RadioRow
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.SectionTitle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class BackupViewModel @Inject constructor(private val backup: DbBackupManager) : ViewModel() {
    val working = MutableStateFlow(false)
    val step = MutableStateFlow<String?>(null)
    val report = MutableStateFlow<RestoreReport?>(null)
    val backupDone = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            working.value = true
            error.value = null
            try { block() } catch (e: Exception) { error.value = e.message ?: e.javaClass.simpleName } finally { working.value = false }
        }
    }

    fun backupNow() = run {
        report.value = null
        backupDone.value = false
        backup.backupNow()
        backupDone.value = true
    }

    fun restore(source: RestoreSource, days: Int) = run {
        report.value = null
        backupDone.value = false
        report.value = backup.restore(RestoreOptions(source, days)) { step.value = it }
        step.value = null
    }
}

@Composable
fun BackupScreen(viewModel: BackupViewModel = hiltViewModel()) {
    val working by viewModel.working.collectAsStateWithLifecycle()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val report by viewModel.report.collectAsStateWithLifecycle()
    val done by viewModel.backupDone.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var source by remember { mutableStateOf(RestoreSource.BOTH) }
    var days by remember { mutableStateOf(0) }

    ScreenScaffold(title = R.string.backup_title) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.backup_help), style = MaterialTheme.typography.bodyMedium)
            ActionButton(R.string.backup_now, viewModel::backupNow, enabled = !working)
            if (done) Text(stringResource(R.string.backup_done), color = MaterialTheme.colorScheme.primary)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionTitle(R.string.restore_title)
            Text(stringResource(R.string.restore_source), style = MaterialTheme.typography.titleSmall)
            RadioRow(stringResource(R.string.restore_src_both), source == RestoreSource.BOTH) { source = RestoreSource.BOTH }
            RadioRow(stringResource(R.string.restore_src_primary), source == RestoreSource.PRIMARY_DB) { source = RestoreSource.PRIMARY_DB }
            RadioRow(stringResource(R.string.restore_src_backup), source == RestoreSource.BACKUP_DB) { source = RestoreSource.BACKUP_DB }
            Text(stringResource(R.string.restore_range), style = MaterialTheme.typography.titleSmall)
            RadioRow(stringResource(R.string.restore_range_30), days == 30) { days = 30 }
            RadioRow(stringResource(R.string.restore_range_90), days == 90) { days = 90 }
            RadioRow(stringResource(R.string.restore_range_365), days == 365) { days = 365 }
            RadioRow(stringResource(R.string.restore_range_all), days == 0) { days = 0 }
            ActionButton(R.string.restore_go, { viewModel.restore(source, days) }, enabled = !working, primary = false)
            Text(stringResource(R.string.restore_note), style = MaterialTheme.typography.bodySmall)
            step?.let { Text(it) }
            report?.let { r ->
                Text(stringResource(R.string.restore_report_full, r.cameras, r.recordingsAdded, r.recordingsMerged, r.skippedCorrupt, r.filesRead))
            }
            error?.let { ErrorText(it) }
        }
    }
}
