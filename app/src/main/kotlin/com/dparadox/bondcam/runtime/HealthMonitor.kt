package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.logic.EngineDecision
import com.dparadox.bondcam.logic.EnginePolicy
import com.dparadox.bondcam.logic.HealthSample
import com.dparadox.bondcam.logic.SafetyLevel
import com.dparadox.bondcam.logic.SafetyPolicy
import com.dparadox.bondcam.logic.SafetyThresholds
import com.dparadox.bondcam.storage.StorageManager
import com.dparadox.bondcam.storage.StorageStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

data class HealthState(
    val device: DeviceState,
    val storage: StorageStatus,
    val safety: SafetyLevel,
    val queuedFiles: Int,
    val queuedBytes: Long,
    val atMillis: Long,
)

/**
 * Samples device health every 30 seconds, applies the safety policy with hysteresis and acts on it
 * (spec section 8). Engine B does not exist yet, so an emergency pauses recording and says so.
 */
@Singleton
class HealthMonitor @Inject constructor(
    private val device: DeviceConditions,
    private val storage: StorageManager,
    private val settingsStore: SettingsDataStore,
    private val recordings: RecordingDao,
    private val coordinator: RecordingCoordinator,
    private val events: EventRaiser,
    private val time: TimeSource,
) {
    private val policy = SafetyPolicy(recoverSamples = 3)
    private val _state = MutableStateFlow<HealthState?>(null)
    val state: StateFlow<HealthState?> = _state
    private val _safety = MutableStateFlow(SafetyLevel.NORMAL)
    val safety: StateFlow<SafetyLevel> = _safety
    private var loop: Job? = null
    private val backlogHistory = ArrayDeque<Pair<Long, Long>>()
    @Volatile private var lastEmergencyReasons: List<String> = emptyList()

    fun start(scope: CoroutineScope) {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                try { sample() } catch (e: Exception) { Timber.w("health sample failed: %s", e.describe()) }
                delay(SAMPLE_MS)
            }
        }
    }

    fun stop() { loop?.cancel(); loop = null }

    /**
     * Fills [state] with the current battery, storage and queue without applying the safety policy or cleaning up anything.
     * The dashboard uses it while the service is stopped, so the health and queue cards do not vanish.
     */
    suspend fun refreshPassive() {
        val settings = settingsStore.settings.first()
        val counts = recordings.observeStatusCounts().first()
        val queuedFiles = counts.filter { it.status in queuedStatuses }.sumOf { it.count }
        _state.value = HealthState(device.snapshot(), storage.status(settings), _safety.value, queuedFiles, recordings.pendingBytes(), time.nowMillis())
    }

    private val queuedStatuses = setOf(
        TransferStatus.QUEUED, TransferStatus.UPLOADING, TransferStatus.PRIMARY_DONE, TransferStatus.BACKUP_PENDING,
        TransferStatus.BACKUP_IN_PROGRESS, TransferStatus.RETRY_WAIT, TransferStatus.WAITING_FOR_NETWORK,
    )

    private suspend fun sample() {
        val settings = settingsStore.settings.first()
        val d = device.snapshot()
        val s = storage.status(settings)
        val now = time.nowMillis()
        val counts = recordings.observeStatusCounts().first()
        val queuedFiles = counts.filter { it.status in queuedStatuses }.sumOf { it.count }
        val queuedBytes = recordings.pendingBytes()

        val previous = policy.level
        // Missing storage is not "0 bytes free": it is reported by RecordingCoordinator ("Storage not available")
        // and must not be reported as a hot phone. -1 means unknown and never triggers the free-space rule.
        val sample = HealthSample(d.batteryPercent, d.charging, d.thermalStatus, if (s.root == null) -1L else s.freeBytes, s.totalBytes)
        val thresholds = SafetyThresholds(minBatteryPercent = settings.minBatteryPercent)
        val level = policy.evaluate(sample, thresholds)
        lastEmergencyReasons = policy.emergencyReasons(sample, thresholds)
        _safety.value = level
        _state.value = HealthState(d, s, level, queuedFiles, queuedBytes, now)

        if (level != previous) onLevelChange(previous, level)

        if (s.totalBytes > 0) {
            val usedPercent = ((s.totalBytes - s.freeBytes) * 100 / s.totalBytes).toInt()
            if (usedPercent >= settings.storageWarnPercent) {
                events.raise(
                    EventType.STORAGE, EventSeverity.WARNING, "Storage is filling up",
                    "Storage is $usedPercent% full. Safely backed-up files are cleaned up first.",
                    dedupeKey = "storage-warn", cooldownMs = 6 * 3_600_000L,
                )
                storage.reclaim(s.totalBytes / 20)
            }
        }
        watchBacklog(now, queuedBytes, s.freeBytes)
    }

    private suspend fun onLevelChange(from: SafetyLevel, to: SafetyLevel) {
        when (EnginePolicy.decide(to, engineBAvailable = false)) {
            EngineDecision.PAUSE_RECORDING -> {
                coordinator.pause("Protecting the device")
                events.raise(
                    EventType.THERMAL, EventSeverity.CRITICAL, "Recording paused to protect the phone",
                    "Recording is paused because ${lastEmergencyReasons.joinToString(" and ").ifEmpty { "the phone needs protecting" }}. " +
                        "No second recording engine is available, so it resumes when the phone recovers.",
                    dedupeKey = "emergency", cooldownMs = 10 * 60_000L,
                )
            }
            else -> {
                if (from == SafetyLevel.EMERGENCY) {
                    coordinator.resume()
                    events.raise(
                        EventType.THERMAL, EventSeverity.INFO, "Recording resumed",
                        "The phone has recovered and recording continues.", notify = false,
                    )
                }
                if (to == SafetyLevel.THROTTLE_UPLOADS) {
                    events.raise(
                        EventType.THERMAL, EventSeverity.WARNING, "Uploads paused",
                        "Battery is low or the phone is warm. Recording continues; uploads wait.",
                        dedupeKey = "throttle", cooldownMs = 30 * 60_000L,
                    )
                }
            }
        }
    }

    /** Warns when the upload queue keeps growing faster than it drains (spec section 38). */
    private suspend fun watchBacklog(now: Long, queuedBytes: Long, freeBytes: Long) {
        backlogHistory.addLast(now to queuedBytes)
        while (backlogHistory.isNotEmpty() && now - backlogHistory.first().first > BACKLOG_WINDOW_MS) backlogHistory.removeFirst()
        val oldest = backlogHistory.firstOrNull() ?: return
        val elapsed = now - oldest.first
        val growth = queuedBytes - oldest.second
        if (elapsed < BACKLOG_WINDOW_MS / 2 || growth < MIN_BACKLOG_GROWTH) return
        val perHour = growth * 3_600_000.0 / elapsed
        val hoursLeft = if (perHour > 0) freeBytes / perHour else Double.MAX_VALUE
        events.raise(
            EventType.UPLOAD, EventSeverity.WARNING, "Upload queue is growing",
            "Uploads are slower than recording. At this rate local storage fills in about ${"%.0f".format(hoursLeft)} hours. Lower the bitrate or use a faster connection.",
            dedupeKey = "backlog", cooldownMs = 6 * 3_600_000L,
        )
    }

    private companion object {
        const val SAMPLE_MS = 30_000L
        const val BACKLOG_WINDOW_MS = 60 * 60_000L
        const val MIN_BACKLOG_GROWTH = 500L * 1024 * 1024
    }
}
