package com.dparadox.bondcam.ui.cameras

import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.model.Camera
import com.dparadox.bondcam.core.model.RtspTransport
import com.dparadox.bondcam.core.model.RtspUrl
import com.dparadox.bondcam.data.CameraRepository
import com.dparadox.bondcam.rtsp.RtspTestResult
import com.dparadox.bondcam.rtsp.RtspsBridge
import com.dparadox.bondcam.runtime.CameraRecState
import com.dparadox.bondcam.runtime.RecordingCoordinator
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import com.dparadox.bondcam.core.designsystem.MonoFamily
import com.dparadox.bondcam.ui.components.CameraPicture
import com.dparadox.bondcam.ui.components.CameraStatePill
import com.dparadox.bondcam.ui.components.HeaderPill
import com.dparadox.bondcam.ui.components.InfoRow
import com.dparadox.bondcam.ui.components.ProtoCard
import com.dparadox.bondcam.ui.components.SectionLabel
import com.dparadox.bondcam.ui.components.TabHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText
import com.dparadox.bondcam.ui.components.RadioRow
import com.dparadox.bondcam.ui.components.EmptyState
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.SwitchRow
import com.dparadox.bondcam.ui.components.formatBytes
import com.dparadox.bondcam.ui.components.formatDuration
import com.dparadox.bondcam.ui.dashboard.camStateText
import dagger.hilt.android.lifecycle.HiltViewModel
import timber.log.Timber
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ list

@HiltViewModel
class CameraListViewModel @Inject constructor(
    private val repository: CameraRepository,
    coordinator: RecordingCoordinator,
    recordings: RecordingDao,
) : ViewModel() {
    fun setAudio(cameraId: Long, enabled: Boolean) { viewModelScope.launch { repository.setAudio(cameraId, enabled) } }
    fun setEnabled(cameraId: Long, enabled: Boolean) { viewModelScope.launch { repository.setEnabled(cameraId, enabled) } }

    /** Newest recording thumbnail per camera, used as the camera's picture. */
    val thumbnails: StateFlow<Map<Long, String?>> = recordings.observeLatestThumbnails()
        .map { list -> list.associate { it.cameraId to it.thumbnailPath } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val items: StateFlow<List<Pair<Camera, CameraRecState?>>> =
        combine(repository.observeAll(), coordinator.states) { cams, states -> cams.map { it to states[it.id] } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun CameraListScreen(onAdd: () -> Unit, onOpen: (Long) -> Unit, viewModel: CameraListViewModel = hiltViewModel()) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnails.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TabHeader(
            stringResource(R.string.nav_cameras),
            if (items.isEmpty()) null else pluralStringResource(R.plurals.cam_count_sub, items.size, items.size),
            action = { HeaderPill(stringResource(R.string.cam_add), Icons.Filled.Add, onAdd) },
        )
        if (items.isEmpty()) {
            EmptyState(R.string.cam_empty_title, R.string.cam_empty_body, actionLabel = R.string.cam_add, onAction = onAdd)
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items, key = { it.first.id }) { (cam, state) ->
                    val recording = cam.enabled && state is CameraRecState.Recording
                    val reconnecting = cam.enabled && (state is CameraRecState.Reconnecting || state == CameraRecState.Connecting)
                    val nameUpper = cam.name.uppercase()
                    ProtoCard(Modifier.fillMaxWidth(), onClick = { onOpen(cam.id) }) {
                        CameraPicture(
                            thumbnailPath = thumbs[cam.id],
                            modifier = Modifier.fillMaxWidth().height(170.dp),
                            corner = 0.dp,
                            dim = if (!cam.enabled) 0.6f else if (reconnecting) 0.5f else 0f,
                            live = recording,
                            topLabel = when {
                                !cam.enabled -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_disabled), nameUpper)
                                recording -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_rec), nameUpper)
                                reconnecting -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_reconnecting_short), nameUpper)
                                else -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_standby), nameUpper)
                            },
                            centerLabel = when {
                                !cam.enabled -> stringResource(R.string.cam_label_disabled)
                                reconnecting -> stringResource(R.string.cam_label_reconnecting)
                                else -> null
                            },
                            bottomRight = (state as? CameraRecState.Recording)?.takeIf { cam.enabled }?.let { hms(now - it.sinceMillis) },
                        )
                        Row(
                            Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(cam.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    CameraStatePill(state, cam.enabled)
                                }
                                Text(
                                    (if (cam.secure) "rtsps" else "rtsp") + "://" + (if (cam.username.isNotEmpty()) cam.username + ":\u2022\u2022\u2022\u2022@" else "") + "${cam.host}:${cam.port}${cam.path}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = MonoFamily, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (cam.needsPassword) ErrorText(stringResource(R.string.cam_needs_password))
                            }
                            Switch(
                                checked = cam.enabled,
                                onCheckedChange = { viewModel.setEnabled(cam.id, it) },
                                thumbContent = if (cam.enabled) {
                                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
                                } else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 01:15:15 style hours, minutes and seconds. */
private fun hms(ms: Long): String {
    val t = (ms / 1_000).coerceAtLeast(0)
    return "%02d:%02d:%02d".format(t / 3_600, (t / 60) % 60, t % 60)
}

// ------------------------------------------------------------------ details

/** Why recording keeps reconnecting: a plain-language hint plus the recorder engine's own last lines (passwords are masked). */
@Composable
private fun RecorderFailure(state: CameraRecState.Reconnecting) {
    val reason = state.reason ?: return
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ErrorText(stringResource(recorderHint(reason)))
        Text(stringResource(R.string.cam_rec_engine_said), style = MaterialTheme.typography.labelMedium)
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(reason.takeLast(500), style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
    }
}

private fun recorderHint(raw: String): Int {
    val t = raw.lowercase()
    return when {
        "connection refused" in t -> R.string.cam_rec_hint_refused
        "401 " in t || "unauthorized" in t || "authorization failed" in t -> R.string.cam_rec_hint_auth
        "404 " in t || "404 not found" in t -> R.string.cam_rec_hint_path
        "tls" in t || "ssl" in t || "certificate" in t || "handshake" in t -> R.string.cam_rec_hint_tls
        "option" in t && "not found" in t -> R.string.cam_rec_hint_option
        "timed out" in t || "timeout" in t -> R.string.cam_rec_hint_timeout
        "permission denied" in t || "no such file" in t || "read-only" in t || "no space" in t -> R.string.cam_rec_hint_storage
        "invalid data" in t || "codec parameters" in t || "non-existing pps" in t -> R.string.cam_rec_hint_format
        "(no output)" in t -> R.string.cam_rec_hint_silent
        else -> R.string.cam_rec_hint_other
    }
}


@HiltViewModel
class CameraDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CameraRepository,
    coordinator: RecordingCoordinator,
    recordings: RecordingDao,
) : ViewModel() {
    private val id: Long = savedState.get<Long>("id") ?: 0L
    val camera: StateFlow<Camera?> = repository.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val state: StateFlow<CameraRecState?> = coordinator.states.let { flow ->
        combine(flow, repository.observe(id)) { s, _ -> s[id] }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }
    val files: StateFlow<List<RecordingFileEntity>> = recordings.observeForCamera(id, 20)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun delete(onDone: () -> Unit) { viewModelScope.launch { repository.delete(id); onDone() } }
    fun setAudio(enabled: Boolean) { viewModelScope.launch { repository.setAudio(id, enabled) } }
    val thumbnail: StateFlow<String?> = recordings.observeForCamera(id, 10)
        .map { list -> list.firstOrNull { it.thumbnailPath != null }?.thumbnailPath }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun CameraDetailScreen(
    onEdit: (Long) -> Unit,
    onPreview: (Long) -> Unit,
    onOpenFile: (String) -> Unit,
    onDeleted: () -> Unit,
    viewModel: CameraDetailViewModel = hiltViewModel(),
) {
    val camera by viewModel.camera.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val cam = camera
    val thumb by viewModel.thumbnail.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    ScreenScaffold(
        titleText = cam?.name ?: stringResource(R.string.cam_details_title),
        actions = {
            if (cam != null) {
                IconButton(onClick = { onEdit(cam.id) }) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.cam_edit))
                }
            }
        },
    ) {
        if (cam == null) return@ScreenScaffold
        val recording = cam.enabled && state is CameraRecState.Recording
        val reconnecting = cam.enabled && (state is CameraRecState.Reconnecting || state == CameraRecState.Connecting)
        val nameUpper = cam.name.uppercase()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                CameraPicture(
                    thumbnailPath = thumb,
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    corner = 20.dp,
                    dim = if (!cam.enabled) 0.6f else if (reconnecting) 0.5f else 0f,
                    live = recording,
                    topLabel = when {
                        !cam.enabled -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_disabled), nameUpper)
                        recording -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_rec), nameUpper)
                        reconnecting -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_reconnecting_short), nameUpper)
                        else -> stringResource(R.string.cam_label_pair, stringResource(R.string.cam_label_standby), nameUpper)
                    },
                    centerLabel = when {
                        !cam.enabled -> stringResource(R.string.cam_label_disabled)
                        reconnecting -> stringResource(R.string.cam_label_reconnecting)
                        else -> null
                    },
                    bottomRight = (state as? CameraRecState.Recording)?.takeIf { cam.enabled }?.let { hms(now - it.sinceMillis) },
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    CameraStatePill(state, cam.enabled)
                    (state as? CameraRecState.Recording)?.takeIf { cam.enabled }?.let {
                        Text(hms(now - it.sinceMillis), fontFamily = MonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(R.string.cam_preview, { onPreview(cam.id) }, modifier = Modifier.weight(1f))
                    ActionButton(
                        if (cam.audioEnabled) R.string.cam_sound_on else R.string.cam_sound_muted,
                        { viewModel.setAudio(!cam.audioEnabled) },
                        modifier = Modifier.weight(1f), primary = false,
                    )
                }
            }
            if (!cam.enabled) {
                item {
                    ProtoCard(Modifier.fillMaxWidth(), tint = MaterialTheme.colorScheme.onSurfaceVariant) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(R.string.cam_switched_off_title), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(R.string.cam_switched_off_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else if (state is CameraRecState.Reconnecting) {
                item {
                    ProtoCard(Modifier.fillMaxWidth(), tint = BondStatusColors.Warning) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.cam_why_not_recording), style = MaterialTheme.typography.titleSmall, color = BondStatusColors.Warning)
                            RecorderFailure(state as CameraRecState.Reconnecting)
                        }
                    }
                }
            }
            item { SectionLabel(stringResource(R.string.cam_connection)) }
            item {
                ProtoCard(Modifier.fillMaxWidth()) {
                    InfoRow(
                        Icons.Outlined.Link, MaterialTheme.colorScheme.primary, stringResource(R.string.cam_address),
                        (if (cam.secure) "rtsps" else "rtsp") + "://" + (if (cam.username.isNotEmpty()) cam.username + ":\u2022\u2022\u2022\u2022@" else "") + "${cam.host}:${cam.port}${cam.path}",
                        mono = true, divider = false,
                    )
                    InfoRow(
                        Icons.Outlined.Shield, MaterialTheme.colorScheme.primary, stringResource(R.string.cam_transport_row),
                        stringResource(
                            R.string.cam_transport_value,
                            if (cam.transport == RtspTransport.TCP) "TCP" else "UDP",
                            stringResource(if (cam.secure) R.string.cam_rtsps_tls else R.string.cam_plain_rtsp),
                        ),
                    )
                    InfoRow(
                        Icons.Outlined.Mic, if (cam.audioEnabled) BondStatusColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                        stringResource(R.string.cam_sound),
                        stringResource(if (cam.audioEnabled) R.string.cam_sound_recorded else R.string.cam_sound_not_recorded),
                    )
                }
            }
            item {
                if (!confirmDelete) ActionButton(R.string.cam_delete, { confirmDelete = true }, primary = false)
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ErrorText(stringResource(R.string.cam_delete_confirm))
                    ActionButton(R.string.cam_delete_yes, { viewModel.delete(onDeleted) })
                }
            }
            item { SectionLabel(stringResource(R.string.cam_recent)) }
            items(files, key = { it.fileId }) { f ->
                ProtoCard(Modifier.fillMaxWidth(), onClick = { onOpenFile(f.fileId) }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(f.startMillis)), style = MaterialTheme.typography.titleSmall)
                        Text("${formatDuration(f.durationMs)} \u00B7 ${formatBytes(f.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ edit

@HiltViewModel
class CameraEditViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CameraRepository,
) : ViewModel() {
    val id: Long = savedState.get<Long>("id") ?: 0L
    val loaded = MutableStateFlow<Camera?>(null)
    val testing = MutableStateFlow(false)
    val result = MutableStateFlow<RtspTestResult?>(null)
    val saveError = MutableStateFlow<String?>(null)

    init { if (id != 0L) viewModelScope.launch { loaded.value = repository.get(id) } }

    fun test(camera: Camera, password: String) {
        viewModelScope.launch {
            testing.value = true
            val pw = password.ifEmpty { repository.password(id).orEmpty() }
            result.value = repository.test(camera, pw)
            testing.value = false
        }
    }

    fun save(camera: Camera, password: String, onDone: () -> Unit) {
        viewModelScope.launch {
            if (camera.name.isBlank() || camera.host.isBlank()) { saveError.value = "missing"; return@launch }
            repository.save(camera, password)
            onDone()
        }
    }
}

@Composable
fun CameraEditScreen(onDone: () -> Unit, viewModel: CameraEditViewModel = hiltViewModel()) {
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    val saveError by viewModel.saveError.collectAsStateWithLifecycle()
    val isNew = viewModel.id == 0L

    var name by remember(loaded) { mutableStateOf(loaded?.name.orEmpty()) }
    var host by remember(loaded) { mutableStateOf(loaded?.host.orEmpty()) }
    var port by remember(loaded) { mutableStateOf((loaded?.port ?: 554).toString()) }
    var path by remember(loaded) { mutableStateOf(loaded?.path ?: "/") }
    var user by remember(loaded) { mutableStateOf(loaded?.username.orEmpty()) }
    var password by remember(loaded) { mutableStateOf("") }
    var transport by remember(loaded) { mutableStateOf(loaded?.transport ?: RtspTransport.TCP) }
    var enabled by remember(loaded) { mutableStateOf(loaded?.enabled ?: true) }
    var audio by remember(loaded) { mutableStateOf(loaded?.audioEnabled ?: false) }
    var secure by remember(loaded) { mutableStateOf(loaded?.secure ?: false) }
    var pasted by remember { mutableStateOf("") }
    var pasteInvalid by remember { mutableStateOf(false) }
    var pasteFixed by remember { mutableStateOf(false) }

    fun build() = Camera(
        id = viewModel.id, name = name, host = host.trim(), port = port.toIntOrNull() ?: (if (secure) 322 else 554),
        path = path.ifBlank { "/" }, username = user, transport = transport, enabled = enabled, audioEnabled = audio,
        secure = secure,
    )

    fun applyPasted() {
        val p = RtspUrl.parse(pasted)
        if (p == null) {
            // Most common mistake: ':' typed instead of '.' inside the IP address. Correct it and let the person check.
            val fix = RtspUrl.suggestFix(pasted)
            if (fix != null) { pasted = fix; pasteFixed = true; pasteInvalid = false } else { pasteInvalid = true; pasteFixed = false }
            return
        }
        pasteInvalid = false
        pasteFixed = false
        secure = p.secure; host = p.host; port = p.port.toString(); path = p.path
        if (p.username.isNotEmpty()) user = p.username
        if (p.password.isNotEmpty()) password = p.password
        pasted = ""
    }

    // An address that was pasted but not applied is applied now, so Test and Save never use empty fields by mistake.
    fun usePastedAddress(): Boolean {
        if (pasted.isNotBlank()) applyPasted()
        return pasted.isBlank()
    }

    // The test found that the camera only answers RTSPS: turn the switch on (and move the standard port) for the person.
    LaunchedEffect(result) {
        if (result?.secureDetected == true) {
            secure = true
            if (port == "554") port = "322"
        }
    }

    ScreenScaffold(title = if (isNew) R.string.cam_add else R.string.cam_edit) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                pasted, { pasted = it; pasteInvalid = false; pasteFixed = false }, label = { Text(stringResource(R.string.cam_field_url)) }, singleLine = true,
                supportingText = {
                    Text(stringResource(when {
                        pasteInvalid -> R.string.cam_url_invalid
                        pasteFixed -> R.string.cam_url_fixed
                        else -> R.string.cam_url_help
                    }))
                },
                isError = pasteInvalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            ActionButton(R.string.cam_url_apply, { applyPasted() }, enabled = pasted.isNotBlank(), primary = false)
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.cam_field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(host, { host = it }, label = { Text(stringResource(R.string.cam_field_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.cam_field_port)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(path, { path = it }, label = { Text(stringResource(R.string.cam_field_path)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.cam_field_user)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(stringResource(if (isNew) R.string.cam_field_password else R.string.cam_field_password_keep)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.cam_transport), style = MaterialTheme.typography.titleSmall)
            RadioRow(stringResource(R.string.cam_transport_tcp), transport == RtspTransport.TCP) { transport = RtspTransport.TCP }
            RadioRow(stringResource(R.string.cam_transport_udp), transport == RtspTransport.UDP) { transport = RtspTransport.UDP }
            SwitchRow(
                R.string.cam_secure, secure,
                { on ->
                    secure = on
                    // Move the port only when it still holds the other protocol's standard value.
                    if (on && port == "554") port = "322" else if (!on && port == "322") port = "554"
                },
                summary = R.string.cam_secure_summary,
            )
            SwitchRow(R.string.cam_enabled, enabled, { enabled = it })
            SwitchRow(R.string.cam_audio, audio, { audio = it }, summary = R.string.cam_audio_legal)
            ActionButton(R.string.cam_test, { if (usePastedAddress()) viewModel.test(build(), password) }, enabled = !testing && (host.isNotBlank() || pasted.isNotBlank()))
            result?.let { r ->
                Text(stringResource(testResultText(r)), color = if (r.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                if (r.secureDetected) Text(stringResource(R.string.cam_test_secure_detected), style = MaterialTheme.typography.bodySmall)
                val maybeSecure = !secure && !r.secureDetected && (r.failure == RtspTestResult.Failure.TIMEOUT || r.failure == RtspTestResult.Failure.PROTOCOL)
                if (maybeSecure) Text(stringResource(R.string.cam_test_try_secure), style = MaterialTheme.typography.bodySmall)
            }
            result?.takeIf { it.ok }?.let { r ->
                Text(stringResource(R.string.cam_test_codec, r.videoCodec ?: "?", if (r.hasAudio) (r.audioCodec ?: "yes") else "no"))
                if (r.videoCodec?.contains("265") == true) Text(stringResource(R.string.cam_test_hevc), style = MaterialTheme.typography.bodySmall)
            }
            if (saveError != null) ErrorText(stringResource(R.string.cam_save_missing))
            ActionButton(R.string.cam_save, { if (usePastedAddress()) viewModel.save(build(), password, onDone) }, Modifier.fillMaxWidth())
        }
    }
}

private fun testResultText(r: RtspTestResult): Int = when {
    r.ok -> R.string.cam_test_ok
    r.failure == RtspTestResult.Failure.AUTH_FAILED -> R.string.cam_test_auth
    r.failure == RtspTestResult.Failure.NOT_FOUND -> R.string.cam_test_path
    r.failure == RtspTestResult.Failure.TIMEOUT -> R.string.cam_test_timeout
    r.failure == RtspTestResult.Failure.UNREACHABLE -> R.string.cam_test_unreachable
    r.failure == RtspTestResult.Failure.TLS -> R.string.cam_test_tls
    else -> R.string.cam_test_other
}

// ------------------------------------------------------------------ live preview

@HiltViewModel
class PreviewViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CameraRepository,
    recorder: RecordingCoordinator,
) : ViewModel() {
    private val id: Long = savedState.get<Long>("id") ?: 0L
    val url = MutableStateFlow<String?>(null)

    /** True while this camera is being recorded: many cameras allow only one viewer, so the preview may stay black then. */
    val recordingNow: StateFlow<Boolean> = recorder.states
        .map { it[id].let { s -> s is CameraRecState.Recording || s is CameraRecState.Connecting } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** For rtsps:// cameras: a loopback bridge that adds TLS, because the built-in player only speaks plain rtsp://. */
    private var bridge: RtspsBridge? = null

    init {
        viewModelScope.launch {
            val cam = repository.get(id) ?: return@launch
            val password = repository.password(id)
            if (cam.secure) {
                val b = RtspsBridge(cam.host, cam.port)
                bridge = b
                url.value = RtspUrl.build(cam.copy(host = "127.0.0.1", port = b.localPort, secure = false), password)
            } else {
                url.value = RtspUrl.build(cam, password)
            }
        }
    }

    override fun onCleared() {
        bridge?.close()
        bridge = null
        super.onCleared()
    }
}

/** What the preview is doing right now, shown on top of the picture so a black screen is never a mystery. */
private sealed interface PreviewStatus {
    data object Connecting : PreviewStatus
    data object WaitingPicture : PreviewStatus
    data class Playing(val width: Int, val height: Int) : PreviewStatus
    data class UnsupportedCodec(val mime: String) : PreviewStatus
    data object NoVideoTrack : PreviewStatus
    data object NoPicture : PreviewStatus
    data class Failed(val code: String) : PreviewStatus
}

private const val NO_PICTURE_AFTER_MS = 12_000L

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LivePreviewScreen(viewModel: PreviewViewModel = hiltViewModel()) {
    val url by viewModel.url.collectAsStateWithLifecycle()
    val recordingNow by viewModel.recordingNow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // The stream is dropped when the app goes to the background (no hidden connection, no sound) and restarted on return.
    var visible by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    var muted by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) visible = false
            if (event == Lifecycle.Event.ON_START) visible = true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    ScreenScaffold(title = R.string.cam_preview) {
        val target = url
        if (target == null || !visible) {
            Text(stringResource(R.string.cam_preview_loading), Modifier.padding(16.dp))
        } else {
            var status by remember(target, attempt) { mutableStateOf<PreviewStatus>(PreviewStatus.Connecting) }
            val player = remember(target, attempt) { createRtspPlayer(context, target) { status = it(status) } }
            LaunchedEffect(player, muted) { player.volume = if (muted) 0f else 1f }
            DisposableEffect(player) { onDispose { player.release() } }
            // No picture after a while: tell the person what to try instead of leaving a black box.
            LaunchedEffect(player) {
                delay(NO_PICTURE_AFTER_MS)
                val s = status
                if (s is PreviewStatus.Connecting || s is PreviewStatus.WaitingPicture) {
                    Timber.tag("Preview").w("no picture after %d s (status=%s)", NO_PICTURE_AFTER_MS / 1000, s)
                    status = PreviewStatus.NoPicture
                }
            }
            Box(Modifier.fillMaxWidth().height(260.dp).background(Color.Black)) {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.view_preview_player, null) as PlayerView).also { it.player = player }
                    },
                    update = { if (it.player !== player) it.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
                val label = previewStatusText(status)
                if (status !is PreviewStatus.Playing) {
                    Text(
                        label,
                        Modifier.align(Alignment.Center).padding(24.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            val s = status
            if (s is PreviewStatus.Playing) {
                Text(stringResource(R.string.cam_preview_playing, s.width, s.height), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton(R.string.cam_preview_retry, { attempt++ }, primary = s is PreviewStatus.NoPicture || s is PreviewStatus.Failed || s is PreviewStatus.UnsupportedCodec)
                ActionButton(if (muted) R.string.cam_preview_sound_on else R.string.cam_preview_sound_off, { muted = !muted }, primary = false)
            }
            if (s is PreviewStatus.NoPicture || s is PreviewStatus.Failed) {
                ErrorText(stringResource(R.string.cam_preview_failed), Modifier.padding(horizontal = 16.dp))
                if (recordingNow) ErrorText(stringResource(R.string.cam_preview_busy_recording), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Text(stringResource(R.string.cam_preview_note), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun previewStatusText(status: PreviewStatus): String = when (status) {
    PreviewStatus.Connecting -> stringResource(R.string.cam_preview_connecting)
    PreviewStatus.WaitingPicture -> stringResource(R.string.cam_preview_waiting)
    is PreviewStatus.Playing -> ""
    is PreviewStatus.UnsupportedCodec -> stringResource(R.string.cam_preview_codec, status.mime)
    PreviewStatus.NoVideoTrack -> stringResource(R.string.cam_preview_no_video)
    PreviewStatus.NoPicture -> stringResource(R.string.cam_preview_nopicture)
    is PreviewStatus.Failed -> stringResource(R.string.cam_preview_error, status.code)
}

/**
 * Builds the player. [onStatus] receives a function that maps the old status to the new one, so the caller can keep the
 * latest state (a picture that already arrived is never replaced by "waiting").
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun createRtspPlayer(context: Context, url: String, onStatus: ((PreviewStatus) -> PreviewStatus) -> Unit): ExoPlayer {
    val source = RtspMediaSource.Factory().setForceUseRtpTcp(true).createMediaSource(MediaItem.fromUri(Uri.parse(url)))
    return ExoPlayer.Builder(context).build().apply {
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                Timber.tag("Preview").i("player state %s", playbackStateName(playbackState))
                when (playbackState) {
                    Player.STATE_READY -> onStatus { if (it is PreviewStatus.Connecting) PreviewStatus.WaitingPicture else it }
                    Player.STATE_ENDED -> onStatus { if (it is PreviewStatus.Playing) it else PreviewStatus.Failed("ended") }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                var video = false
                var videoSupported = false
                var firstVideoMime = ""
                for (g in tracks.groups) {
                    val mime = g.mediaTrackGroup.getFormat(0).sampleMimeType.orEmpty()
                    Timber.tag("Preview").i("track type=%d mime=%s supported=%s", g.type, mime, g.isSupported)
                    if (g.type == C.TRACK_TYPE_VIDEO) {
                        video = true
                        if (firstVideoMime.isEmpty()) firstVideoMime = mime
                        if (g.isSupported) videoSupported = true
                    }
                }
                if (tracks.groups.isEmpty()) return
                when {
                    !video -> onStatus { if (it is PreviewStatus.Playing) it else PreviewStatus.NoVideoTrack }
                    !videoSupported -> onStatus { PreviewStatus.UnsupportedCodec(firstVideoMime) }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                Timber.tag("Preview").i("video size %dx%d", videoSize.width, videoSize.height)
            }

            override fun onRenderedFirstFrame() {
                val size = videoSize
                Timber.tag("Preview").i("first picture rendered (%dx%d)", size.width, size.height)
                onStatus { PreviewStatus.Playing(size.width, size.height) }
            }

            override fun onPlayerError(error: PlaybackException) {
                Timber.tag("Preview").w("player error %s: %s (cause: %s)", error.errorCodeName, error.message, error.cause?.message)
                onStatus { PreviewStatus.Failed(error.errorCodeName) }
            }
        })
        volume = 0f
        setMediaSource(source)
        prepare()
        playWhenReady = true
    }
}

private fun playbackStateName(state: Int) = when (state) {
    Player.STATE_IDLE -> "idle"
    Player.STATE_BUFFERING -> "buffering"
    Player.STATE_READY -> "ready"
    Player.STATE_ENDED -> "ended"
    else -> state.toString()
}
