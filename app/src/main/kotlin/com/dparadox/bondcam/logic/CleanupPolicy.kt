package com.dparadox.bondcam.logic

import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.model.TransferStatus

/** Safe cleanup rule from spec section 12: never delete anything that is not BACKUP_DONE and verified. */
object CleanupPolicy {
    fun isEligible(file: RecordingFileEntity, leasedFileIds: Set<String>): Boolean =
        file.status == TransferStatus.BACKUP_DONE &&
            !file.pinned &&
            !file.localDeleted &&
            file.finalPath != null &&
            file.primaryMessageId != null &&
            file.backupMessageId != null &&
            file.sha256.isNotEmpty() &&
            file.fileId !in leasedFileIds

    /** Oldest first, until [bytesToFree] is covered. */
    fun select(
        candidates: List<RecordingFileEntity>,
        bytesToFree: Long,
        leasedFileIds: Set<String>,
    ): List<RecordingFileEntity> {
        var freed = 0L
        val chosen = mutableListOf<RecordingFileEntity>()
        for (c in candidates.sortedBy { it.startMillis }) {
            if (freed >= bytesToFree) break
            if (!isEligible(c, leasedFileIds)) continue
            chosen += c
            freed += c.sizeBytes
        }
        return chosen
    }
}

object Backoff {
    private const val BASE_MS = 15_000L
    private const val MAX_MS = 15L * 60 * 1000

    fun delayMillis(attempt: Int): Long {
        val exp = BASE_MS shl attempt.coerceIn(0, 6)
        return exp.coerceAtMost(MAX_MS)
    }
}
