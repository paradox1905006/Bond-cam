package com.dparadox.bondcam.storage

import com.dparadox.bondcam.core.database.RecordingDao
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * "Clean up after upload". Once Telegram has confirmed an upload, the copy on the phone is deleted.
 * There is no download or checksum check: the confirmation from Telegram is the proof. A video marked Keep stays.
 */
@Singleton
class UploadCleaner @Inject constructor(
    private val recordings: RecordingDao,
) {
    suspend fun deleteLocalCopy(fileId: String) {
        val file = recordings.get(fileId) ?: return
        if (file.pinned || file.localDeleted || file.primaryMessageId == null) return
        val path = file.finalPath ?: return
        val local = File(path)
        if (local.exists() && !local.delete()) {
            Timber.tag("Cleanup").w("could not delete %s", local.name)
            return
        }
        recordings.markLocalDeleted(fileId)
        Timber.tag("Cleanup").i("%s uploaded, phone copy deleted", fileId.take(8))
    }
}
