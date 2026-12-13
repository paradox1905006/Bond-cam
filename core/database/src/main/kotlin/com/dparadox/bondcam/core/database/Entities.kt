package com.dparadox.bondcam.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dparadox.bondcam.core.model.DownloadSource
import com.dparadox.bondcam.core.model.DownloadState
import com.dparadox.bondcam.core.model.JobKind
import com.dparadox.bondcam.core.model.JobState
import com.dparadox.bondcam.core.model.RecordingEngine
import com.dparadox.bondcam.core.model.RtspTransport
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TransferStatus

@Entity(tableName = "cameras")
data class CameraEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val port: Int,
    val path: String,
    val username: String,
    val transport: RtspTransport,
    val enabled: Boolean,
    val audioEnabled: Boolean,
    val needsPassword: Boolean,
    val createdAt: Long,
    val secure: Boolean = false,
)

/**
 * One finalized (or in-progress) video file. [fileId] is a stable UUID that also appears in the
 * Telegram caption, so the archive can be rebuilt from Telegram history (spec sections 14 and 37).
 */
@Entity(
    tableName = "recordings",
    indices = [Index("cameraId"), Index("startMillis"), Index("status")],
)
data class RecordingFileEntity(
    @PrimaryKey val fileId: String,
    val cameraId: Long,
    val cameraName: String,
    val sessionId: String,
    val startMillis: Long,
    val endMillis: Long,
    val zoneId: String,
    val partIndex: Int,
    val engine: RecordingEngine,
    val status: TransferStatus,
    val tempPath: String?,
    val finalPath: String?,
    val thumbnailPath: String?,
    val sizeBytes: Long,
    val sha256: String,
    val codec: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val clockJump: Boolean,
    val partialRecovered: Boolean,
    val pinned: Boolean,
    val localDeleted: Boolean,
    val primaryChatId: Long?,
    val primaryTopicId: Long?,
    val primaryMessageId: Long?,
    val primaryRemoteFileId: String?,
    val backupChatId: Long?,
    val backupTopicId: Long?,
    val backupMessageId: Long?,
    val backupRemoteFileId: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "transfer_jobs",
    indices = [Index("fileId"), Index("state"), Index("nextAttemptAt")],
)
data class TransferJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileId: String,
    val kind: JobKind,
    val state: JobState,
    val attemptId: String,
    val attempts: Int,
    val priority: Int,
    val nextAttemptAt: Long,
    val bytesDone: Long,
    val bytesTotal: Long,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Maps (role, chat, camera, bucket) to a Telegram forum topic. Primary and backup IDs are independent. */
@Entity(tableName = "topic_mappings")
data class TopicMappingEntity(
    @PrimaryKey val key: String,
    val role: TopicRole,
    val chatId: Long,
    val topicId: Long,
    val name: String,
    val createdAt: Long,
)

@Entity(tableName = "download_jobs", indices = [Index("fileId")])
data class DownloadJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileId: String,
    val title: String,
    val source: DownloadSource,
    val state: DownloadState,
    val bytesDone: Long,
    val bytesTotal: Long,
    val localPath: String?,
    val savedUri: String?,
    val lastError: String?,
    val createdAt: Long,
)
