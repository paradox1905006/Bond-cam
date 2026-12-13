package com.dparadox.bondcam.ui.dashboard

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.DeviceRole
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.logic.SafetyLevel
import com.dparadox.bondcam.runtime.BlockReason
import com.dparadox.bondcam.runtime.BondCamRuntime
import com.dparadox.bondcam.runtime.CameraRecState
import com.dparadox.bondcam.runtime.HealthMonitor
import com.dparadox.bondcam.runtime.HealthState
import com.dparadox.bondcam.runtime.RecordingCoordinator
import com.dparadox.bondcam.runtime.ServiceController
import com.dparadox.bondcam.runtime.TransferManager
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.GlassPanel
import com.dparadox.bondcam.ui.components.CameraPicture
import com.dparadox.bondcam.ui.components.CameraStatePill
import com.dparadox.bondcam.ui.components.IconCircle
import com.dparadox.bondcam.ui.components.NoticeCard
import com.dparadox.bondcam.ui.components.ProtoCard
import com.dparadox.bondcam.ui.components.RingProgress
import com.dparadox.bondcam.ui.components.SectionLabel
import com.dparadox.bondcam.ui.components.StatusPill
import com.dparadox.bondcam.ui.components.splitBytes
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.dparadox.bondcam.core.designsystem.MonoFamily
import com.dparadox.bondcam.core.database.RecordingDao
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.map
import com.dparadox.bondcam.ui.components.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.SharingStarted
import timber.log.Timber
import com.dparadox.bondcam.ui.settings.rememberPublicStorageAccess
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardState(
    val settings: AppSettings = AppSettings(),
    val running: Boolean = false,
    /** Stop was pressed; the last segments and uploads are being finished. */
    val stopping: Boolean = false,
    val cameras: List<CameraEntity> = emptyList(),
    val camStates: Map<Long, CameraRecState> = emptyMap(),
    val health: HealthState? = null,
    val blocked: BlockReason = BlockReason.NONE,
    val auth: AuthState = AuthState.Idle,
    val toolkitAvailable: Boolean = false,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val settingsStore: SettingsDataStore,
    private val controller: ServiceController,
    runtime: BondCamRuntime,
    coordinator: RecordingCoordinator,
    health: HealthMonitor,
    transfers: TransferManager,
    gateway: TelegramGateway,
    private val cameras: CameraDao,
    private val coordinatorRef: RecordingCoordinator,
    recordingDao: RecordingDao,
) : ViewModel() {

    /** Newest recording thumbnail per camera, used as the camera's picture. */
    val thumbnails: StateFlow<Map<Long, String?>> = recordingDao.observeLatestThumbnails()
        .map { list -> list.associate { it.cameraId to it.thumbnailPath } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val state: StateFlow<DashboardState> = combine(
        settingsStore.settings, runtime.running, cameras.observeAll(), coordinator.states, health.state,
    ) { s, running, cams, cs, h -> DashboardState(settings = s, running = running, cameras = cams, camStates = cs, health = h) }
        .combine(runtime.stopping) { st, stopping -> st.copy(stopping = stopping) }
        .combine(transfers.blocked) { st, b -> st.copy(blocked = b) }
        .combine(gateway.authState) { st, a -> st.copy(auth = a, toolkitAvailable = coordinatorRef.toolkitAvailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    init {
        viewModelScope.launch {
            delay(2_000)
            // Recording is switched on but the service is gone (the system ended it, or the app was killed): start it again
            // now that the app is open, instead of leaving the queue and recording dead until the user notices.
            val s = settingsStore.settings.first()
            if (s.recordingEnabled && s.deviceRole == DeviceRole.RECORDER && !runtime.running.value) {
                Timber.tag("App").w("recording is switched on but the service was not running (ended by the system?). Starting it again")
                runCatching { controller.start() }
            } else if (!s.recordingEnabled && s.deviceRole == DeviceRole.RECORDER && !runtime.running.value && !runtime.userStopped &&
                runCatching { transfers.hasPendingUploads() }.getOrDefault(false)
            ) {
                // Recording is off, but videos are still waiting for upload (for example Stop ended without a network):
                // let the service upload them and close again, without starting the camera.
                Timber.tag("App").i("uploads are waiting, starting the service to upload them")
                runCatching { controller.start(uploadsOnly = true) }
            }
            // While stopped nobody samples the phone, so refresh the health and queue cards here.
            while (isActive) {
                if (!runtime.running.value) runCatching { health.refreshPassive() }
                delay(15_000)
            }
        }
    }

    fun setAudio(cameraId: Long, enabled: Boolean) {
        viewModelScope.launch { cameras.setAudio(cameraId, enabled) }
    }

    fun setRecording(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(recordingEnabled = enabled) }
            if (enabled) controller.start() else controller.stop()
        }
    }
}

@Composable
fun DashboardScreen(
    onOpenSetup: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenCamera: (Long) -> Unit,
    onAddCamera: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val thumbs by viewModel.thumbnails.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Recording still works without the notification permission; the foreground notice is just hidden.
        viewModel.setRecording(true)
    }
    val isRecorder = st.settings.deviceRole == DeviceRole.RECORDER
    val publicStorage = rememberPublicStorageAccess()

    // The same checks the setup guide shows, counted here so the dashboard can say how far along the user is.
    val setupSteps = buildList {
        add(st.auth == AuthState.Ready)
        add(st.settings.primaryConfigured && st.settings.backupConfigured)
        if (isRecorder) {
            add(st.cameras.isNotEmpty())
            add(st.toolkitAvailable)
        }
    }
    val setupDone = setupSteps.count { it }
    val stepNames = buildList {
        add(R.string.setup_next_login)
        add(R.string.setup_next_groups)
        if (isRecorder) { add(R.string.setup_next_camera); add(R.string.setup_next_engine) }
    }
    val nextStep = setupSteps.indexOfFirst { !it }.let { if (it >= 0) stepNames.getOrNull(it) else null }
    val segmentStart = st.camStates.values.filterIsInstance<CameraRecState.Recording>().minOfOrNull { it.sinceMillis }
    val recordingCount = st.camStates.values.count { it is CameraRecState.Recording }

    val onStart: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else viewModel.setRecording(true)
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        BrandHeader(onOpenSetup)
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                StatusHero(
                    running = st.running,
                    stopping = st.stopping,
                    isRecorder = isRecorder,
                    recordingCount = recordingCount,
                    enabledCount = st.cameras.count { it.enabled },
                    segmentMinutes = st.settings.segmentMinutes,
                    compress = st.settings.compressUploads,
                    segmentStart = segmentStart,
                    pendingUploads = st.health?.queuedFiles,
                    pendingBytes = st.health?.queuedBytes,
                    onStart = onStart,
                    onStop = { viewModel.setRecording(false) },
                )
            }

            if (setupDone < setupSteps.size) {
                item {
                    ProtoCard(Modifier.fillMaxWidth(), onClick = onOpenSetup) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            RingProgress(setupDone, setupSteps.size)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(R.string.dash_setup_title), style = MaterialTheme.typography.titleMedium)
                                if (nextStep != null) {
                                    Text(
                                        stringResource(R.string.dash_setup_next, stringResource(nextStep)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (!st.toolkitAvailable && isRecorder) item { NoticeCard(stringResource(R.string.dash_no_ffmpeg)) }
            if (st.auth == AuthState.NotInstalled) item { NoticeCard(stringResource(R.string.dash_no_tdlib)) }
            else if (st.auth == AuthState.Connecting) item { NoticeCard(stringResource(R.string.dash_tg_connecting), error = false) }
            else if (st.auth != AuthState.Ready) item { NoticeCard(stringResource(R.string.dash_not_logged_in)) }
            if (st.blocked != BlockReason.NONE && st.running) item { NoticeCard(stringResource(blockText(st.blocked))) }
            if (isRecorder && !publicStorage.granted) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NoticeCard(stringResource(R.string.dash_hidden_folder), error = false)
                        ActionButton(R.string.storage_allow_access, publicStorage.request, modifier = Modifier.fillMaxWidth(), primary = false)
                    }
                }
            }

            if (isRecorder) {
                item { SectionLabel(stringResource(R.string.dash_cameras_title)) }
                if (st.cameras.isEmpty()) {
                    item {
                        PremiumCard {
                            IconBadge(Icons.Outlined.AddAPhoto, MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.cam_empty_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.cam_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ActionButton(R.string.cam_add, onAddCamera, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                items(st.cameras, key = { it.id }) { cam ->
                    val camState = if (st.running) st.camStates[cam.id] else null
                    ProtoCard(Modifier.fillMaxWidth(), onClick = { onOpenCamera(cam.id) }, tint = camDotColor(camState, cam.enabled)) {
                        Row(
                            Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            CameraPicture(
                                thumbnailPath = thumbs[cam.id],
                                modifier = Modifier.size(width = 96.dp, height = 64.dp),
                                corner = 12.dp,
                                dim = if (!cam.enabled) 0.55f else if (camState is CameraRecState.Reconnecting) 0.45f else 0f,
                                centerLabel = when {
                                    !cam.enabled -> stringResource(R.string.cam_label_disabled)
                                    camState is CameraRecState.Reconnecting -> stringResource(R.string.cam_label_reconnecting)
                                    else -> null
                                },
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(cam.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                CameraStatePill(camState, cam.enabled)
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            st.health?.let { h ->
                item { SectionLabel(stringResource(R.string.dash_health)) }
                item {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val healthy = h.safety == SafetyLevel.NORMAL && !(h.device.batteryPercent < 20 && !h.device.charging)
                        val healthColor = when {
                            h.safety == SafetyLevel.EMERGENCY -> BondStatusColors.Live
                            !healthy -> BondStatusColors.Warning
                            else -> BondStatusColors.Healthy
                        }
                        ProtoCard(Modifier.weight(1f).fillMaxHeight(), tint = healthColor) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    IconCircle(if (h.device.charging) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd, healthColor)
                                    StatusPill(
                                        stringResource(
                                            when {
                                                h.safety == SafetyLevel.EMERGENCY -> R.string.dash_health_crit
                                                !healthy -> R.string.dash_health_warn
                                                else -> R.string.dash_health_ok
                                            },
                                        ),
                                        healthColor, healthColor.copy(alpha = 0.16f),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text("${h.device.batteryPercent}", style = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp))
                                    Text("%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp, start = 2.dp))
                                }
                                Text(
                                    stringResource(R.string.dash_battery_sub, stringResource(if (h.device.charging) R.string.dash_charging else R.string.dash_on_battery)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                LinearProgressIndicator(
                                    progress = { h.device.batteryPercent / 100f },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = healthColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    strokeCap = StrokeCap.Round,
                                    gapSize = 0.dp,
                                    drawStopIndicator = {},
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val (freeValue, freeUnit) = if (h.storage.root != null && h.storage.totalBytes > 0) splitBytes(h.storage.freeBytes) else "-" to ""
                            SmallStat(Icons.Outlined.SdStorage, stringResource(R.string.dash_free_storage), freeValue, freeUnit, Modifier.weight(1f))
                            SmallStat(
                                Icons.Outlined.Thermostat, stringResource(R.string.dash_temperature),
                                h.device.temperatureC?.let { "%.0f".format(it) } ?: "-", if (h.device.temperatureC != null) "\u00B0C" else "",
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
                item {
                    ProtoCard(Modifier.fillMaxWidth(), onClick = onOpenQueue) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            IconCircle(Icons.Outlined.CloudUpload, MaterialTheme.colorScheme.primary, size = 44.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(R.string.dash_queue_title, h.queuedFiles), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(
                                        when {
                                            h.queuedFiles == 0 -> R.string.dash_queue_idle
                                            !st.running -> R.string.dash_queue_paused
                                            else -> R.string.dash_queue_flow
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val orig = st.settings.lastOriginalBytes
                val comp = st.settings.lastCompressedBytes
                if (st.settings.compressUploads && orig > 0 && comp in 1 until orig) {
                    item {
                        ProtoCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        stringResource(if (st.cameras.any { it.enabled && it.audioEnabled }) R.string.dash_latest_segment_audio else R.string.dash_latest_segment, st.settings.segmentMinutes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    StatusPill("\u2212${100 - (comp * 100 / orig)}%", BondStatusColors.Healthy, BondStatusColors.HealthyContainer)
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    val (ov, ou) = splitBytes(orig)
                                    val (cv, cu) = splitBytes(comp)
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            Text(ov, style = MaterialTheme.typography.headlineMedium)
                                            Text(" $ou", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                                        }
                                        Text(stringResource(R.string.dash_original), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                        Row(verticalAlignment = Alignment.Bottom) {
                                            Text(cv, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                                            Text(" $cu", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp))
                                        }
                                        Text(stringResource(R.string.dash_compressed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { comp.toFloat() / orig },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    strokeCap = StrokeCap.Round,
                                    gapSize = 0.dp,
                                    drawStopIndicator = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A compact tile: icon and label on top, a big number with its unit below. */
@Composable
private fun SmallStat(icon: ImageVector, label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    ProtoCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineMedium)
                if (unit.isNotEmpty()) Text(" $unit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

/**
 * The big status panel at the top. Recording: hot-pink card with the current segment's countdown and a white Stop pill.
 * After Stop, while the last videos upload: amber card with Close now / Start again. Stopped: calm card with the cyan Start button.
 */
@Composable
private fun StatusHero(
    running: Boolean,
    stopping: Boolean,
    isRecorder: Boolean,
    recordingCount: Int,
    enabledCount: Int,
    segmentMinutes: Int,
    compress: Boolean,
    segmentStart: Long?,
    pendingUploads: Int?,
    pendingBytes: Long?,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val live = running && !stopping
    val onCard = if (running) Color.White else scheme.onSurface
    val subtle = if (running) Color.White.copy(alpha = 0.82f) else scheme.onSurfaceVariant
    val bg = when {
        running && stopping -> Modifier.background(Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFB45309))), shape)
        running -> Modifier.background(Brush.linearGradient(listOf(BondStatusColors.LiveGradientStart, BondStatusColors.LiveGradientEnd)), shape)
        else -> Modifier.background(scheme.surfaceContainer, shape).border(1.dp, scheme.outlineVariant, shape)
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
    val clock = remember(now / 60_000) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now)) }

    Column(
        Modifier.fillMaxWidth().clip(shape).then(bg).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(if (running) Color.White else BondStatusColors.Idle, pulse = running)
            Text(
                stringResource(
                    when {
                        running && stopping -> R.string.dash_badge_finishing
                        running -> R.string.dash_badge_live
                        else -> R.string.dash_badge_standby
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = onCard,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Text(
                clock,
                modifier = Modifier.clip(CircleShape)
                    .background(if (running) Color.White.copy(alpha = 0.18f) else scheme.surfaceContainerHighest)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = onCard, fontFamily = MonoFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
        Text(
            when {
                running && stopping -> if (pendingUploads == null) stringResource(R.string.dash_pending_counting) else pluralStringResource(R.plurals.dash_uploads_left, pendingUploads, pendingUploads)
                running -> stringResource(R.string.dash_recording_count, recordingCount, enabledCount)
                else -> stringResource(R.string.dash_off_title)
            },
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp),
            color = onCard,
        )
        when {
            running && stopping -> Text(stringResource(R.string.dash_stopping_body), style = MaterialTheme.typography.bodyMedium, color = subtle)
            running -> Text(
                stringResource(if (compress) R.string.dash_segments_sub_compress else R.string.dash_segments_sub, segmentMinutes),
                style = MaterialTheme.typography.bodyMedium, color = subtle,
            )
            (pendingUploads ?: 0) > 0 -> Text(
                pluralStringResource(R.plurals.dash_off_waiting, pendingUploads ?: 0, pendingUploads ?: 0),
                style = MaterialTheme.typography.bodyMedium, color = subtle,
            )
        }
        if (live && isRecorder && segmentStart != null) {
            val segMs = segmentMinutes * 60_000L
            val elapsed = (now - segmentStart).coerceAtLeast(0L) % segMs
            val since = remember(now / 1_000, segmentStart) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now - elapsed)) }
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.Black.copy(alpha = 0.22f)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.dash_segment_since, since), style = MaterialTheme.typography.labelLarge, color = onCard)
                    Text(clockMs(segMs - elapsed), color = onCard, fontFamily = MonoFamily, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                LinearProgressIndicator(
                    progress = { elapsed.toFloat() / segMs },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color = Color.White, trackColor = Color.White.copy(alpha = 0.25f),
                    strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.dash_recorded, clockMs(elapsed)), style = MaterialTheme.typography.bodySmall, color = subtle)
                    Text(stringResource(R.string.dash_uploads_when_closes), style = MaterialTheme.typography.bodySmall, color = subtle)
                }
            }
        }
        if (running && stopping) {
            // How many bytes still have to reach Telegram before BondCam closes.
            if ((pendingUploads ?: 0) > 0 && pendingBytes != null && pendingBytes > 0) {
                Text(formatBytes(pendingBytes), style = MaterialTheme.typography.bodySmall, color = subtle, maxLines = 1, softWrap = false)
            }
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
        }
        if (!isRecorder) {
            Text(stringResource(R.string.dash_viewer_role), style = MaterialTheme.typography.bodyMedium, color = subtle)
        }
        when {
            running && stopping -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onStop,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.22f), contentColor = Color.White),
                ) { Text(stringResource(R.string.dash_close_now), style = MaterialTheme.typography.titleSmall) }
                Button(
                    onClick = onStart,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A1017)),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.dash_start_again), style = MaterialTheme.typography.titleSmall)
                }
            }
            running -> Button(
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A1017)),
            ) {
                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dash_stop), style = MaterialTheme.typography.titleSmall)
            }
            else -> Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = CircleShape,
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dash_start), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** 58:26 style minutes and seconds. */
private fun clockMs(ms: Long): String = "%02d:%02d".format(ms / 60_000, (ms / 1_000) % 60)

/** Prototype header: mascot tile, BondCam wordmark and tagline, setup-guide shortcut. */
@Composable
private fun BrandHeader(onOpenSetup: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.bond_mascot),
                contentDescription = stringResource(R.string.mascot_description),
                modifier = Modifier.size(38.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        androidx.compose.material3.FilledTonalIconButton(onClick = onOpenSetup) {
            Icon(Icons.Outlined.Checklist, contentDescription = stringResource(R.string.dash_setup_guide))
        }
    }
}

@Composable
private fun PremiumCard(content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(44.dp).background(tint.copy(alpha = 0.16f), MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun StatTile(icon: ImageVector, tint: Color, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A small coloured dot; pulses softly while something is live. */
@Composable
private fun StatusDot(color: Color, pulse: Boolean = false) {
    val alpha = if (pulse) {
        val t = rememberInfiniteTransition(label = "dot")
        val a by t.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "dotAlpha",
        )
        a
    } else 1f
    Box(Modifier.size(8.dp).alpha(alpha).background(color, CircleShape))
}

private fun camDotColor(s: CameraRecState?, enabled: Boolean): Color = when {
    !enabled -> BondStatusColors.Idle
    s is CameraRecState.Recording -> BondStatusColors.Live
    s == CameraRecState.Connecting || s is CameraRecState.Reconnecting || s is CameraRecState.Paused -> BondStatusColors.Warning
    s == null || s == CameraRecState.Idle -> BondStatusColors.Healthy
    else -> BondStatusColors.Warning
}

internal fun blockText(r: BlockReason): Int = when (r) {
    BlockReason.NO_NETWORK -> R.string.block_no_network
    BlockReason.WIFI_ONLY -> R.string.block_wifi_only
    BlockReason.CHARGING_ONLY -> R.string.block_charging_only
    BlockReason.LOW_BATTERY -> R.string.block_low_battery
    BlockReason.THERMAL -> R.string.block_thermal
    BlockReason.NOT_LOGGED_IN -> R.string.block_not_logged_in
    BlockReason.NOT_CONFIGURED -> R.string.block_not_configured
    BlockReason.NONE -> R.string.block_none
}

internal fun camStateText(s: CameraRecState?, enabled: Boolean): Int = when {
    !enabled -> R.string.cam_state_disabled
    s == null || s == CameraRecState.Idle -> R.string.cam_state_idle
    s == CameraRecState.Connecting -> R.string.cam_state_connecting
    s is CameraRecState.Recording -> R.string.cam_state_recording
    s is CameraRecState.Reconnecting -> R.string.cam_state_reconnecting
    s is CameraRecState.Paused -> R.string.cam_state_paused
    s == CameraRecState.StorageBlocked -> R.string.cam_state_storage
    else -> R.string.cam_state_unavailable
}

internal fun safetyText(l: SafetyLevel): Int = when (l) {
    SafetyLevel.NORMAL -> R.string.safety_normal
    SafetyLevel.THROTTLE_UPLOADS -> R.string.safety_throttle
    SafetyLevel.EMERGENCY -> R.string.safety_emergency
}
