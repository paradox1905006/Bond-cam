package com.dparadox.bondcam.backup

import kotlinx.serialization.Serializable

const val EXPORT_FORMAT_VERSION = 1

/** Camera settings only. Passwords are never exported: restored cameras ask for them again. */
@Serializable
data class ExportCamera(
    val id: Long,
    val name: String,
    val host: String,
    val port: Int,
    val path: String,
    val username: String,
    val transport: String,
    val audioEnabled: Boolean,
    val secure: Boolean = false,
)

@Serializable
data class ExportRecording(
    val fileId: String,
    val cameraId: Long,
    val cameraName: String,
    val sessionId: String,
    val startMillis: Long,
    val endMillis: Long,
    val zoneId: String,
    val partIndex: Int,
    val sizeBytes: Long,
    val sha256: String,
    val codec: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val clockJump: Boolean = false,
    val partialRecovered: Boolean = false,
    val pinned: Boolean = false,
    val primaryChatId: Long? = null,
    val primaryTopicId: Long? = null,
    val primaryMessageId: Long? = null,
    val primaryRemoteFileId: String? = null,
    val backupChatId: Long? = null,
    val backupTopicId: Long? = null,
    val backupMessageId: Long? = null,
    val backupRemoteFileId: String? = null,
)

@Serializable
data class ExportTopic(val key: String, val role: String, val chatId: Long, val topicId: Long, val name: String)

@Serializable
data class ExportFile(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersion: String,
    /** "primary" carries primary message ids, "backup" carries backup message ids. */
    val kind: String,
    val date: String,
    val generatedAt: Long,
    val zone: String,
    val cameras: List<ExportCamera>,
    val recordings: List<ExportRecording>,
    val topics: List<ExportTopic>,
)

@Serializable
data class ManifestEntry(
    val name: String,
    val sha256: String,
    val sizeBytes: Long,
    val chatId: Long? = null,
    val messageId: Long? = null,
)

@Serializable
data class Manifest(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersion: String,
    val month: String,
    val generatedAt: Long,
    val latestDate: String,
    val files: List<ManifestEntry>,
)
