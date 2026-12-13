package com.dparadox.bondcam.ui.gallery

import android.content.Intent
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.media3.ui.AspectRatioFrameLayout
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import com.dparadox.bondcam.core.designsystem.MonoFamily
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.dparadox.bondcam.R
import com.dparadox.bondcam.ui.components.TabHeader
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.database.DownloadJobEntity
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.model.DownloadSource
import com.dparadox.bondcam.core.model.DownloadState
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.data.FileDownloader
import com.dparadox.bondcam.storage.DeleteResult
import com.dparadox.bondcam.storage.RecordingDeleter
import com.dparadox.bondcam.storage.StorageManager
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.formatBytes
import com.dparadox.bondcam.ui.components.formatDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ gallery

@HiltViewModel
class GalleryViewModel @Inject constructor(
    private val recordings: RecordingDao,
    cameras: CameraDao,
    private val deleter: RecordingDeleter,
    private val downloader: FileDownloader,
) : ViewModel() {
    val cameraFilter = MutableStateFlow(0L)
    val cameras: StateFlow<List<CameraEntity>> = cameras.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val files: StateFlow<List<RecordingFileEntity>> = cameraFilter
        .flatMapLatest { recordings.observeFiltered(it, 500) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The recording the delete dialog is open for. */
    val pendingDelete = MutableStateFlow<RecordingFileEntity?>(null)

    /** A short result for a toast: a string resource id. Cleared by the screen once shown. */
    val message = MutableStateFlow<Int?>(null)

    fun togglePin(file: RecordingFileEntity) { viewModelScope.launch { recordings.setPinned(file.fileId, !file.pinned) } }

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

    fun saveToPhone(file: RecordingFileEntity) {
        viewModelScope.launch {
            message.value = if (downloader.saveLocalRecording(file.fileId) != null) R.string.gallery_saved else R.string.gallery_save_failed
        }
    }
}

@Composable
fun GalleryScreen(onOpen: (String) -> Unit, viewModel: GalleryViewModel = hiltViewModel()) {
    val files by viewModel.files.collectAsStateWithLifecycle()
    val cams by viewModel.cameras.collectAsStateWithLifecycle()
    val filter by viewModel.cameraFilter.collectAsStateWithLifecycle()
    val pendingDelete by viewModel.pendingDelete.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dayFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, context.getString(it), Toast.LENGTH_SHORT).show()
            viewModel.message.value = null
        }
    }
    pendingDelete?.let { DeleteDialog(it, onConfirm = viewModel::confirmDelete, onDismiss = viewModel::cancelDelete) }

    var mode by rememberSaveable { mutableIntStateOf(0) }
    val shown = remember(files, mode) {
        when (mode) {
            1 -> files.filter { it.pinned }
            2 -> files.filter { it.primaryMessageId == null && !it.localDeleted }
            else -> files
        }
    }
    val localBytes = remember(files) { files.filter { hasLocalCopy(it) }.sumOf { it.sizeBytes } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TabHeader(
            stringResource(R.string.nav_gallery),
            stringResource(R.string.gallery_sub, files.size, formatBytes(localBytes)),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { BondFilterChip(selected = mode == 0 && filter == 0L, onClick = { mode = 0; viewModel.cameraFilter.value = 0L }, label = { Text(stringResource(R.string.gallery_all)) }) }
            item { BondFilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text(stringResource(R.string.gallery_filter_kept)) }) }
            item { BondFilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text(stringResource(R.string.gallery_filter_not_uploaded)) }) }
            if (cams.size > 1) {
                items(cams, key = { it.id }) { c ->
                    BondFilterChip(selected = filter == c.id, onClick = { viewModel.cameraFilter.value = c.id }, label = { Text(c.name) })
                }
            }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.gallery_empty), style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            val grouped = remember(shown) { shown.groupBy { Instant.ofEpochMilli(it.startMillis).atZone(ZoneId.systemDefault()).toLocalDate() } }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                grouped.forEach { (day, list) ->
                    item(key = "day-$day") {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                dayFormat.format(Date(list.first().startMillis)).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(pluralStringResource(R.plurals.gallery_videos, list.size, list.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(list, key = { it.fileId }) { f ->
                        GalleryRow(
                            f = f,
                            timeFormat = timeFormat,
                            onOpen = { onOpen(f.fileId) },
                            onTogglePin = { viewModel.togglePin(f) },
                            onSave = { viewModel.saveToPhone(f) },
                            onDelete = { viewModel.askDelete(f) },
                        )
                    }
                }
            }
        }
    }
}

private fun hasLocalCopy(f: RecordingFileEntity): Boolean = !f.localDeleted && f.finalPath != null

@Composable
private fun RowMenu(file: RecordingFileEntity, onTogglePin: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.gallery_menu))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(if (file.pinned) R.string.gallery_unpin else R.string.gallery_pin)) },
                onClick = { open = false; onTogglePin() },
            )
            if (hasLocalCopy(file)) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.gallery_save_to_phone)) },
                    onClick = { open = false; onSave() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.gallery_delete), color = MaterialTheme.colorScheme.error) },
                onClick = { open = false; onDelete() },
            )
        }
    }
}

@Composable
internal fun DeleteDialog(file: RecordingFileEntity, onConfirm: (removeEntry: Boolean) -> Unit, onDismiss: () -> Unit) {
    val local = hasLocalCopy(file)
    val inTelegram = file.primaryMessageId != null || file.backupMessageId != null
    var removeEntry by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        when {
                            !local -> R.string.delete_text_cloud_only
                            inTelegram -> R.string.delete_text_in_telegram
                            else -> R.string.delete_text_not_in_telegram
                        },
                    ),
                )
                // Offered only when there is something to keep in the list; otherwise the entry goes with the file.
                if (local && inTelegram) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = removeEntry, onCheckedChange = { removeEntry = it })
                        Text(stringResource(R.string.delete_also_remove))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(removeEntry || !local) }) {
                Text(stringResource(R.string.delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.delete_cancel)) } },
    )
}

private fun storageText(f: RecordingFileEntity): Int = when {
    f.status == TransferStatus.CORRUPTED -> R.string.gallery_corrupted
    f.localDeleted && f.backupMessageId != null -> R.string.gallery_cloud_both
    f.localDeleted -> R.string.gallery_cloud_primary
    f.status == TransferStatus.BACKUP_DONE -> R.string.gallery_local_backed
    f.primaryMessageId != null -> R.string.gallery_local_uploaded
    else -> R.string.gallery_local_only
}

@Composable
private fun Thumbnail(path: String?, duration: String) {
    val bitmap by produceState<Bitmap?>(null, path) {
        value = path?.let { p -> withContext(Dispatchers.IO) { if (File(p).exists()) BitmapFactory.decodeFile(p) else null } }
    }
    Box(
        Modifier.size(104.dp, 68.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Text(
            duration,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
            color = Color.White,
            fontFamily = MonoFamily,
            fontSize = 10.sp,
            maxLines = 1,
        )
    }
}

/**
 * One recording, laid out like the prototype: thumbnail, time range, camera and size, status pills, Keep toggle.
 * Fixes the prototype's "441 MB → 169…" truncation: the size sits in its own text that never ellipsizes,
 * and only the camera name may shorten when space is tight.
 */
@Composable
private fun GalleryRow(
    f: RecordingFileEntity,
    timeFormat: DateFormat,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onOpen)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(f.thumbnailPath, formatDuration(f.durationMs))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "${timeFormat.format(Date(f.startMillis))} – ${timeFormat.format(Date(f.endMillis))}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                softWrap = false,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    f.cameraName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    " · ${formatBytes(f.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                StatusPill(f)
                if (f.pinned) Pill(stringResource(R.string.gallery_kept), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary)
            }
            if (f.clockJump) Text(stringResource(R.string.gallery_clock_jump), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onTogglePin) {
                Icon(
                    if (f.pinned) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = stringResource(if (f.pinned) R.string.gallery_unpin else R.string.gallery_pin),
                    tint = if (f.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
            RowMenu(file = f, onTogglePin = onTogglePin, onSave = onSave, onDelete = onDelete)
        }
    }
}

@Composable
private fun StatusPill(f: RecordingFileEntity) {
    val (bg, fg) = when {
        f.status == TransferStatus.CORRUPTED -> BondStatusColors.LiveContainer to BondStatusColors.Live
        f.primaryMessageId != null || f.localDeleted -> BondStatusColors.HealthyContainer to BondStatusColors.Healthy
        else -> BondStatusColors.WarningContainer to BondStatusColors.Warning
    }
    Pill(stringResource(shortStorageText(f)), bg, fg)
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color) {
    Text(
        text,
        modifier = Modifier.background(bg, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
        color = fg,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        softWrap = false,
    )
}

private fun shortStorageText(f: RecordingFileEntity): Int = when {
    f.status == TransferStatus.CORRUPTED -> R.string.gallery_corrupted_short
    f.localDeleted -> R.string.gallery_in_telegram_short
    f.status == TransferStatus.BACKUP_DONE -> R.string.gallery_backed_up_short
    f.primaryMessageId != null -> R.string.gallery_uploaded_short
    else -> R.string.gallery_not_uploaded_short
}

@Composable
private fun BondFilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        shape = CircleShape,
        leadingIcon = if (selected) { { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) } } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

// ------------------------------------------------------------------ player

sealed interface PlayerState {
    data object Loading : PlayerState
    data class Playing(val path: String) : PlayerState
    data class Remote(val file: RecordingFileEntity) : PlayerState
    data class Downloading(val jobId: Long) : PlayerState
    data class Error(val message: String) : PlayerState
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val recordings: RecordingDao,
    private val downloader: FileDownloader,
    private val storage: StorageManager,
) : ViewModel() {
    private val fileId: String = savedState.get<String>("fileId").orEmpty()
    val state = MutableStateFlow<PlayerState>(PlayerState.Loading)
    val progress = downloader.progress

    init {
        viewModelScope.launch {
            val f = recordings.get(fileId)
            val path = f?.finalPath
            state.value = when {
                f == null -> PlayerState.Error("not found")
                path != null && File(path).exists() -> { storage.lease(fileId); PlayerState.Playing(path) }
                else -> PlayerState.Remote(f)
            }
        }
    }

    fun download(source: DownloadSource) {
        viewModelScope.launch {
            try {
                val id = downloader.enqueue(fileId, source)
                state.value = PlayerState.Downloading(id)
                // Poll the job row until it settles, then play the downloaded copy.
                downloader.observeAll().collect { jobs ->
                    val job = jobs.firstOrNull { it.id == id } ?: return@collect
                    when (job.state) {
                        DownloadState.DONE -> state.value = job.localPath?.let { PlayerState.Playing(it) } ?: PlayerState.Error("missing")
                        DownloadState.FAILED -> state.value = PlayerState.Error(job.lastError ?: "failed")
                        else -> Unit
                    }
                }
            } catch (e: Exception) {
                state.value = PlayerState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun onCleared() { storage.release(fileId) }
}

@Composable
fun PlayerScreen(viewModel: PlayerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenScaffold(title = R.string.player_title) {
        when (val s = state) {
            PlayerState.Loading -> Text(stringResource(R.string.player_loading), Modifier.padding(16.dp))
            is PlayerState.Error -> ErrorText(stringResource(R.string.player_error) + " " + s.message, Modifier.padding(16.dp))
            is PlayerState.Remote -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.player_remote), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.player_remote_size, formatBytes(s.file.sizeBytes)), style = MaterialTheme.typography.bodyMedium)
                if (s.file.primaryMessageId != null) ActionButton(R.string.player_download_primary, { viewModel.download(DownloadSource.PRIMARY) })
                if (s.file.backupMessageId != null) ActionButton(R.string.player_download_backup, { viewModel.download(DownloadSource.BACKUP) }, primary = false)
            }
            is PlayerState.Downloading -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.player_downloading))
                val p = progress[s.jobId]
                if (p != null && p.second > 0) LinearProgressIndicator(progress = { (p.first.toFloat() / p.second).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            is PlayerState.Playing -> {
                val player = remember(s.path) {
                    ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(File(s.path)))); prepare(); playWhenReady = true }
                }
                DisposableEffect(player) { onDispose { player.release() } }
                // Fixes the prototype's small video in a sea of black: the video takes all the space above the
                // controls, and a Fill toggle crops to edge-to-edge when the user prefers no bars at all.
                var fill by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                    AndroidView(
                        factory = {
                            PlayerView(it).apply {
                                this.player = player
                                setBackgroundColor(android.graphics.Color.BLACK)
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                            }
                        },
                        update = { it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT },
                        modifier = Modifier.fillMaxSize(),
                    )
                    FilledTonalIconButton(
                        onClick = { fill = !fill },
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                    ) {
                        Icon(
                            if (fill) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = stringResource(if (fill) R.string.player_fit else R.string.player_fill),
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ downloads

@HiltViewModel
class DownloadsViewModel @Inject constructor(private val downloader: FileDownloader) : ViewModel() {
    val jobs: StateFlow<List<DownloadJobEntity>> = downloader.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val progress = downloader.progress
    val message = MutableStateFlow<String?>(null)

    fun save(id: Long, onUri: (Uri) -> Unit) {
        viewModelScope.launch {
            val uri = downloader.saveToDevice(id)
            if (uri != null) onUri(uri) else message.value = "save failed"
        }
    }
}

@Composable
fun DownloadsScreen(viewModel: DownloadsViewModel = hiltViewModel()) {
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenScaffold(title = R.string.downloads_title) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (jobs.isEmpty()) item { Text(stringResource(R.string.downloads_empty)) }
            items(jobs, key = { it.id }) { job ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(job.title, style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(downloadStateText(job.state)), style = MaterialTheme.typography.bodySmall)
                        progress[job.id]?.let { (d, t) -> if (t > 0) LinearProgressIndicator(progress = { (d.toFloat() / t).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth()) }
                        job.lastError?.let { ErrorText(it) }
                        if (job.state == DownloadState.DONE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ActionButton(R.string.downloads_save, {
                                    viewModel.save(job.id) { uri ->
                                        context.startActivity(
                                            Intent.createChooser(
                                                Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                null,
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun downloadStateText(s: DownloadState): Int = when (s) {
    DownloadState.QUEUED -> R.string.job_pending
    DownloadState.DOWNLOADING -> R.string.job_running
    DownloadState.DONE -> R.string.job_done
    DownloadState.FAILED -> R.string.job_failed
    DownloadState.CANCELLED -> R.string.job_cancelled
}
