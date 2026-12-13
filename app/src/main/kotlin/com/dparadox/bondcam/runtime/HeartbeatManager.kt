package com.dparadox.bondcam.runtime

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.DeviceRole
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.telegram.TopicResolver
import java.time.Instant
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Recorder role: keeps one status message in the primary group up to date.
 * Viewer role: watches that message and raises an alert when it goes stale, which is the only way to
 * learn that the recorder died without running a server (spec section 36).
 * Remote commands are not implemented.
 */
@Singleton
class HeartbeatManager @Inject constructor(
    private val gateway: TelegramGateway,
    private val topics: TopicResolver,
    private val settingsStore: SettingsDataStore,
    private val health: HealthMonitor,
    private val coordinator: RecordingCoordinator,
    private val events: EventRaiser,
    private val time: TimeSource,
) {
    private var loop: Job? = null
    private var viewerMessage: Pair<Long, Long>? = null // chat id to message id

    fun start(scope: CoroutineScope) {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                val settings = settingsStore.settings.first()
                try {
                    if (gateway.authState.value == AuthState.Ready && settings.primaryConfigured) {
                        if (settings.deviceRole == DeviceRole.RECORDER) publish() else check()
                    }
                } catch (e: Exception) {
                    Timber.w("heartbeat failed: %s", e.describe())
                }
                val minutes = if (settings.deviceRole == DeviceRole.VIEWER) 1 else settings.heartbeatMinutes.coerceAtLeast(1)
                delay(minutes * 60_000L)
            }
        }
    }

    fun stop() { loop?.cancel(); loop = null }

    private fun statusText(): String {
        val h = health.state.value
        val states = coordinator.states.value
        val recording = states.values.count { it is CameraRecState.Recording }
        return buildString {
            appendLine(STATUS_TOKEN)
            appendLine("Updated: ${DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(time.nowMillis()).atZone(time.zoneId()))}")
            appendLine("Cameras recording: $recording of ${states.size}")
            if (h != null) {
                appendLine("Queue: ${h.queuedFiles} files, ${h.queuedBytes / 1_048_576} MB")
                appendLine("Battery: ${h.device.batteryPercent}%${if (h.device.charging) " (charging)" else ""}")
                appendLine("Free storage: ${h.storage.freeBytes / 1_048_576} MB")
                appendLine("Safety: ${h.safety}")
            }
        }.trim()
    }

    private suspend fun publish() {
        val settings = settingsStore.settings.first()
        val chat = settings.primaryChatId
        val topic = topics.resolveService(TopicRole.STATUS, chat)
        val text = statusText()
        if (settings.statusMessageId != 0L) {
            try {
                gateway.editText(chat, settings.statusMessageId, text)
                return
            } catch (e: TelegramException.NotFound) {
                Timber.i("status message vanished, sending a new one")
            } catch (e: TelegramException.TopicMissing) {
                Timber.i("status topic vanished, sending a new one")
            }
        }
        val sent = gateway.sendText(chat, topic, text)
        settingsStore.update { it.copy(statusMessageId = sent.messageId) }
    }

    private suspend fun check() {
        val settings = settingsStore.settings.first()
        val chat = settings.primaryChatId
        val known = viewerMessage?.takeIf { it.first == chat }
        val message = known ?: gateway.findByToken(chat, 0, STATUS_TOKEN)?.let { chat to it.messageId }
        if (message == null) return
        viewerMessage = message
        val last = gateway.messageEditOrSendDate(message.first, message.second) ?: return
        val ageMinutes = (time.nowMillis() / 1000 - last) / 60
        if (ageMinutes > settings.heartbeatMinutes * STALE_FACTOR) {
            events.raise(
                EventType.SYSTEM, EventSeverity.CRITICAL, "Recorder is silent",
                "The recorder has not reported for $ageMinutes minutes. It may be off, offline or crashed.",
                dedupeKey = "recorder-silent", cooldownMs = 30 * 60_000L,
            )
        }
    }

    companion object {
        const val STATUS_TOKEN = "bondcam-status"
        private const val STALE_FACTOR = 3
    }
}
