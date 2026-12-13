package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.Redactor
import com.dparadox.bondcam.core.common.describe
import android.os.SystemClock
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.Camera
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.RecordingSession
import com.dparadox.bondcam.core.model.RtspTransport
import com.dparadox.bondcam.core.model.RtspUrl
import com.dparadox.bondcam.core.model.SegmentRecordingRequest
import com.dparadox.bondcam.core.security.SecretStore
import com.dparadox.bondcam.logic.Backoff
import com.dparadox.bondcam.logic.SegmentNaming
import com.dparadox.bondcam.storage.StorageManager
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

sealed interface CameraRecState {
    data object Idle : CameraRecState
    data object Connecting : CameraRecState
    data class Recording(val sinceMillis: Long) : CameraRecState
    /** [reason] is the recorder engine's last output (secrets masked), so the screen can say why the camera was not recorded. */
    data class Reconnecting(val attempt: Int, val reason: String? = null) : CameraRecState
    data class Paused(val reason: String) : CameraRecState
    data object Unavailable : CameraRecState
    data object StorageBlocked : CameraRecState
}

/**
 * Engine A (spec section 8): one supervised recording loop per enabled camera. Each loop starts a
 * stream-copy session, finalizes closed segments, reconnects with backoff and recovers leftovers from
 * a previous crash. Status: implemented, needs a real camera and an ffmpeg binary to exercise.
 */
@Singleton
class RecordingCoordinator @Inject constructor(
    private val cameras: CameraDao,
    private val settingsStore: SettingsDataStore,
    private val secrets: SecretStore,
    private val toolkit: MediaToolkit,
    private val storage: StorageManager,
    private val finalizer: SegmentFinalizer,
    private val clock: ClockWatcher,
    private val events: EventRaiser,
    private val time: TimeSource,
) {
    private val _states = MutableStateFlow<Map<Long, CameraRecState>>(emptyMap())
    val states: StateFlow<Map<Long, CameraRecState>> = _states

    private val _activeLoops = MutableStateFlow(0)
    /** Recording loops that have not finished yet. After Stop it reaches 0 once the last segments are saved. */
    val activeLoops: StateFlow<Int> = _activeLoops

    private val sessions = ConcurrentHashMap<Long, RecordingSession>()
    private val jobs = ConcurrentHashMap<Long, Pair<String, Job>>()
    @Volatile private var pausedReason: String? = null
    /** True from shutdown until the next start, so a loop that is still winding down cannot show "Recording" again. */
    @Volatile private var stopping = false
    private var supervisor: Job? = null

    val toolkitName: String get() = toolkit.name
    val toolkitAvailable: Boolean get() = toolkit.available

    fun start(scope: CoroutineScope) {
        if (supervisor?.isActive == true) return
        stopping = false
        supervisor = scope.launch {
            combine(cameras.observeAll(), settingsStore.settings) { list, settings -> list to settings }
                .collect { (list, settings) ->
                    val wanted = list.filter { it.enabled }.associateBy { it.id }
                    // Stop loops for removed or disabled cameras and for cameras whose config changed.
                    for ((id, entry) in jobs.entries.toList()) {
                        val cam = wanted[id]
                        if (cam == null || configKey(cam, settings.segmentMinutes) != entry.first) {
                            sessions[id]?.stop()
                            entry.second.cancelAndJoin()
                            jobs.remove(id)
                            setState(id, CameraRecState.Idle)
                        }
                    }
                    for (cam in wanted.values) {
                        if (jobs.containsKey(cam.id)) continue
                        jobs[cam.id] = configKey(cam, settings.segmentMinutes) to launch {
                            _activeLoops.update { it + 1 }
                            try { recordLoop(cam.id) } finally { _activeLoops.update { it - 1 } }
                        }
                    }
                }
        }
    }

    suspend fun stop() {
        stopping = true
        supervisor?.cancelAndJoin()
        supervisor = null
        sessions.values.forEach { it.stop() }
        jobs.values.forEach { it.second.cancelAndJoin() }
        jobs.clear()
        sessions.clear()
        _states.value = emptyMap()
    }

    /** Non-suspending teardown for Service.onDestroy. */
    fun shutdown() {
        stopping = true
        supervisor?.cancel()
        supervisor = null
        sessions.values.forEach { it.stop() }
        jobs.values.forEach { it.second.cancel() }
        jobs.clear()
        sessions.clear()
        // Nothing is recording any more, so no camera may keep showing "Recording" after Stop.
        _states.value = emptyMap()
    }

    /** Stops all sessions and holds them stopped until [resume]. Used for emergency protection. */
    fun pause(reason: String) {
        pausedReason = reason
        sessions.values.forEach { it.stop() }
    }

    fun resume() { pausedReason = null }

    private fun configKey(c: CameraEntity, segMinutes: Int) =
        "${c.host}|${c.port}|${c.path}|${c.username}|${c.transport}|${c.audioEnabled}|${c.secure}|$segMinutes"

    private fun setState(id: Long, state: CameraRecState) { if (!stopping) _states.update { it + (id to state) } }

    private suspend fun recordLoop(cameraId: Long) {
        var attempt = 0
        // Set when the camera stops unexpectedly; cleared when it delivers data again.
        var offlineSince: Long? = null
        var lastFinalizeElapsed = SystemClock.elapsedRealtime()
        while (currentCoroutineContext().isActive) {
            val camera = cameras.get(cameraId) ?: return
            if (!camera.enabled) return
            val settings = settingsStore.settings.first()

            val pauseReason = pausedReason
            if (pauseReason != null) {
                setState(cameraId, CameraRecState.Paused(pauseReason))
                delay(2_000)
                continue
            }

            if (!toolkit.available) {
                setState(cameraId, CameraRecState.Unavailable)
                events.raise(
                    EventType.RECORDING, EventSeverity.CRITICAL, "Recording unavailable",
                    "The ffmpeg binary is missing from this build. See docs/BUILD_AND_SETUP.md.",
                    dedupeKey = "no-ffmpeg", cooldownMs = 6 * 3_600_000L,
                )
                delay(30_000)
                continue
            }
            val root = storage.resolveRoot(settings)
            if (root == null) {
                setState(cameraId, CameraRecState.StorageBlocked)
                events.raise(
                    EventType.STORAGE, EventSeverity.CRITICAL, "Storage not available",
                    "No SD card was found and \"Fall back to internal storage\" is off in Settings, so recording is stopped.",
                    dedupeKey = "no-storage", cooldownMs = 30 * 60_000L,
                )
                delay(10_000)
                continue
            }
            val status = storage.status(settings)
            if (status.freeBytes < MIN_FREE_BYTES) {
                storage.reclaim(MIN_FREE_BYTES * 2)
                if (storage.status(settings).freeBytes < MIN_FREE_BYTES) {
                    setState(cameraId, CameraRecState.StorageBlocked)
                    events.raise(
                        EventType.STORAGE, EventSeverity.CRITICAL, "Storage full",
                        "No space is left and no file is safely backed up yet. Recording is stopped to protect existing data.",
                        dedupeKey = "storage-full", cooldownMs = 30 * 60_000L,
                    )
                    delay(15_000)
                    continue
                }
            }

            val dir = storage.inProgressDir(root, camera.id)
            val sessionId = UUID.randomUUID().toString()
            finalizer.recoverDirectory(dir, camera, sessionId)

            val password = runCatching { secrets.get(Camera.passwordSecretName(camera.id)) }.getOrNull()
            val url = RtspUrl.build(
                Camera(
                    id = camera.id, name = camera.name, host = camera.host, port = camera.port, path = camera.path,
                    username = camera.username, transport = camera.transport, secure = camera.secure,
                ),
                password,
            )
            setState(cameraId, CameraRecState.Connecting)
            val session = try {
                toolkit.startSegmentRecording(
                    SegmentRecordingRequest(
                        rtspUrl = url,
                        tcp = camera.transport == RtspTransport.TCP,
                        includeAudio = camera.audioEnabled,
                        segmentSeconds = settings.segmentMinutes * 60,
                        outputPattern = SegmentNaming.ffmpegPattern(dir, camera.id),
                    ),
                )
            } catch (e: Exception) {
                Timber.w("could not start recorder: %s", e.describe())
                attempt++
                setState(cameraId, CameraRecState.Reconnecting(attempt))
                delay(Backoff.delayMillis(attempt).coerceAtMost(RECONNECT_MAX_MS))
                continue
            }
            sessions[camera.id] = session
            val startedElapsed = SystemClock.elapsedRealtime()
            Timber.tag("Recorder").i("camera %s: connecting (%s, %s)", camera.name, if (camera.secure) "rtsps" else "rtsp", camera.transport)

            val stalled = java.util.concurrent.atomic.AtomicBoolean(false)
            val rotated = java.util.concurrent.atomic.AtomicBoolean(false)
            val result = try { coroutineScopeWatcher(
                camera, dir, sessionId, session, stalled, rotated, settings.segmentMinutes * 60,
                onFirstData = {
                    setState(cameraId, CameraRecState.Recording(time.nowMillis()))
                    Timber.tag("Recorder").i("camera %s: first data after %ds, recording", camera.name, (SystemClock.elapsedRealtime() - startedElapsed) / 1000)
                    offlineSince?.let { since ->
                        val secs = (SystemClock.elapsedRealtime() - since) / 1000
                        offlineSince = null
                        Timber.tag("Recorder").i("camera %s: back online after %ds, a new recording started", camera.name, secs)
                        events.raise(
                            EventType.RECORDING, EventSeverity.INFO, "Camera back online",
                            "${camera.name} is recording again after ${secs / 60}m ${secs % 60}s without a picture. " +
                                "What was recorded before the break was saved on the phone and uploads as soon as the network allows.",
                            cameraId = camera.id, notify = false,
                        )
                    }
                },
            ) { lastFinalizeElapsed = it }
            } catch (e: CancellationException) {
                // Stop was pressed (or the service ended). Save what was recorded instead of leaving a raw .ts behind,
                // otherwise it never reaches the gallery or the upload queue.
                withContext(NonCancellable) {
                    session.stop()
                    withTimeoutOrNull(15_000) { session.await() }
                    sessions.remove(camera.id)
                    Timber.tag("Recorder").i("camera %s: stopped, saving the last segment", camera.name)
                    dir.listFiles { f -> f.isFile && f.name.endsWith(".ts") }?.sortedBy { it.name }?.forEach {
                        runCatching { finalizer.finalize(it, camera, sessionId, partialRecovered = false, clockJump = false) }
                            .onFailure { err -> Timber.tag("Recorder").w("could not save the last segment: %s", err.describe()) }
                    }
                }
                throw e
            }
            // The watchdog stops a stream that went silent. That is a lost camera, not the user pressing Stop.
            val userStopped = result.cancelled && !stalled.get() && !rotated.get()
            sessions.remove(camera.id)
            Timber.tag("Recorder").w(
                "camera %s: recording ended after %ds (success=%s, cancelled=%s). Engine said: %s",
                camera.name, (SystemClock.elapsedRealtime() - startedElapsed) / 1000, result.success, result.cancelled, result.message ?: "-",
            )

            // The session ended: finalize everything it left behind.
            val jump = clock.lastChangeElapsed > lastFinalizeElapsed
            dir.listFiles { f -> f.isFile && f.name.endsWith(".ts") }?.sortedBy { it.name }?.forEach {
                finalizer.finalize(it, camera, sessionId, partialRecovered = false, clockJump = jump)
            }
            lastFinalizeElapsed = SystemClock.elapsedRealtime()

            if (pausedReason != null) continue
            val ranFor = SystemClock.elapsedRealtime() - startedElapsed
            attempt = if (ranFor > 60_000) 1 else attempt + 1
            val why = if (stalled.get()) "No data from the camera for ${STALL_MS / 1000} seconds (camera off or network lost)." else result.message
            setState(cameraId, CameraRecState.Reconnecting(attempt, if (userStopped) null else Redactor.redact(why ?: "(no output)")))
            if (!userStopped && !rotated.get()) {
                if (offlineSince == null) offlineSince = SystemClock.elapsedRealtime()
                Timber.tag("Recorder").w("camera %s: no stream. Anything recorded before the break was saved and queued. Trying again in %ds", camera.name, RECONNECT_MAX_MS / 1000)
                events.raise(
                    EventType.RECORDING, EventSeverity.WARNING, "Camera disconnected",
                    "${camera.name} stopped streaming. Reconnecting automatically.",
                    dedupeKey = "disc-${camera.id}", cooldownMs = 5 * 60_000L, cameraId = camera.id,
                )
            }
            delay(Backoff.delayMillis(attempt).coerceAtMost(RECONNECT_MAX_MS))
        }
    }

    /** Waits for the session while finalizing each segment as soon as ffmpeg has closed it. */
    private suspend fun coroutineScopeWatcher(
        camera: CameraEntity,
        dir: File,
        sessionId: String,
        session: RecordingSession,
        stalled: java.util.concurrent.atomic.AtomicBoolean,
        rotated: java.util.concurrent.atomic.AtomicBoolean,
        segmentSeconds: Int,
        onFirstData: suspend () -> Unit,
        onFinalized: (Long) -> Unit,
    ): com.dparadox.bondcam.core.model.SessionResult = kotlinx.coroutines.coroutineScope {
        // The camera counts as "recording" only once ffmpeg has really written data. Until then the state stays "Connecting",
        // so a wrong address, password or a camera that refuses the connection is not shown as a healthy recording.
        val firstData = launch {
            while (isActive) {
                delay(1_000)
                val any = dir.listFiles { f -> f.isFile && f.name.endsWith(".ts") }?.any { it.length() > 0 } == true
                if (any) { onFirstData(); break }
            }
        }
        val watcher = launch {
            var seenName: String? = null
            var seenSize = 0L
            var lastGrowth = SystemClock.elapsedRealtime()
            var ageName: String? = null
            var ageSince = lastGrowth
            while (isActive) {
                delay(5_000)
                val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".ts") }?.sortedBy { it.name }.orEmpty()
                // Stall watchdog: once data has flowed, a newest file that stops growing means the camera or the network is gone,
                // even if ffmpeg itself keeps waiting. Stopping the session saves what was recorded and starts the reconnect loop.
                val newest = files.lastOrNull()
                if (newest != null && newest.length() > 0) {
                    val now = SystemClock.elapsedRealtime()
                    if (newest.name != seenName || newest.length() != seenSize) {
                        seenName = newest.name; seenSize = newest.length(); lastGrowth = now
                    } else if (now - lastGrowth > STALL_MS) {
                        Timber.tag("Recorder").w("camera %s: no new data for %ds, stopping the stream to save the recording", camera.name, (now - lastGrowth) / 1000)
                        stalled.set(true)
                        session.stop()
                        break
                    }
                }
                // Safety net: ffmpeg copies the stream and can only cut at a keyframe. A camera that sends keyframes rarely (or never)
                // would keep one file growing far past the segment length, and nothing would reach the gallery. Close it ourselves.
                if (newest != null) {
                    val now = SystemClock.elapsedRealtime()
                    if (newest.name != ageName) { ageName = newest.name; ageSince = now }
                    else if (now - ageSince > segmentSeconds * 1000L + ROTATE_GRACE_MS) {
                        Timber.tag("Recorder").w("camera %s: the segment is %ds old and was not closed by the camera's keyframes, closing it now and starting a new one", camera.name, (now - ageSince) / 1000)
                        rotated.set(true)
                        session.stop()
                        break
                    }
                }
                // The newest file is still being written; every older one is closed.
                for (closed in files.dropLast(1)) {
                    val jump = clock.lastChangeElapsed > lastWatcherMark(camera.id)
                    finalizer.finalize(closed, camera, sessionId, partialRecovered = false, clockJump = jump)
                    onFinalized(SystemClock.elapsedRealtime())
                    marks[camera.id] = SystemClock.elapsedRealtime()
                }
            }
        }
        try {
            session.await()
        } finally {
            session.stop()
            firstData.cancel()
            watcher.cancel()
        }
    }

    private val marks = ConcurrentHashMap<Long, Long>()
    private fun lastWatcherMark(cameraId: Long): Long = marks[cameraId] ?: SystemClock.elapsedRealtime()

    private companion object {
        const val MIN_FREE_BYTES = 300L * 1024 * 1024

        /** The longest wait before trying a lost camera again, so recording resumes soon after it is back. */
        const val RECONNECT_MAX_MS = 20_000L

        /** How long the newest segment may stay the same size before the stream counts as lost. */
        const val STALL_MS = 45_000L

        /** How far past the chosen segment length a file may grow before it is closed by force. */
        const val ROTATE_GRACE_MS = 2 * 60_000L
    }
}
