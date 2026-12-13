package com.dparadox.bondcam.ui.queue

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.platform.LocalContext
import com.dparadox.bondcam.runtime.BondCamRuntime
import com.dparadox.bondcam.storage.DeleteResult
import com.dparadox.bondcam.storage.RecordingDeleter
import com.dparadox.bondcam.ui.gallery.DeleteDialog
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.database.TransferDao
import com.dparadox.bondcam.core.database.TransferJobEntity
import com.dparadox.bondcam.core.model.JobKind
import com.dparadox.bondcam.core.model.JobState
import com.dparadox.bondcam.runtime.BlockReason
import com.dparadox.bondcam.runtime.JobStage
import com.dparadox.bondcam.runtime.TransferManager
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.EmptyState
import com.dparadox.bondcam.ui.components.NoticeCard
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.formatBytes
import com.dparadox.bondcam.ui.dashboard.blockText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class QueueViewModel @Inject constructor(
    dao: TransferDao,
    recordings: RecordingDao,
    private val manager: TransferManager,
    private val deleter: RecordingDeleter,
    runtime: BondCamRuntime,
) : ViewModel() {
    /** False while BondCam is stopped: nothing is uploading then, whatever the saved job state says. */
    val appRunning = runtime.running

    /** The video the delete dialog is open for. */
    val pendingDelete = MutableStateFlow<RecordingFileEntity?>(null)

    /** A short message (string resource) for the screen to show once. */
    val message = MutableStateFlow<Int?>(null)

    fun askDelete(file: RecordingFileEntity) { pendingDelete.value = file }
    fun cancelDelete() { pendingDelete.value = null }
    fun confirmDelete(removeEntry: Boolean) {
        val file = pendingDelete.value ?: return
        pendingDelete.value = null
        viewModelScope.launch {
            message.value = when (val r = deleter.delete(file.fileId, removeEntry)) {
                DeleteResult.Done -> R.string.delete_done
                is DeleteResult.Blocked -> r.reason
            }
        }
    }
    fun removeFromQueue(id: Long) { viewModelScope.launch { manager.removeFromQueue(id) } }

    val jobs: StateFlow<List<TransferJobEntity>> = dao.observeRecent(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The recordings behind the jobs, by file id, so each job can show which video it is. */
    val videos: StateFlow<Map<String, RecordingFileEntity>> = recordings.observeLatest(500)
        .map { list -> list.associateBy { it.fileId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val blocked = manager.blocked
    val progress = manager.progress
    val stages = manager.stages
    val speed = manager.throughputBytesPerSecond
    fun retry(id: Long) { viewModelScope.launch { manager.retry(id) } }
    fun cancel(id: Long) { viewModelScope.launch { manager.cancel(id) } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueueScreen(viewModel: QueueViewModel = hiltViewModel()) {
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val blocked by viewModel.blocked.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val speed by viewModel.speed.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val stages by viewModel.stages.collectAsStateWithLifecycle()
    val appRunning by viewModel.appRunning.collectAsStateWithLifecycle()
    val pendingDelete by viewModel.pendingDelete.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let { Toast.makeText(context, context.getString(it), Toast.LENGTH_SHORT).show(); viewModel.message.value = null }
    }
    pendingDelete?.let { DeleteDialog(it, onConfirm = viewModel::confirmDelete, onDismiss = viewModel::cancelDelete) }
    var menuId by rememberSaveable { mutableStateOf<Long?>(null) }
    jobs.firstOrNull { it.id == menuId }?.let { job ->
        val video = videos[job.fileId]
        JobActionsDialog(
            job = job,
            appRunning = appRunning,
            title = videoTitle(video, remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }),
            hasLocalCopy = video != null && !video.localDeleted && video.finalPath != null,
            onRetry = { viewModel.retry(job.id); menuId = null },
            onCancel = { viewModel.cancel(job.id); menuId = null },
            onRemove = { viewModel.removeFromQueue(job.id); menuId = null },
            onDeleteVideo = { video?.let { viewModel.askDelete(it) }; menuId = null },
            onClose = { menuId = null },
        )
    }
    val dateTime = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }

    // The detail view reads the live job, so its progress keeps moving while it is open.
    jobs.firstOrNull { it.id == selectedId }?.let { job ->
        UploadDetailDialog(
            job = job,
            video = videos[job.fileId],
            appRunning = appRunning,
            progress = progress[job.id],
            stage = stages[job.id],
            title = videoTitle(videos[job.fileId], dateTime),
            onClose = { selectedId = null },
        )
    }

    ScreenScaffold(title = R.string.queue_title) {
        if (jobs.isEmpty()) {
            EmptyState(R.string.queue_empty_title, R.string.queue_empty)
            return@ScreenScaffold
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (blocked != BlockReason.NONE) item { NoticeCard(stringResource(blockText(blocked))) }
            if (speed > 0) item { Text(stringResource(R.string.queue_speed, formatBytes(speed)), style = MaterialTheme.typography.bodyMedium) }
            item { Text(stringResource(R.string.queue_detail_tap_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(jobs, key = { it.id }) { job ->
                Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = { selectedId = job.id }, onLongClick = { menuId = job.id })) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(videoTitle(videos[job.fileId], dateTime), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(if (job.kind == JobKind.PRIMARY_UPLOAD) R.string.queue_kind_upload else R.string.queue_kind_backup) +
                                " - " + stringResource(jobStateText(job.state, appRunning)),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(formatBytes(job.bytesTotal), style = MaterialTheme.typography.bodySmall)
                        progress[job.id]?.let { (done, total) ->
                            if (total > 0) LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        }
                        if (job.attempts > 0) Text(stringResource(R.string.queue_attempts, job.attempts), style = MaterialTheme.typography.bodySmall)
                        job.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canRetry(job.state, appRunning)) {
                                ActionButton(R.string.queue_retry, { viewModel.retry(job.id) })
                            }
                            if (job.state != JobState.DONE && job.state != JobState.CANCELLED) {
                                ActionButton(R.string.queue_cancel, { viewModel.cancel(job.id) }, primary = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun videoTitle(video: RecordingFileEntity?, format: DateFormat): String =
    if (video == null) stringResource(R.string.queue_detail_unknown_video)
    else "${video.cameraName}  ${format.format(Date(video.startMillis))}"

@Composable
private fun UploadDetailDialog(
    job: TransferJobEntity,
    video: RecordingFileEntity?,
    appRunning: Boolean,
    progress: Pair<Long, Long>?,
    stage: JobStage?,
    title: String,
    onClose: () -> Unit,
) {
    val done = progress?.first ?: 0L
    val total = progress?.second?.takeIf { it > 0 } ?: job.bytesTotal
    val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f

    // Live speed from how fast the byte counter moves while this view is open.
    var lastSample by remember(job.id) { mutableStateOf<Pair<Long, Long>?>(null) }
    var liveSpeed by remember(job.id) { mutableStateOf(0L) }
    LaunchedEffect(done) {
        val now = SystemClock.elapsedRealtime()
        lastSample?.let { (t, d) ->
            val dt = now - t
            if (dt > 0 && done > d) {
                val instant = (done - d) * 1000 / dt
                liveSpeed = if (liveSpeed == 0L) instant else (liveSpeed * 0.6 + instant * 0.4).toLong()
            }
        }
        lastSample = now to done
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(if (job.kind == JobKind.PRIMARY_UPLOAD) R.string.queue_kind_upload else R.string.queue_kind_backup) +
                        " - " + stringResource(jobStateText(job.state, appRunning)),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (job.state == JobState.RUNNING && appRunning) {
                    Text(
                        stringResource(
                            when {
                                job.kind == JobKind.BACKUP_COPY -> R.string.queue_stage_copying
                                stage == JobStage.COMPRESSING -> R.string.queue_stage_compressing
                                stage == JobStage.UPLOADING -> R.string.queue_stage_uploading
                                else -> R.string.queue_stage_waiting
                            },
                        ),
                    )
                    if (stage == JobStage.COMPRESSING) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.queue_detail_compress_note), style = MaterialTheme.typography.bodySmall)
                    } else {
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            stringResource(R.string.queue_detail_progress, formatBytes(done), formatBytes(total), (fraction * 100).toInt()),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (liveSpeed > 0) {
                            Text(stringResource(R.string.queue_detail_speed, formatBytes(liveSpeed)), style = MaterialTheme.typography.bodySmall)
                            val secondsLeft = ((total - done) / liveSpeed).coerceAtLeast(0)
                            Text(stringResource(R.string.queue_detail_eta, formatEta(secondsLeft)), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text(formatBytes(job.bytesTotal), style = MaterialTheme.typography.bodyMedium)
                }
                if (job.attempts > 0) Text(stringResource(R.string.queue_attempts, job.attempts), style = MaterialTheme.typography.bodySmall)
                job.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.queue_detail_close)) } },
    )
}

private fun formatEta(seconds: Long): String = when {
    seconds >= 3600 -> "%dh %02dm".format(seconds / 3600, (seconds % 3600) / 60)
    seconds >= 60 -> "%dm %02ds".format(seconds / 60, seconds % 60)
    else -> "%ds".format(seconds)
}

/** Retry makes sense for anything that is not finished and not running right now. */
private fun canRetry(s: JobState, appRunning: Boolean): Boolean = when (s) {
    JobState.FAILED, JobState.RETRY_WAIT, JobState.WAITING, JobState.CANCELLED, JobState.PAUSED -> true
    JobState.RUNNING -> !appRunning
    else -> false
}

/** Long press on a queue entry: every action that applies to it, including removing the video from the phone. */
@Composable
private fun JobActionsDialog(
    job: TransferJobEntity,
    appRunning: Boolean,
    title: String,
    hasLocalCopy: Boolean,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onDeleteVideo: () -> Unit,
    onClose: () -> Unit,
) {
    val runningNow = job.state == JobState.RUNNING && appRunning
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                if (canRetry(job.state, appRunning) || job.state == JobState.PENDING) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.queue_retry)) }
                }
                if (job.state != JobState.DONE && job.state != JobState.CANCELLED) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.queue_cancel)) }
                }
                TextButton(onClick = onRemove) { Text(stringResource(R.string.queue_remove_entry)) }
                if (hasLocalCopy) {
                    TextButton(onClick = onDeleteVideo) {
                        Text(stringResource(R.string.queue_delete_video), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (runningNow) Text(stringResource(R.string.queue_running_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.queue_detail_close)) } },
    )
}

private fun jobStateText(s: JobState, appRunning: Boolean): Int = when (s) {
    JobState.RUNNING -> if (appRunning) R.string.job_running else R.string.job_stopped_waiting
    JobState.PENDING -> R.string.job_pending
    JobState.WAITING -> R.string.job_waiting
    JobState.RETRY_WAIT -> R.string.job_retry
    JobState.PAUSED -> R.string.job_paused
    JobState.DONE -> R.string.job_done
    JobState.FAILED -> R.string.job_failed
    JobState.CANCELLED -> R.string.job_cancelled
}
