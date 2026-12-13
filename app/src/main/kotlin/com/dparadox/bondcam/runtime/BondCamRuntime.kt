package com.dparadox.bondcam.runtime

import android.content.Context
import android.os.PowerManager
import com.dparadox.bondcam.R
import com.dparadox.bondcam.backup.DbBackupManager
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.DeviceRole
import com.dparadox.bondcam.telegram.TelegramSession
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Owns every long-running loop. The foreground service only starts and stops this. */
@Singleton
class BondCamRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsDataStore,
    private val session: TelegramSession,
    private val coordinator: RecordingCoordinator,
    private val transfers: TransferManager,
    private val health: HealthMonitor,
    private val heartbeat: HeartbeatManager,
    private val dbBackup: DbBackupManager,
    private val clock: ClockWatcher,
    private val notifications: NotificationHelper,
    private val stopIntentProvider: ServiceController,
) {
    private var scope: CoroutineScope? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private val _stopping = MutableStateFlow(false)
    /** True after Stop was pressed while the last segments are saved and uploads finish. The UI shows this instead of "running". */
    val stopping: StateFlow<Boolean> = _stopping
    fun setStopping(value: Boolean) { _stopping.value = value }
    /**
     * Set once the user presses Stop in this app session. The dashboard then no longer restarts the service on its own
     * to upload leftovers, which made Stop look like it did nothing (the service came straight back).
     */
    @Volatile var userStopped: Boolean = false

    @Synchronized
    fun start(withRecording: Boolean = true) {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = s
        _running.value = true
        // Keeps the CPU awake so ffmpeg and uploads continue with the screen off. Released in shutdown().
        wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BondCam:runtime")
            .apply { setReferenceCounted(false); acquire() }
        s.launch {
            val settings = settingsStore.settings.first()
            clock.start()
            session.ensureStarted()
            health.start(s)
            if (settings.deviceRole == DeviceRole.RECORDER) {
                transfers.start(s)
                if (withRecording) coordinator.start(s)
                // The database stays on the phone and is pushed to Telegram once a day at 00:00.
                launch { dbBackup.runScheduler() }
            }
            heartbeat.start(s)
            launch {
                while (isActive) {
                    // While stopping, the service shows its own "finishing" notice; do not overwrite it.
                    if (_stopping.value) { delay(5_000); continue }
                    val recording = coordinator.states.value.values.count { it is CameraRecState.Recording }
                    val total = coordinator.states.value.size
                    val queued = health.state.value?.queuedFiles ?: 0
                    notifications.updateForeground(
                        notifications.foreground(
                            context.getString(R.string.notif_recording_text, recording, total, queued),
                            stopIntentProvider.stopIntent(),
                        ),
                    )
                    delay(30_000)
                }
            }
        }
    }

    /** Starts recording again while the upload queue is still running (Start pressed while Stop was finishing the uploads). */
    fun resumeRecording() {
        _stopping.value = false
        val s = scope ?: return
        s.launch {
            if (settingsStore.settings.first().deviceRole == DeviceRole.RECORDER) coordinator.start(s)
        }
    }

    /** Stop recording and save the last segments, but keep the upload queue running so they still go to Telegram. */
    fun stopRecordingOnly() {
        coordinator.shutdown()
    }

    @Synchronized
    fun shutdown() {
        coordinator.shutdown()
        transfers.stop()
        health.stop()
        heartbeat.stop()
        clock.stop()
        scope?.cancel()
        scope = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        _running.value = false
        _stopping.value = false
    }
}
