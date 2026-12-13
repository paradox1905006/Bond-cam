package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.database.TransferDao
import com.dparadox.bondcam.core.database.TransferJobEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.JobKind
import com.dparadox.bondcam.core.model.JobState
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.RecordingEngine
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.logic.SegmentNaming
import com.dparadox.bondcam.media.MediaInspector
import com.dparadox.bondcam.storage.StorageManager
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

enum class FinalizeOutcome { FINALIZED, DISCARDED, CORRUPTED, DEFERRED, SKIPPED }

/**
 * Turns a closed crash-tolerant .ts segment into a verified, faststart MP4 with a database row and a
 * queued upload job (spec section 9). The row exists before remuxing starts, so a crash in the
 * middle is visible to [recoverDirectory] on the next start.
 */
@Singleton
class SegmentFinalizer @Inject constructor(
    private val toolkit: MediaToolkit,
    private val storage: StorageManager,
    private val recordings: RecordingDao,
    private val transfers: TransferDao,
    private val settingsStore: SettingsDataStore,
    private val time: TimeSource,
    private val events: EventRaiser,
) {
    private val mutex = Mutex()

    suspend fun finalize(
        ts: File,
        camera: CameraEntity,
        sessionId: String,
        partialRecovered: Boolean,
        clockJump: Boolean,
    ): FinalizeOutcome = mutex.withLock {
        if (!ts.exists()) return@withLock FinalizeOutcome.SKIPPED
        val zone = time.zoneId()
        val parsed = SegmentNaming.parse(ts.name, zone) ?: return@withLock FinalizeOutcome.SKIPPED
        if (ts.length() < MIN_SEGMENT_BYTES) {
            ts.delete()
            return@withLock FinalizeOutcome.DISCARDED
        }
        if (!toolkit.available) return@withLock FinalizeOutcome.DEFERRED

        val settings = settingsStore.settings.first()
        val root = storage.resolveRoot(settings) ?: return@withLock FinalizeOutcome.DEFERRED
        val segmentMs = settings.segmentMinutes * 60_000L
        val bucketStart = parsed.startMillis / segmentMs * segmentMs
        val partIndex = 1 + recordings.countForCameraInRange(camera.id, bucketStart, bucketStart + segmentMs)

        val fileId = UUID.randomUUID().toString()
        val finalDir = storage.finalDir(root, camera.id)
        val out = File(finalDir, SegmentNaming.finalName(camera.id, parsed.startMillis, partIndex, zone))
        val tmp = File(finalDir, out.name + ".tmp")
        val now = time.nowMillis()

        // Row first, so an interrupted remux can be found and retried.
        val pending = RecordingFileEntity(
            fileId = fileId, cameraId = camera.id, cameraName = camera.name, sessionId = sessionId,
            startMillis = parsed.startMillis, endMillis = parsed.startMillis, zoneId = zone.id,
            partIndex = partIndex, engine = RecordingEngine.ENGINE_A, status = TransferStatus.REMUXING,
            tempPath = ts.path, finalPath = null, thumbnailPath = null, sizeBytes = ts.length(), sha256 = "",
            codec = "unknown", width = 0, height = 0, durationMs = 0, clockJump = clockJump,
            partialRecovered = partialRecovered, pinned = false, localDeleted = false,
            primaryChatId = null, primaryTopicId = null, primaryMessageId = null, primaryRemoteFileId = null,
            backupChatId = null, backupTopicId = null, backupMessageId = null, backupRemoteFileId = null,
            createdAt = now,
        )
        recordings.upsert(pending)

        val remuxed = toolkit.remuxToFaststartMp4(ts.path, tmp.path)
        if (!remuxed || !tmp.renameTo(out)) {
            tmp.delete()
            return@withLock markCorrupted(pending, camera, "Remux failed; the raw segment was kept.")
        }
        val info = MediaInspector.probe(out.path)
        if (info == null) {
            out.delete()
            return@withLock markCorrupted(pending, camera, "The finished file could not be read; the raw segment was kept.")
        }
        val sha = MediaInspector.sha256(out)
        val thumb = File(storage.thumbDir(root), "$fileId.jpg").takeIf { MediaInspector.thumbnail(out.path, it) }

        recordings.upsert(
            pending.copy(
                endMillis = parsed.startMillis + info.durationMs,
                status = TransferStatus.QUEUED,
                tempPath = null,
                finalPath = out.path,
                thumbnailPath = thumb?.path,
                sizeBytes = out.length(),
                sha256 = sha,
                codec = info.codec,
                width = info.width,
                height = info.height,
                durationMs = info.durationMs,
            ),
        )
        transfers.insert(
            TransferJobEntity(
                fileId = fileId, kind = JobKind.PRIMARY_UPLOAD, state = JobState.PENDING,
                attemptId = UUID.randomUUID().toString(), attempts = 0, priority = PRIORITY_UPLOAD,
                nextAttemptAt = 0, bytesDone = 0, bytesTotal = out.length(), lastError = null,
                createdAt = now, updatedAt = now,
            ),
        )
        ts.delete()
        if (partialRecovered) {
            events.raise(
                EventType.RECORDING, EventSeverity.INFO, "Recording recovered",
                "A segment of ${camera.name} was recovered after an interruption and queued for upload.",
                cameraId = camera.id,
            )
        }
        Timber.i("segment finalized: %s", fileId.take(8))
        FinalizeOutcome.FINALIZED
    }

    private suspend fun markCorrupted(row: RecordingFileEntity, camera: CameraEntity, message: String): FinalizeOutcome {
        recordings.upsert(row.copy(status = TransferStatus.CORRUPTED))
        events.raise(
            EventType.RECORDING, EventSeverity.WARNING, "Recording could not be finalized", message,
            dedupeKey = "corrupt-${camera.id}", cooldownMs = 10 * 60_000L, cameraId = camera.id,
        )
        return FinalizeOutcome.CORRUPTED
    }

    /** Finalizes every leftover segment in a directory, for example after a crash or reboot. */
    suspend fun recoverDirectory(dir: File, camera: CameraEntity, sessionId: String) {
        val leftovers = dir.listFiles { f -> f.isFile && f.name.endsWith(".ts") }?.sortedBy { it.name }.orEmpty()
        for (file in leftovers) finalize(file, camera, sessionId, partialRecovered = true, clockJump = false)
    }

    companion object {
        const val MIN_SEGMENT_BYTES = 32 * 1024L
        const val PRIORITY_UPLOAD = 10
        const val PRIORITY_BACKUP = 20
    }
}
