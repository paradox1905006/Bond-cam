package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.database.TransferDao
import com.dparadox.bondcam.core.database.TransferJobEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.JobKind
import com.dparadox.bondcam.core.model.JobState
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.core.model.VideoUpload
import com.dparadox.bondcam.logic.Backoff
import com.dparadox.bondcam.logic.CaptionBuilder
import com.dparadox.bondcam.logic.CaptionInfo
import com.dparadox.bondcam.logic.SafetyLevel
import com.dparadox.bondcam.storage.StorageManager
import com.dparadox.bondcam.storage.UploadCleaner
import com.dparadox.bondcam.telegram.BotBackup
import com.dparadox.bondcam.telegram.TopicResolver
import java.io.File
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** What a running transfer job is doing right now, shown in the upload detail view. */
enum class JobStage { COMPRESSING, UPLOADING }

enum class BlockReason { NONE, NO_NETWORK, WIFI_ONLY, CHARGING_ONLY, LOW_BATTERY, THERMAL, NOT_LOGGED_IN, NOT_CONFIGURED }

/**
 * Persistent upload and backup queue (spec sections 15 and 16). One job at a time per worker.
 * Idempotent: the primary message id is stored the moment Telegram confirms the upload, and a retry
 * after a crash first searches the topic for the file id before uploading again.
 */
@Singleton
class TransferManager @Inject constructor(
    private val jobs: TransferDao,
    private val recordings: RecordingDao,
    private val gateway: TelegramGateway,
    private val topics: TopicResolver,
    private val bot: BotBackup,
    private val storage: StorageManager,
    private val settingsStore: SettingsDataStore,
    private val device: DeviceConditions,
    private val health: HealthMonitor,
    private val events: EventRaiser,
    private val time: TimeSource,
    private val toolkit: MediaToolkit,
    private val cleaner: UploadCleaner,
) {
    private val claimLock = Mutex()
    private val workers = mutableListOf<Job>()

    /** A transfer that is running right now, so it can be stopped on its own (cancel, or deleting its recording). */
    private class ActiveTransfer(val job: Job, val finished: CompletableDeferred<Unit> = CompletableDeferred())
    private val active = ConcurrentHashMap<String, ActiveTransfer>()

    private val _blocked = MutableStateFlow(BlockReason.NONE)
    val blocked: StateFlow<BlockReason> = _blocked

    /** Progress by job id: bytes done to total. */
    private val _progress = MutableStateFlow<Map<Long, Pair<Long, Long>>>(emptyMap())
    val progress: StateFlow<Map<Long, Pair<Long, Long>>> = _progress

    private val _stages = MutableStateFlow<Map<Long, JobStage>>(emptyMap())
    /** Stage by job id, present only while the job is running. */
    val stages: StateFlow<Map<Long, JobStage>> = _stages

    private val _throughput = MutableStateFlow(0L)
    /** Measured upload speed in bytes per second (exponential moving average). */
    val throughputBytesPerSecond: StateFlow<Long> = _throughput

    suspend fun start(scope: CoroutineScope) {
        if (workers.any { it.isActive }) return
        // Nothing is running at start, so anything an earlier stop or crash left as "running" or "uploading" is put back to waiting.
        jobs.requeueRunning()
        recordings.settleInterrupted()
        val count = settingsStore.settings.first().uploadParallelism.coerceIn(1, 2)
        repeat(count) { workers += scope.launch { workerLoop() } }
    }

    fun stop() {
        workers.forEach { it.cancel() }
        workers.clear()
        // A stale "no network" from before the stop must not make the next start give up on uploads early.
        _blocked.value = BlockReason.NONE
        _stages.value = emptyMap()
    }

    private suspend fun workerLoop() {
        var wasBlocked = false
        while (currentCoroutineContext().isActive) {
            val settings = settingsStore.settings.first()
            val block = blockReason(settings)
            _blocked.value = block
            if (block != BlockReason.NONE) {
                wasBlocked = true
                delay(5_000)
                continue
            }
            if (wasBlocked) {
                // Network (or power, or temperature) allows uploads again: do not sit out the rest of a retry delay.
                wasBlocked = false
                jobs.wakeWaiting()
                Timber.tag("Queue").i("uploads can continue again")
            }
            val job = claim()
            if (job == null) {
                delay(3_000)
                continue
            }
            try {
                runJob(job, settings)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFailure(job, e)
            }
        }
    }

    /** Runs one job as its own child coroutine, so that this job alone can be stopped without stopping the worker. */
    private suspend fun runJob(job: TransferJobEntity, settings: AppSettings) {
        val child = Job(currentCoroutineContext()[Job])
        val entry = ActiveTransfer(child)
        active[job.fileId] = entry
        try {
            withContext(child) { process(job, settings) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The worker is still alive when only this transfer was stopped (cancel, or its recording is being deleted).
            val workerAlive = currentCoroutineContext().isActive
            settleAfterInterrupt(job, userStopped = workerAlive)
            if (!workerAlive) throw e
            Timber.tag("Queue").i("transfer %d stopped by the user", job.id)
        } finally {
            child.complete()
            active.remove(job.fileId)
            entry.finished.complete(Unit)
        }
    }

    /** Puts the job and the recording back to an honest waiting state after a stop. Runs even though the coroutine is cancelled. */
    private suspend fun settleAfterInterrupt(job: TransferJobEntity, userStopped: Boolean) {
        withContext(NonCancellable) {
            try {
                if (!userStopped) {
                    val latest = jobs.get(job.id)
                    if (latest != null && latest.state == JobState.RUNNING) {
                        jobs.update(latest.copy(state = JobState.PENDING, updatedAt = time.nowMillis()))
                    }
                }
                val file = recordings.get(job.fileId) ?: return@withContext
                val back = when (file.status) {
                    TransferStatus.UPLOADING -> TransferStatus.QUEUED
                    TransferStatus.BACKUP_IN_PROGRESS -> TransferStatus.BACKUP_PENDING
                    else -> null
                }
                if (back != null) recordings.setStatus(file.fileId, back)
            } catch (e: Exception) {
                Timber.w("could not settle an interrupted transfer: %s", e.describe())
            }
        }
    }

    /**
     * True while uploads the user still expects are unfinished (waiting, running or retrying). Failed jobs do not count, and neither
     * do backup copies when no backup group is set. After Stop the service stays alive until this is false.
     */
    suspend fun hasPendingUploads(): Boolean {
        val backup = settingsStore.settings.first().backupConfigured
        return jobs.observeActive().first().any {
            it.state != JobState.FAILED && it.state != JobState.PAUSED && (it.kind == JobKind.PRIMARY_UPLOAD || (backup && it.kind == JobKind.BACKUP_COPY))
        }
    }

    /** True while an upload or backup of this recording is running right now. */
    fun isTransferring(fileId: String): Boolean = active.containsKey(fileId)

    /**
     * Cancels every waiting job of this recording and stops the one that is running, then waits until it has let go of
     * the file. False when the running transfer did not stop in time.
     */
    suspend fun cancelAllFor(fileId: String): Boolean {
        jobs.cancelForFile(fileId, time.nowMillis())
        val running = active[fileId] ?: return true
        running.job.cancel()
        return withTimeoutOrNull(15_000) { running.finished.await(); true } ?: false
    }

    private fun blockReason(settings: AppSettings): BlockReason {
        val d = device.snapshot()
        return when {
            gateway.authState.value == AuthState.NotInstalled || gateway.authState.value != AuthState.Ready ->
                BlockReason.NOT_LOGGED_IN
            !settings.primaryConfigured -> BlockReason.NOT_CONFIGURED
            d.network == NetworkKind.NONE || !d.networkValidated -> BlockReason.NO_NETWORK
            settings.wifiOnly && !(d.network == NetworkKind.WIFI && d.unmetered) -> BlockReason.WIFI_ONLY
            settings.chargingOnly && !d.charging -> BlockReason.CHARGING_ONLY
            !d.charging && d.batteryPercent < settings.minBatteryPercent -> BlockReason.LOW_BATTERY
            health.safety.value != SafetyLevel.NORMAL -> BlockReason.THERMAL
            else -> BlockReason.NONE
        }
    }

    private suspend fun claim(): TransferJobEntity? = claimLock.withLock {
        val job = jobs.due(time.nowMillis(), 1).firstOrNull() ?: return@withLock null
        val running = job.copy(state = JobState.RUNNING, updatedAt = time.nowMillis())
        jobs.update(running)
        running
    }

    // ------------------------------------------------------------------ processing

    private suspend fun process(job: TransferJobEntity, settings: AppSettings) {
        val file = recordings.get(job.fileId)
        if (file == null) {
            finish(job, JobState.CANCELLED, "Recording row no longer exists")
            return
        }
        storage.lease(file.fileId)
        try {
            when (job.kind) {
                JobKind.PRIMARY_UPLOAD -> primaryUpload(job, file, settings)
                JobKind.BACKUP_COPY -> backupCopy(job, file, settings)
            }
        } finally {
            storage.release(file.fileId)
            _progress.value = _progress.value - job.id
            _stages.value = _stages.value - job.id
        }
    }

    private suspend fun primaryUpload(job: TransferJobEntity, file: RecordingFileEntity, settings: AppSettings) {
        if (file.primaryMessageId != null) {
            enqueueBackupIfNeeded(file)
            finish(job, JobState.DONE, null)
            if (settings.deleteAfterUpload) cleaner.deleteLocalCopy(file.fileId)
            return
        }
        val path = file.finalPath
        if (path == null || !File(path).exists()) {
            recordings.setStatus(file.fileId, TransferStatus.CORRUPTED)
            finish(job, JobState.FAILED, "Local file is missing")
            events.raise(
                EventType.UPLOAD, EventSeverity.CRITICAL, "Upload failed",
                "A recording is missing from local storage before it could be uploaded.",
                dedupeKey = "missing-${file.fileId}", cooldownMs = 3_600_000L, cameraId = file.cameraId,
            )
            return
        }
        val zone = ZoneId.of(file.zoneId)
        val chat = settings.primaryChatId
        val topic = topics.resolveForRecording(TopicRole.PRIMARY, chat, file.cameraId, file.cameraName, file.startMillis, zone, settings)

        // Idempotency: an earlier attempt may have uploaded the file before the app died.
        if (job.attempts > 0) {
            gateway.findByToken(chat, topic, file.fileId)?.let { existing ->
                Timber.i("found earlier upload of %s, not uploading again", file.fileId.take(8))
                recordPrimary(job, file, existing, topic)
                return
            }
        }
        val started = job.copy(attempts = job.attempts + 1, updatedAt = time.nowMillis())
        jobs.update(started)
        recordings.setStatus(file.fileId, TransferStatus.UPLOADING)

        // Optional compression: upload a smaller re-encoded copy and keep the original on the phone.
        var uploadPath = path
        var uploadSize = file.sizeBytes
        var compressed: File? = null
        try {
            if (settings.compressUploads && toolkit.available) {
                _stages.value = _stages.value + (job.id to JobStage.COMPRESSING)
                val tmp = File("$path.upload.mp4")
                val ok = try {
                    toolkit.compressForUpload(path, tmp.path)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    tmp.delete()
                    throw e
                } catch (e: Exception) {
                    Timber.w("compression could not run: %s", e.describe())
                    false
                }
                if (ok && tmp.length() in 1 until file.sizeBytes) {
                    Timber.i("compressed %s: %d -> %d bytes", file.fileId.take(8), file.sizeBytes, tmp.length())
                    val before = file.sizeBytes; val after = tmp.length()
                    runCatching { settingsStore.update { it.copy(lastOriginalBytes = before, lastCompressedBytes = after) } }
                    compressed = tmp
                    uploadPath = tmp.path
                    uploadSize = tmp.length()
                } else {
                    // Failed, or not smaller (for example H.265 turned into larger H.264): send the original.
                    Timber.i("compression gave no smaller file for %s, uploading the original", file.fileId.take(8))
                    tmp.delete()
                }
            }
            _stages.value = _stages.value + (job.id to JobStage.UPLOADING)

            if (uploadSize > gateway.uploadLimitBytes.value && gateway.uploadLimitBytes.value > 0) {
                recordings.setStatus(file.fileId, TransferStatus.FAILED)
                finish(job, JobState.FAILED, "File is larger than the account upload limit")
                events.raise(
                    EventType.UPLOAD, EventSeverity.CRITICAL, "File too large for Telegram",
                    "A segment is larger than your account can upload. Use a shorter segment length.",
                    dedupeKey = "too-large", cooldownMs = 3_600_000L, cameraId = file.cameraId,
                )
                return
            }

            val startedAt = time.nowMillis()
            // A compressed copy is always H.264, so the "H.265 as document" rule no longer applies to it.
            val asDocument = settings.sendHevcAsDocument && file.codec == "H265" && compressed == null
            val sent = gateway.uploadVideo(
                VideoUpload(
                    chatId = chat,
                    topicId = topic,
                    path = uploadPath,
                    caption = captionFor(file),
                    durationSeconds = (file.durationMs / 1000).toInt(),
                    width = file.width,
                    height = file.height,
                    thumbnailPath = file.thumbnailPath?.takeIf { File(it).exists() },
                    supportsStreaming = true,
                    asDocument = asDocument,
                ),
            ) { done, total ->
                _progress.value = _progress.value + (job.id to (done to total))
            }
            val seconds = ((time.nowMillis() - startedAt) / 1000.0).coerceAtLeast(1.0)
            val speed = (uploadSize / seconds).toLong()
            _throughput.value = if (_throughput.value == 0L) speed else (_throughput.value * 0.7 + speed * 0.3).toLong()
            recordPrimary(started, file, sent, topic, settings.deleteAfterUpload)
        } finally {
            compressed?.delete()
        }
    }

    private suspend fun recordPrimary(
        job: TransferJobEntity, file: RecordingFileEntity, sent: SentMessage, topic: Long,
        cleanUp: Boolean = false,
    ) {
        recordings.setPrimary(file.fileId, sent.chatId, topic, sent.messageId, sent.remoteFileId, TransferStatus.PRIMARY_DONE)
        finish(job, JobState.DONE, null)
        enqueueBackupIfNeeded(recordings.get(file.fileId) ?: file)
        // "Clean up after upload": Telegram confirmed the upload, so the phone copy goes.
        if (cleanUp) cleaner.deleteLocalCopy(file.fileId)
    }

    private suspend fun enqueueBackupIfNeeded(file: RecordingFileEntity) {
        if (file.backupMessageId != null) return
        val existing = jobs.latestFor(file.fileId, JobKind.BACKUP_COPY)
        if (existing != null && existing.state != JobState.CANCELLED && existing.state != JobState.FAILED) return
        val now = time.nowMillis()
        jobs.insert(
            TransferJobEntity(
                fileId = file.fileId, kind = JobKind.BACKUP_COPY, state = JobState.PENDING,
                attemptId = UUID.randomUUID().toString(), attempts = 0, priority = 20, nextAttemptAt = 0,
                bytesDone = 0, bytesTotal = file.sizeBytes, lastError = null, createdAt = now, updatedAt = now,
            ),
        )
        recordings.setStatus(file.fileId, TransferStatus.BACKUP_PENDING)
    }

    private suspend fun backupCopy(job: TransferJobEntity, file: RecordingFileEntity, settings: AppSettings) {
        val primaryMessage = file.primaryMessageId
        val primaryChat = file.primaryChatId
        if (primaryMessage == null || primaryChat == null) {
            finish(job, JobState.CANCELLED, "No primary upload to copy from")
            return
        }
        if (file.backupMessageId != null) {
            finish(job, JobState.DONE, null)
            return
        }
        if (!settings.backupConfigured) {
            // Nothing is lost: the primary copy exists. Wait until a backup group is chosen.
            jobs.update(job.copy(state = JobState.WAITING, nextAttemptAt = time.nowMillis() + 60_000L, updatedAt = time.nowMillis()))
            events.raise(
                EventType.BACKUP, EventSeverity.WARNING, "No backup group set",
                "Recordings are uploaded but not yet copied. Choose a backup group in Settings.",
                dedupeKey = "no-backup-chat", cooldownMs = 6 * 3_600_000L,
            )
            return
        }
        val zone = ZoneId.of(file.zoneId)
        val chat = settings.backupChatId
        val topic = topics.resolveForRecording(TopicRole.BACKUP, chat, file.cameraId, file.cameraName, file.startMillis, zone, settings)

        if (job.attempts > 0) {
            // Best effort: the user account may not be able to search the backup group when a bot fills it.
            runCatching { gateway.findByToken(chat, topic, file.fileId) }.getOrNull()?.let { existing ->
                recordBackup(job, file, existing, topic)
                return
            }
        }
        jobs.update(job.copy(attempts = job.attempts + 1, updatedAt = time.nowMillis()))
        recordings.setStatus(file.fileId, TransferStatus.BACKUP_IN_PROGRESS)

        // With a bot, Telegram's own answer to the copy request is the verification: the bot cannot read the group back.
        if (bot.usesBotFor(chat)) {
            val viaBot = try {
                bot.copy(primaryChat, primaryMessage, chat, topic)
            } catch (e: TelegramException.NotFound) {
                null // the main message is gone; the fallback below re-uploads from local storage if it can
            } catch (e: TelegramException.Permission) {
                events.raise(
                    EventType.BACKUP, EventSeverity.WARNING, "Backup bot cannot copy",
                    "The bot is not allowed to copy into or out of the groups. Backups continue through your account. " +
                        "Check the bot in Settings, Telegram groups.",
                    dedupeKey = "bot-permission", cooldownMs = 6 * 3_600_000L,
                )
                null
            }
            if (viaBot != null) {
                recordBackup(job, file, viaBot, topic)
                return
            }
        }

        val sent = try {
            gateway.copyMessage(primaryChat, primaryMessage, chat, topic)
        } catch (e: TelegramException.NotFound) {
            // The primary message vanished. If the file is still local, upload it to the backup group directly.
            val path = file.finalPath?.takeIf { File(it).exists() } ?: throw e
            gateway.uploadVideo(
                VideoUpload(
                    chatId = chat, topicId = topic, path = path, caption = captionFor(file),
                    durationSeconds = (file.durationMs / 1000).toInt(), width = file.width, height = file.height,
                    thumbnailPath = file.thumbnailPath?.takeIf { File(it).exists() },
                    asDocument = settings.sendHevcAsDocument && file.codec == "H265",
                ),
            ) { done, total -> _progress.value = _progress.value + (job.id to (done to total)) }
        }
        if (!gateway.messageExists(sent.chatId, sent.messageId)) {
            throw TelegramException.Network("Backup copy could not be verified")
        }
        recordBackup(job, file, sent, topic)
    }

    private suspend fun recordBackup(job: TransferJobEntity, file: RecordingFileEntity, sent: SentMessage, topic: Long) {
        recordings.setBackup(file.fileId, sent.chatId, topic, sent.messageId, sent.remoteFileId, TransferStatus.BACKUP_DONE)
        finish(job, JobState.DONE, null)
        // A verified backup may free local space. The storage manager only deletes safe files.
        val settings = settingsStore.settings.first()
        val status = storage.status(settings)
        if (status.totalBytes > 0 && status.freeBytes * 100 / status.totalBytes < 100 - settings.storageWarnPercent) {
            storage.reclaim(status.totalBytes / 20)
        }
    }

    private fun captionFor(file: RecordingFileEntity): String = CaptionBuilder.build(
        CaptionInfo(
            fileId = file.fileId, cameraId = file.cameraId, cameraName = file.cameraName,
            startMillis = file.startMillis, endMillis = file.endMillis, partIndex = file.partIndex,
            width = file.width, height = file.height, codec = file.codec, sizeBytes = file.sizeBytes,
            sha256 = file.sha256, zone = ZoneId.of(file.zoneId),
        ),
    )

    // ------------------------------------------------------------------ failures

    private suspend fun finish(job: TransferJobEntity, state: JobState, error: String?) {
        val latest = jobs.get(job.id) ?: job
        jobs.update(latest.copy(state = state, lastError = error, updatedAt = time.nowMillis()))
    }

    private suspend fun handleFailure(job: TransferJobEntity, e: Exception) {
        val now = time.nowMillis()
        val latest = jobs.get(job.id) ?: job
        val attempts = latest.attempts
        when (e) {
            is TelegramException.TopicMissing -> {
                // Forget the cached topic and retry immediately without counting it as a failed attempt.
                val file = recordings.get(job.fileId)
                if (file != null) {
                    val settings = settingsStore.settings.first()
                    val role = if (job.kind == JobKind.PRIMARY_UPLOAD) TopicRole.PRIMARY else TopicRole.BACKUP
                    val chat = if (role == TopicRole.PRIMARY) settings.primaryChatId else settings.backupChatId
                    topics.forget(role, chat, file.cameraId, file.startMillis, ZoneId.of(file.zoneId), settings)
                }
                jobs.update(latest.copy(state = JobState.PENDING, nextAttemptAt = now, lastError = "Topic missing, recreating", updatedAt = now))
            }
            is TelegramException.Unavailable, is TelegramException.NotLoggedIn -> {
                jobs.update(latest.copy(state = JobState.WAITING, nextAttemptAt = now + 30_000, lastError = e.message, updatedAt = now))
            }
            is TelegramException.Permission -> {
                jobs.update(latest.copy(state = JobState.WAITING, nextAttemptAt = now + 10 * 60_000L, lastError = e.message, updatedAt = now))
                events.raise(
                    EventType.TELEGRAM, EventSeverity.CRITICAL, "Telegram permission problem",
                    "Telegram refused to let this account post. Check the group admin rights.",
                    dedupeKey = "tg-permission", cooldownMs = 3_600_000L,
                )
            }
            else -> {
                if (blockReason(settingsStore.settings.first()) == BlockReason.NO_NETWORK) {
                    // The connection dropped: that is not the upload's fault. Wait for the network, do not count it toward giving up.
                    jobs.update(latest.copy(state = JobState.WAITING, nextAttemptAt = now + 5_000, lastError = "No internet. Waiting for the network.", updatedAt = now))
                    recordings.setStatus(job.fileId, TransferStatus.WAITING_FOR_NETWORK)
                    Timber.tag("Queue").i("transfer %d paused: no internet, will continue when it is back", job.id)
                } else if (attempts >= MAX_ATTEMPTS) {
                    jobs.update(latest.copy(state = JobState.FAILED, lastError = e.message, updatedAt = now))
                    recordings.setStatus(job.fileId, TransferStatus.FAILED)
                    events.raise(
                        EventType.UPLOAD, EventSeverity.CRITICAL, "Transfer failed",
                        "A recording failed after $attempts attempts. You can retry it from the queue.",
                        dedupeKey = "fail-${job.id}", cooldownMs = 3_600_000L,
                    )
                } else {
                    jobs.update(
                        latest.copy(
                            state = JobState.RETRY_WAIT, nextAttemptAt = now + Backoff.delayMillis(attempts),
                            lastError = e.message, updatedAt = now,
                        ),
                    )
                    recordings.setStatus(job.fileId, TransferStatus.RETRY_WAIT)
                }
            }
        }
        Timber.w("transfer job %d failed: %s", job.id, e.describe())
    }

    suspend fun retry(jobId: Long) = jobs.retryNow(jobId, time.nowMillis())
    suspend fun cancel(jobId: Long) {
        val job = jobs.get(jobId)
        jobs.cancel(jobId, time.nowMillis())
        // A running upload does not notice the database change, so stop it for real.
        if (job != null && job.state == JobState.RUNNING) cancelAllFor(job.fileId)
    }

    /** Removes an entry from the queue list. A running entry is stopped first. The video is not touched. */
    suspend fun removeFromQueue(jobId: Long) {
        cancel(jobId)
        jobs.deleteJob(jobId)
    }

    private companion object {
        const val MAX_ATTEMPTS = 8
    }
}
