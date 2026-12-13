package com.dparadox.bondcam.runtime

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * The one foreground service (type specialUse, see ADR 004). It keeps the process alive and
 * visible; all work happens in [BondCamRuntime]. The notification is honest and always shown.
 *
 * Stop does not cut uploads off: recording stops, the last segment is saved, and the service stays until what was
 * recorded is uploaded (or cannot be, for a few minutes). Pressing Stop a second time closes it at once.
 */
@AndroidEntryPoint
class RecordingService : Service() {

    @Inject lateinit var runtime: BondCamRuntime
    @Inject lateinit var notifications: NotificationHelper
    @Inject lateinit var settingsStore: SettingsDataStore
    @Inject lateinit var controller: ServiceController
    @Inject lateinit var coordinator: RecordingCoordinator
    @Inject lateinit var transfers: TransferManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var stopRequested = false
    @Volatile private var forceStop = false
    /** Start was pressed while Stop was still finishing the uploads: keep running and record again. */
    @Volatile private var startedAgain = false
    /** The graceful stop in progress, cancelled when the user presses Stop a second time. */
    private var stopJob: kotlinx.coroutines.Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Timber.tag("Service").i("start command: %s", intent?.action ?: if (intent == null) "restart by the system" else "start")
        if (intent?.action == ACTION_STOP) {
            runtime.userStopped = true
            if (!runtime.running.value) {
                // Nothing is running, so there is nothing to finish. Just make sure recording stays off and the service ends.
                scope.launch {
                    settingsStore.update { it.copy(recordingEnabled = false) }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            // A second press while the uploads are being finished means "stop now".
            if (stopRequested) {
                // Second press: stop right now, even if the last segment is still being saved.
                forceStop = true
                stopJob?.cancel()
                scope.launch { settingsStore.update { it.copy(recordingEnabled = false) }; closeService() }
                return START_NOT_STICKY
            }
            stopRequested = true
            runtime.setStopping(true)
            stopJob = scope.launch {
                settingsStore.update { it.copy(recordingEnabled = false) }
                // 1. Stop recording and save the last segment to the gallery (a few seconds to a minute or two).
                runtime.stopRecordingOnly()
                withTimeoutOrNull(120_000) { coordinator.activeLoops.first { it == 0 } }
                // 2. Keep the upload queue running until what was recorded is uploaded, then close.
                notifications.updateForeground(notifications.foreground(getString(R.string.notif_finishing_text), controller.stopIntent()))
                waitForUploads()
                if (startedAgain) {
                    startedAgain = false
                    stopRequested = false
                    forceStop = false
                    runtime.resumeRecording()
                } else {
                    closeService()
                }
            }
            return START_NOT_STICKY
        }
        val notification = notifications.foreground(getString(R.string.notif_starting_text), controller.stopIntent())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NotificationHelper.ID_FOREGROUND, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NotificationHelper.ID_FOREGROUND, notification)
        }
        if (stopRequested && !forceStop) {
            startedAgain = true
            runtime.setStopping(false)
            return START_STICKY
        }
        if (intent?.getBooleanExtra(EXTRA_UPLOADS_ONLY, false) != true) runtime.userStopped = false
        val uploadsOnly = intent?.getBooleanExtra(EXTRA_UPLOADS_ONLY, false) == true && !runtime.running.value
        runtime.start(withRecording = !uploadsOnly)
        if (uploadsOnly) {
            // Only the upload queue runs. Close again when it is empty or cannot run.
            stopRequested = true
            scope.launch {
                waitForUploads()
                if (startedAgain) {
                    startedAgain = false
                    stopRequested = false
                    runtime.resumeRecording()
                } else {
                    closeService()
                }
            }
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun closeService() {
        stopRequested = false
        runtime.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Waits until nothing is left to upload. Gives up when the upload cannot run (no network and so on) for a few minutes, or after two hours. */
    private suspend fun waitForUploads() {
        val deadline = SystemClock.elapsedRealtime() + MAX_FINISH_MS
        var blockedSince = 0L
        while (!forceStop && !startedAgain && SystemClock.elapsedRealtime() < deadline && transfers.hasPendingUploads()) {
            val now = SystemClock.elapsedRealtime()
            if (transfers.blocked.value == BlockReason.NONE) {
                blockedSince = 0L
            } else {
                if (blockedSince == 0L) blockedSince = now
                if (now - blockedSince > BLOCKED_GIVE_UP_MS) {
                    Timber.tag("Service").w("uploads are blocked (%s), closing; they continue the next time the app is opened or recording starts", transfers.blocked.value)
                    return
                }
            }
            delay(3_000)
        }
    }

    override fun onDestroy() {
        Timber.tag("Service").w("service destroyed (stopped by the user, or ended by the system)")
        runtime.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.dparadox.bondcam.action.STOP_RECORDING"
        /** Start the service only to upload what is waiting, without recording. */
        const val EXTRA_UPLOADS_ONLY = "com.dparadox.bondcam.extra.UPLOADS_ONLY"
        private const val MAX_FINISH_MS = 2L * 60 * 60 * 1000
        private const val BLOCKED_GIVE_UP_MS = 3L * 60 * 1000
    }
}
