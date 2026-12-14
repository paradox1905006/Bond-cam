package com.dparadox.bondcam.stream

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.TelegramGateway
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** The id used in a stream link for footage that exists only in Telegram (it has no row on this phone). */
fun remoteStreamId(chatId: Long, messageId: Long): String = "tg.$chatId.$messageId"

/** Reverse of [remoteStreamId]: chat id and message id, or null when [id] is a normal recording id. */
internal fun parseRemoteStreamId(id: String): Pair<Long, Long>? {
    if (!id.startsWith("tg.")) return null
    val parts = id.removePrefix("tg.").split('.')
    if (parts.size != 2) return null
    val chat = parts[0].toLongOrNull() ?: return null
    val message = parts[1].toLongOrNull() ?: return null
    return chat to message
}

/** Where one recording can be played from: this phone's own address, and the Wi-Fi address when sharing on the Wi-Fi is on. */
data class StreamLinks(val local: String, val lan: String?)

/**
 * Owns the stream server. It starts when something wants to play a recording (or when sharing on the Wi-Fi is on) and
 * stops about 30 seconds after the last viewer leaves, unless sharing on the Wi-Fi is on. Recordings that are still on
 * the phone are read from the phone; the others are read from Telegram in pieces, nothing is saved.
 */
@Singleton
class StreamManager @Inject constructor(
    private val recordings: RecordingDao,
    private val gateway: TelegramGateway,
    private val settingsStore: SettingsDataStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val token = newToken()
    private val sources = ConcurrentHashMap<String, StreamSource>()
    private var server: StreamServer? = null
    private var serverLan = false
    private var viewers = 0
    private var stopJob: Job? = null

    init {
        // Turning Wi-Fi sharing on or off takes effect at once, on the same port, so a video that is playing keeps playing.
        scope.launch {
            settingsStore.settings.map { it.streamOnLan }.distinctUntilChanged().collect { lan ->
                lock.withLock { if (server != null && serverLan != lan) rebindLocked(lan) }
            }
        }
    }

    /** True when this recording can be played: its file is on the phone, or a Telegram copy exists. */
    fun canStream(f: RecordingFileEntity): Boolean =
        localFile(f) != null || (f.primaryChatId != null && f.primaryMessageId != null) || (f.backupChatId != null && f.backupMessageId != null)

    /** Starts the server if needed and returns the links for one recording. Call [release] when the player closes. */
    suspend fun open(fileId: String): StreamLinks {
        val source = resolve(fileId) ?: throw IllegalStateException("This recording cannot be streamed")
        val lan = settingsStore.settings.first().streamOnLan
        return lock.withLock {
            viewers++
            stopJob?.cancel()
            val s = ensureLocked(lan)
            Timber.tag(TAG).i("opened %s from %s (%d bytes)", fileId.take(8), source.label, source.size)
            val path = "/s/$token/$fileId.mp4"
            StreamLinks(
                local = "http://127.0.0.1:${s.port}$path",
                lan = if (lan) lanAddress()?.let { "http://$it:${s.port}$path" } else null,
            )
        }
    }

    /** The viewer left. With Wi-Fi sharing off the server stops soon after the last one. */
    fun release() {
        scope.launch {
            lock.withLock {
                viewers = (viewers - 1).coerceAtLeast(0)
                if (viewers == 0) scheduleStopLocked()
            }
        }
    }

    /** The address of the recordings list for browsers on the same Wi-Fi, or null when sharing is off or there is no Wi-Fi address. */
    suspend fun lanIndexUrl(): String? {
        if (!settingsStore.settings.first().streamOnLan) return null
        val address = lanAddress() ?: return null
        return lock.withLock {
            val s = ensureLocked(true)
            if (viewers == 0) scheduleStopLocked()
            "http://$address:${s.port}/s/$token/"
        }
    }

    // ------------------------------------------------------------------ server lifecycle (call with the lock held)

    private fun ensureLocked(lan: Boolean): StreamServer {
        val current = server
        if (current != null && serverLan == lan) return current
        return rebindLocked(lan)
    }

    private fun rebindLocked(lan: Boolean): StreamServer {
        val old = server
        val port = old?.port ?: PREFERRED_PORT
        old?.close(dropConnections = false)
        val s = StreamServer(
            bindAll = lan,
            preferredPort = port,
            token = token,
            scope = scope,
            sourceFor = { id -> resolve(id) },
            indexHtml = { buildIndex() },
        )
        server = s
        serverLan = lan
        return s
    }

    private fun scheduleStopLocked() {
        stopJob?.cancel()
        stopJob = scope.launch {
            delay(IDLE_STOP_MS)
            lock.withLock {
                if (viewers == 0 && !serverLan) {
                    server?.close(dropConnections = true)
                    server = null
                    sources.clear()
                    Timber.tag(TAG).i("stream server stopped (nobody is watching)")
                }
            }
        }
    }

    // ------------------------------------------------------------------ sources

    private fun localFile(f: RecordingFileEntity): File? =
        f.finalPath?.takeIf { !f.localDeleted }?.let { File(it) }?.takeIf { it.exists() }

    private suspend fun resolve(fileId: String): StreamSource? {
        sources[fileId]?.let { return it }
        parseRemoteStreamId(fileId)?.let { (chat, message) ->
            val remote = telegramSource(chat, message) ?: return null
            sources[fileId] = remote
            return remote
        }
        val f = recordings.get(fileId) ?: return null
        val found: StreamSource? = localFile(f)?.let { LocalSource(it) }
            ?: telegramSource(f.primaryChatId, f.primaryMessageId)
            ?: telegramSource(f.backupChatId, f.backupMessageId)
        if (found != null) sources[fileId] = found
        return found
    }

    private suspend fun telegramSource(chatId: Long?, messageId: Long?): StreamSource? {
        if (chatId == null || messageId == null) return null
        return try {
            TelegramSource(gateway, gateway.openStream(chatId, messageId))
        } catch (e: Exception) {
            Timber.tag(TAG).w("cannot open the Telegram copy: %s", e.describe())
            null
        }
    }

    // ------------------------------------------------------------------ the list page for browsers

    private suspend fun buildIndex(): String {
        val files = recordings.observeFiltered(0L, 300).first().filter { canStream(it) }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>BondCam</title>")
        sb.append("<style>body{font-family:system-ui,sans-serif;background:#080d14;color:#e6edf6;margin:0;padding:16px}")
        sb.append("h1{font-size:22px}a{display:block;padding:12px 14px;margin:8px 0;border:1px solid #1d2a38;border-radius:14px;background:#101820;color:#e6edf6;text-decoration:none}")
        sb.append("small{color:#8fa3b8}</style></head><body><h1>BondCam</h1>")
        if (files.isEmpty()) sb.append("<p>No recordings to play yet.</p>")
        for (f in files) {
            val minutes = f.durationMs / 60_000
            sb.append("<a href=\"").append(f.fileId).append(".mp4\">")
                .append(esc(f.cameraName)).append("<br><small>")
                .append(esc(fmt.format(Date(f.startMillis)))).append(" &middot; ").append(minutes).append(" min")
                .append(if (localFile(f) != null) " &middot; on the phone" else " &middot; from Telegram")
                .append("</small></a>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** The IPv4 address of this phone on the Wi-Fi (or hotspot), or null when there is none. */
    fun lanAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy {
                when {
                    it.name.startsWith("wlan") -> 0
                    it.name.startsWith("ap") || it.name.startsWith("swlan") -> 1
                    else -> 2
                }
            }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    private companion object {
        const val TAG = "Stream"
        const val PREFERRED_PORT = 8765
        const val IDLE_STOP_MS = 30_000L

        fun newToken(): String {
            val bytes = ByteArray(12)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
