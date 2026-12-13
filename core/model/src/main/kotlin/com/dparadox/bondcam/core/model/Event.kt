package com.dparadox.bondcam.core.model

enum class EventSeverity { INFO, WARNING, CRITICAL }

enum class EventType { SYSTEM, RECORDING, UPLOAD, BACKUP, STORAGE, THERMAL, SECURITY, TELEGRAM, RESTORE }

/**
 * One entry in the event center (spec section 28).
 * Known limitation: title and message are stored as plain text. For full localization,
 * a later phase should store a message key plus arguments in [metadataJson].
 */
data class Event(
    val id: Long = 0,
    val type: EventType,
    val severity: EventSeverity,
    val cameraId: Long? = null,
    val recordingFileId: Long? = null,
    val title: String,
    val message: String,
    val metadataJson: String? = null,
    val acknowledged: Boolean = false,
    val timestamp: Long,
)
