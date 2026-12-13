package com.dparadox.bondcam.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.dparadox.bondcam.core.model.TransferStatus
import kotlinx.coroutines.flow.Flow

data class StatusCount(val status: TransferStatus, val count: Int)

@Dao
interface CameraDao {
    @Query("SELECT * FROM cameras ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<CameraEntity>>

    @Query("SELECT * FROM cameras ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<CameraEntity>

    @Query("SELECT * FROM cameras WHERE id = :id")
    suspend fun get(id: Long): CameraEntity?

    @Query("SELECT * FROM cameras WHERE id = :id")
    fun observe(id: Long): Flow<CameraEntity?>

    @Insert
    suspend fun insert(camera: CameraEntity): Long

    @Update
    suspend fun update(camera: CameraEntity)

    @Query("DELETE FROM cameras WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE cameras SET audioEnabled = :enabled WHERE id = :id")
    suspend fun setAudio(id: Long, enabled: Boolean)

    @Query("UPDATE cameras SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Upsert
    suspend fun upsertAll(cameras: List<CameraEntity>)
}

/** The newest picture of a camera: the thumbnail of its latest recording. */
data class CameraThumb(val cameraId: Long, val thumbnailPath: String?)

@Dao
interface RecordingDao {
    @Query(
        "SELECT cameraId AS cameraId, thumbnailPath AS thumbnailPath FROM recordings WHERE thumbnailPath IS NOT NULL AND localDeleted = 0 " +
            "AND startMillis = (SELECT MAX(r.startMillis) FROM recordings r WHERE r.cameraId = recordings.cameraId AND r.thumbnailPath IS NOT NULL AND r.localDeleted = 0) " +
            "GROUP BY cameraId",
    )
    fun observeLatestThumbnails(): Flow<List<CameraThumb>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(file: RecordingFileEntity): Long

    @Upsert
    suspend fun upsert(file: RecordingFileEntity)

    @Upsert
    suspend fun upsertAll(files: List<RecordingFileEntity>)

    @Query("SELECT * FROM recordings WHERE fileId = :fileId")
    suspend fun get(fileId: String): RecordingFileEntity?

    @Query("SELECT * FROM recordings WHERE fileId = :fileId")
    fun observe(fileId: String): Flow<RecordingFileEntity?>

    @Query("SELECT * FROM recordings ORDER BY startMillis DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<RecordingFileEntity>>

    @Query(
        "SELECT * FROM recordings WHERE (:cameraId = 0 OR cameraId = :cameraId) " +
            "ORDER BY startMillis DESC LIMIT :limit",
    )
    fun observeFiltered(cameraId: Long, limit: Int): Flow<List<RecordingFileEntity>>

    @Query("SELECT * FROM recordings WHERE cameraId = :cameraId ORDER BY startMillis DESC LIMIT :limit")
    fun observeForCamera(cameraId: Long, limit: Int): Flow<List<RecordingFileEntity>>

    @Query("SELECT * FROM recordings WHERE startMillis >= :fromMs AND startMillis < :toMs ORDER BY startMillis")
    suspend fun inRange(fromMs: Long, toMs: Long): List<RecordingFileEntity>

    @Query("SELECT * FROM recordings")
    suspend fun all(): List<RecordingFileEntity>

    @Query("SELECT status, COUNT(*) AS count FROM recordings GROUP BY status")
    fun observeStatusCounts(): Flow<List<StatusCount>>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM recordings WHERE localDeleted = 0")
    fun observeLocalUsageBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM recordings WHERE localDeleted = 0")
    suspend fun localUsageBytes(): Long

    @Query(
        "SELECT COALESCE(SUM(sizeBytes), 0) FROM recordings WHERE localDeleted = 0 AND status IN " +
            "('QUEUED','UPLOADING','PRIMARY_DONE','BACKUP_PENDING','BACKUP_IN_PROGRESS','RETRY_WAIT','WAITING_FOR_NETWORK')",
    )
    suspend fun pendingBytes(): Long

    @Query("SELECT * FROM recordings WHERE status IN ('RECORDING','FINALIZING','REMUXING')")
    suspend fun unfinished(): List<RecordingFileEntity>

    @Query(
        "SELECT * FROM recordings WHERE status = 'BACKUP_DONE' AND pinned = 0 AND localDeleted = 0 " +
            "AND finalPath IS NOT NULL AND backupMessageId IS NOT NULL ORDER BY startMillis ASC LIMIT :limit",
    )
    suspend fun cleanupCandidates(limit: Int): List<RecordingFileEntity>

    @Query("UPDATE recordings SET status = :status WHERE fileId = :fileId")
    suspend fun setStatus(fileId: String, status: TransferStatus)

    @Query("UPDATE recordings SET pinned = :pinned WHERE fileId = :fileId")
    suspend fun setPinned(fileId: String, pinned: Boolean)

    /** Removes the list entry only. The caller deletes the files and cancels transfer jobs first. */
    @Query("DELETE FROM recordings WHERE fileId = :fileId")
    suspend fun delete(fileId: String)

    @Query("UPDATE recordings SET localDeleted = 1, finalPath = NULL WHERE fileId = :fileId")
    suspend fun markLocalDeleted(fileId: String)

    /** A stop or crash can leave "uploading" behind. Nothing is uploading when the app starts, so put those files back to waiting. */
    @Query(
        "UPDATE recordings SET status = CASE status WHEN 'UPLOADING' THEN 'QUEUED' ELSE 'BACKUP_PENDING' END " +
            "WHERE status IN ('UPLOADING','BACKUP_IN_PROGRESS')",
    )
    suspend fun settleInterrupted()

    @Query(
        "UPDATE recordings SET primaryChatId = :chatId, primaryTopicId = :topicId, primaryMessageId = :messageId, " +
            "primaryRemoteFileId = :remoteFileId, status = :status WHERE fileId = :fileId",
    )
    suspend fun setPrimary(
        fileId: String,
        chatId: Long,
        topicId: Long,
        messageId: Long,
        remoteFileId: String?,
        status: TransferStatus,
    )

    @Query(
        "UPDATE recordings SET backupChatId = :chatId, backupTopicId = :topicId, backupMessageId = :messageId, " +
            "backupRemoteFileId = :remoteFileId, status = :status WHERE fileId = :fileId",
    )
    suspend fun setBackup(
        fileId: String,
        chatId: Long,
        topicId: Long,
        messageId: Long,
        remoteFileId: String?,
        status: TransferStatus,
    )

    @Query("SELECT COUNT(*) FROM recordings WHERE cameraId = :cameraId AND startMillis >= :fromMs AND startMillis < :toMs")
    suspend fun countForCameraInRange(cameraId: Long, fromMs: Long, toMs: Long): Int
}

@Dao
interface TransferDao {
    @Insert
    suspend fun insert(job: TransferJobEntity): Long

    @Update
    suspend fun update(job: TransferJobEntity)

    @Query("SELECT * FROM transfer_jobs WHERE id = :id")
    suspend fun get(id: Long): TransferJobEntity?

    @Query(
        "SELECT * FROM transfer_jobs WHERE state IN ('PENDING','RETRY_WAIT','WAITING') AND nextAttemptAt <= :now " +
            "ORDER BY priority DESC, createdAt ASC LIMIT :limit",
    )
    suspend fun due(now: Long, limit: Int): List<TransferJobEntity>

    @Query("SELECT * FROM transfer_jobs WHERE fileId = :fileId AND kind = :kind ORDER BY id DESC LIMIT 1")
    suspend fun latestFor(fileId: String, kind: com.dparadox.bondcam.core.model.JobKind): TransferJobEntity?

    @Query("SELECT * FROM transfer_jobs WHERE state NOT IN ('DONE','CANCELLED') ORDER BY priority DESC, createdAt ASC")
    fun observeActive(): Flow<List<TransferJobEntity>>

    @Query("SELECT * FROM transfer_jobs ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransferJobEntity>>

    /** After process death RUNNING jobs are re-queued. Their attemptId is kept so duplicates can be detected. */
    @Query("UPDATE transfer_jobs SET state = 'PENDING' WHERE state = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("UPDATE transfer_jobs SET state = 'CANCELLED', updatedAt = :now WHERE id = :id AND state != 'DONE'")
    suspend fun cancel(id: Long, now: Long)

    @Query("UPDATE transfer_jobs SET state = 'PENDING', nextAttemptAt = 0, lastError = NULL, updatedAt = :now WHERE id = :id")
    suspend fun retryNow(id: Long, now: Long)

    @Query("UPDATE transfer_jobs SET state = 'CANCELLED', updatedAt = :now WHERE fileId = :fileId AND state NOT IN ('DONE','CANCELLED')")
    suspend fun cancelForFile(fileId: String, now: Long)

    /** The network is back: jobs that were waiting out a retry delay try again now instead of after the delay. */
    @Query("UPDATE transfer_jobs SET nextAttemptAt = 0 WHERE state IN ('RETRY_WAIT','WAITING')")
    suspend fun wakeWaiting()

    /** Removes one entry from the queue list. The video itself is not touched. */
    @Query("DELETE FROM transfer_jobs WHERE id = :id")
    suspend fun deleteJob(id: Long)

    /** Removes every queue entry of a recording that was removed from the app. */
    @Query("DELETE FROM transfer_jobs WHERE fileId = :fileId")
    suspend fun deleteForFile(fileId: String)
}

@Dao
interface TopicDao {
    @Query("SELECT * FROM topic_mappings WHERE `key` = :key")
    suspend fun get(key: String): TopicMappingEntity?

    @Upsert
    suspend fun upsert(mapping: TopicMappingEntity)

    @Upsert
    suspend fun upsertAll(mappings: List<TopicMappingEntity>)

    @Query("DELETE FROM topic_mappings WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM topic_mappings")
    suspend fun all(): List<TopicMappingEntity>
}

@Dao
interface DownloadDao {
    @Insert
    suspend fun insert(job: DownloadJobEntity): Long

    @Update
    suspend fun update(job: DownloadJobEntity)

    @Query("SELECT * FROM download_jobs WHERE id = :id")
    suspend fun get(id: Long): DownloadJobEntity?

    @Query("SELECT * FROM download_jobs ORDER BY createdAt DESC LIMIT 100")
    fun observeAll(): Flow<List<DownloadJobEntity>>
}
