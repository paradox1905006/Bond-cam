package com.dparadox.bondcam.storage

import androidx.annotation.StringRes
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.TransferDao
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.runtime.BondCamRuntime
import com.dparadox.bondcam.runtime.TransferManager
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

sealed interface DeleteResult {
    data object Done : DeleteResult
    data class Blocked(@StringRes val reason: Int) : DeleteResult
}

/**
 * Deletes a recording from the phone on the user's request. It never touches Telegram: copies already uploaded
 * stay there and can be downloaded again. A recording that is being written, played or marked "Keep" is refused.
 * A running upload or backup of the recording is stopped first, so a long press in the queue can always remove a video.
 */
@Singleton
class RecordingDeleter @Inject constructor(
    private val recordings: RecordingDao,
    private val transfers: TransferDao,
    private val manager: TransferManager,
    private val runtime: BondCamRuntime,
    private val storage: StorageManager,
) {
    /**
     * @param removeEntry also remove the recording from the in-app list. When false and a copy exists in Telegram,
     * the entry stays as a "download from Telegram" item. A recording that exists nowhere else is always removed
     * from the list, because there would be nothing left to show.
     */
    suspend fun delete(fileId: String, removeEntry: Boolean): DeleteResult {
        val file = recordings.get(fileId) ?: return DeleteResult.Done
        if (file.pinned) return DeleteResult.Blocked(R.string.delete_blocked_pinned)
        // "Recording", "finalizing" and "remuxing" only mean "being written right now" while the recorder runs.
        // After a stop or a crash they are leftovers, and nothing can be using the file.
        if (runtime.running.value && file.status in WRITING) return DeleteResult.Blocked(R.string.delete_blocked_busy)
        // The player or a download has the file open: not ours to stop. An upload is: it is stopped below.
        if (fileId in storage.leasedIds() && !manager.isTransferring(fileId)) return DeleteResult.Blocked(R.string.delete_blocked_in_use)

        // Stop queued and running uploads first so nothing looks for a file that is about to go away.
        if (!manager.cancelAllFor(fileId)) return DeleteResult.Blocked(R.string.delete_blocked_busy)
        if (fileId in storage.leasedIds()) return DeleteResult.Blocked(R.string.delete_blocked_in_use)

        val paths = listOfNotNull(file.finalPath, file.tempPath, file.thumbnailPath)
        for (path in paths) {
            val f = File(path)
            if (f.exists() && !f.delete()) {
                Timber.w("could not delete %s", f.name)
                if (path == file.finalPath) return DeleteResult.Blocked(R.string.delete_blocked_failed)
            }
        }

        val inTelegram = file.primaryMessageId != null || file.backupMessageId != null
        if (removeEntry || !inTelegram) {
            recordings.delete(fileId)
            transfers.deleteForFile(fileId)
        } else {
            recordings.markLocalDeleted(fileId)
            // The cancelled transfer jobs can no longer move this status on, so settle it on what is true now.
            recordings.setStatus(fileId, if (file.backupMessageId != null) TransferStatus.BACKUP_DONE else TransferStatus.PRIMARY_DONE)
        }
        Timber.i("recording %s deleted (entry removed: %s)", fileId.take(8), removeEntry || !inTelegram)
        return DeleteResult.Done
    }

    private companion object {
        val WRITING = setOf(TransferStatus.RECORDING, TransferStatus.FINALIZING, TransferStatus.REMUXING)
    }
}
