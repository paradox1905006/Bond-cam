package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.domain.RecordEventUseCase
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/** Single place that turns "something happened" into an event row and, for warnings, a notification. */
@Singleton
class EventRaiser @Inject constructor(
    private val record: RecordEventUseCase,
    private val notifications: NotificationHelper,
    private val time: TimeSource,
) {
    private val lastRaised = ConcurrentHashMap<String, Long>()

    /**
     * @param dedupeKey events with the same key are suppressed for [cooldownMs] so a flapping
     * camera or a full disk does not flood the event center.
     */
    suspend fun raise(
        type: EventType,
        severity: EventSeverity,
        title: String,
        message: String,
        dedupeKey: String? = null,
        cooldownMs: Long = 0,
        cameraId: Long? = null,
        recordingFileId: Long? = null,
        notify: Boolean = severity != EventSeverity.INFO,
    ) {
        val now = time.nowMillis()
        if (dedupeKey != null) {
            val last = lastRaised[dedupeKey]
            if (last != null && now - last < cooldownMs) return
            lastRaised[dedupeKey] = now
        }
        Timber.i("event %s/%s: %s", type, severity, title)
        try {
            record(type, severity, title, message, cameraId = cameraId, recordingFileId = null)
        } catch (e: Exception) {
            Timber.w("could not store event: %s", e.describe())
        }
        if (notify) notifications.alert((dedupeKey ?: title).hashCode(), title, message)
    }
}
