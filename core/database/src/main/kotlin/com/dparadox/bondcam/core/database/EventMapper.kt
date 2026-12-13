package com.dparadox.bondcam.core.database

import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType

fun EventEntity.toModel(): Event = Event(
    id = id,
    type = EventType.entries.firstOrNull { it.name == eventType } ?: EventType.SYSTEM,
    severity = EventSeverity.entries.firstOrNull { it.name == severity } ?: EventSeverity.INFO,
    cameraId = cameraId,
    recordingFileId = recordingFileId,
    title = title,
    message = message,
    metadataJson = metadataJson,
    acknowledged = acknowledged,
    timestamp = timestamp,
)

fun Event.toEntity(): EventEntity = EventEntity(
    id = id,
    eventType = type.name,
    severity = severity.name,
    cameraId = cameraId,
    recordingFileId = recordingFileId,
    title = title,
    message = message,
    metadataJson = metadataJson,
    acknowledged = acknowledged,
    timestamp = timestamp,
)
