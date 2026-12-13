package com.dparadox.bondcam.domain

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveEventsUseCase @Inject constructor(private val repository: EventRepository) {
    operator fun invoke(limit: Int = DEFAULT_LIMIT): Flow<List<Event>> = repository.observeLatest(limit)

    private companion object {
        const val DEFAULT_LIMIT = 200
    }
}

class AcknowledgeEventUseCase @Inject constructor(private val repository: EventRepository) {
    suspend operator fun invoke(id: Long) = repository.acknowledge(id)
}

class RecordEventUseCase @Inject constructor(
    private val repository: EventRepository,
    private val timeSource: TimeSource,
) {
    suspend operator fun invoke(
        type: EventType,
        severity: EventSeverity,
        title: String,
        message: String,
        cameraId: Long? = null,
        recordingFileId: Long? = null,
        metadataJson: String? = null,
    ): Long = repository.record(
        Event(
            type = type,
            severity = severity,
            cameraId = cameraId,
            recordingFileId = recordingFileId,
            title = title,
            message = message,
            metadataJson = metadataJson,
            timestamp = timeSource.nowMillis(),
        ),
    )
}
