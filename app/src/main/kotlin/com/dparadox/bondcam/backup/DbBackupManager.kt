package com.dparadox.bondcam.backup

import com.dparadox.bondcam.core.common.describe
import android.content.Context
import androidx.room.withTransaction
import com.dparadox.bondcam.BuildConfig
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.BondCamDatabase
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.database.TopicMappingEntity
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.model.RecordingEngine
import com.dparadox.bondcam.core.model.RtspTransport
import com.dparadox.bondcam.core.model.RemoteDocument
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TransferStatus
import com.dparadox.bondcam.media.MediaInspector
import com.dparadox.bondcam.runtime.EventRaiser
import com.dparadox.bondcam.telegram.BotBackup
import com.dparadox.bondcam.telegram.TopicResolver
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber

data class RestoreReport(
    val cameras: Int,
    val recordingsAdded: Int,
    val recordingsMerged: Int,
    val skippedCorrupt: Int,
    val filesRead: Int = 0,
)

/** Which history database to bring back. The main group and the backup group each have their own. */
enum class RestoreSource { PRIMARY_DB, BACKUP_DB, BOTH }

/** [days] = 0 restores everything, otherwise only recordings that started within that many days. */
data class RestoreOptions(val source: RestoreSource = RestoreSource.BOTH, val days: Int = 0)

/**
 * Daily database export (pushed once a day at 00:00) to both groups plus restore on a new device (spec sections 18 and 37).
 * Status: partially implemented. Export and restore from the latest manifest work. Rebuilding the index
 * by scanning captions when no manifest exists is not implemented.
 */
@Singleton
class DbBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: BondCamDatabase,
    private val gateway: TelegramGateway,
    private val topics: TopicResolver,
    private val bot: BotBackup,
    private val settingsStore: SettingsDataStore,
    private val events: EventRaiser,
    private val time: TimeSource,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val exportDir get() = File(context.filesDir, "exports").apply { mkdirs() }

    /**
     * Daily scheduler. The database lives on this phone all the time and is pushed to Telegram once a day, at 00:00
     * local time, covering the day that just ended. Nothing is pushed in between. If a push fails (no network,
     * Telegram down) it is retried every [RETRY_MS] until it works. If the phone was off at midnight, the missed day
     * is pushed when the service starts again.
     */
    suspend fun runScheduler() {
        while (currentCoroutineContext().isActive) {
            val sleep = try {
                runIfDue()
                millisUntilNextMidnight().coerceIn(1_000L, MAX_SLEEP_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("daily database push failed, retrying later: %s", e.describe())
                RETRY_MS
            }
            // Waking up at least every few minutes also copes with clock and time zone changes.
            delay(sleep)
        }
    }

    private fun millisUntilNextMidnight(): Long {
        val zone = time.zoneId()
        val now = Instant.ofEpochMilli(time.nowMillis()).atZone(zone)
        val next = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return next - time.nowMillis() + 1_000L
    }

    /** Pushes every day that ended and has not been pushed yet (at most 7). Does nothing, without network use, when none is due. */
    suspend fun runIfDue() {
        val settings = settingsStore.settings.first()
        val zone = time.zoneId()
        val today = Instant.ofEpochMilli(time.nowMillis()).atZone(zone).toLocalDate()
        val yesterday = today.minusDays(1)
        val last = settings.lastDbExportDate.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (last == null) {
            // First run: there is no earlier history to push. The first push happens at the next 00:00.
            settingsStore.update { it.copy(lastDbExportDate = yesterday.toString()) }
            return
        }
        if (!last.isBefore(yesterday)) return // already pushed for the last finished day
        if (gateway.authState.value != AuthState.Ready || !settings.primaryConfigured) return
        // Keep the backup group's topics in step with the main group's (cheap when nothing is missing).
        if (settings.backupConfigured) runCatching { topics.mirrorBackupTopics(settings) }
        var day = last.plusDays(1).let { if (it.isBefore(yesterday.minusDays(6))) yesterday.minusDays(6) else it }
        while (!day.isAfter(yesterday)) {
            exportDay(day)
            day = day.plusDays(1)
        }
    }

    suspend fun exportDay(date: LocalDate) {
        val zone = time.zoneId()
        val settings = settingsStore.settings.first()
        // The push happens at 00:00 exactly, so a segment that started shortly before midnight may not be finalized
        // yet. Each push therefore reaches back one segment length (plus a margin); restore merges by file id, so the
        // overlap never creates duplicates, and such a segment is picked up by the next day's push.
        val overlap = (settings.segmentMinutes + 10) * 60_000L
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli() - overlap
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        export(date, from, to, full = false)
        settingsStore.update { it.copy(lastDbExportDate = date.toString()) }
    }

    /** "Back up now": the complete history of both databases in one snapshot each, sent to both groups. */
    suspend fun backupNow() {
        require(gateway.authState.value == AuthState.Ready) { "Log in to Telegram first" }
        val settings = settingsStore.settings.first()
        require(settings.primaryConfigured) { "Choose the main group first" }
        if (settings.backupConfigured) runCatching { topics.mirrorBackupTopics(settings) }
        export(LocalDate.now(time.zoneId()), 0L, Long.MAX_VALUE, full = true)
    }

    private suspend fun export(date: LocalDate, from: Long, to: Long, full: Boolean) {
        val zone = time.zoneId()
        val settings = settingsStore.settings.first()
        val recs = db.recordingDao().inRange(from, to)
        val cameras = db.cameraDao().getAll().map {
            ExportCamera(it.id, it.name, it.host, it.port, it.path, it.username, it.transport.name, it.audioEnabled, it.secure)
        }
        val topicRows = db.topicDao().all().map { ExportTopic(it.key, it.role.name, it.chatId, it.topicId, it.name) }
        val stamp = date.toString().replace('-', '_')
        val month = "%04d_%02d".format(date.year, date.monthValue)
        val infix = if (full) "db_full_" else "db_"

        // Two separate databases: "primary" knows the main group's message ids, "backup" the backup group's.
        val files = listOf("primary", "backup").map { kind ->
            val export = ExportFile(
                EXPORT_FORMAT_VERSION, SCHEMA_VERSION, BuildConfig.VERSION_NAME, kind, date.toString(),
                time.nowMillis(), zone.id, cameras, recs.map { it.toExport(kind) }, topicRows,
            )
            File(exportDir, "${kind}_$infix$stamp.json").also { it.writeText(json.encodeToString(export)) }
        }

        // Both groups hold both databases, so either group alone is enough to restore after the other is lost.
        val chats = listOf(settings.primaryChatId, settings.backupChatId).filter { it != 0L }.distinct()
        val entries = mutableListOf<ManifestEntry>()
        for (chat in chats) {
            for (file in files) {
                val messageId = sendFile(chat, file, "BondCam database export $date")
                entries += ManifestEntry(file.name, MediaInspector.sha256(file), file.length(), chat, messageId)
            }
        }

        val manifestFile = File(exportDir, "daily_manifest_$month.json")
        val previous = runCatching { json.decodeFromString<Manifest>(manifestFile.readText()) }.getOrNull()
        val merged = (previous?.files.orEmpty().filter { old -> entries.none { it.name == old.name && it.chatId == old.chatId } }) + entries
        val manifest = Manifest(
            EXPORT_FORMAT_VERSION, SCHEMA_VERSION, BuildConfig.VERSION_NAME, month.replace('_', '-'),
            time.nowMillis(), date.toString(), merged,
        )
        val text = json.encodeToString(manifest)
        manifestFile.writeText(text)
        val latest = File(exportDir, "latest_manifest.json").also { it.writeText(text) }
        for (chat in chats) {
            for (f in listOf(manifestFile, latest)) sendFile(chat, f, "BondCam manifest $date")
        }
        // The database exports stay on this phone as well; only old daily files are pruned.
        pruneLocalExports()
        events.raise(
            EventType.BACKUP, EventSeverity.INFO, "Database backed up",
            "Exported ${recs.size} recordings (${if (full) "full history" else date.toString()}) to ${chats.size} group(s).",
            notify = false,
        )
    }

    private fun pruneLocalExports() {
        val cutoff = time.nowMillis() - LOCAL_EXPORT_KEEP_DAYS * 86_400_000L
        exportDir.listFiles { f -> f.isFile && f.name.matches(EXPORT_FILE_NAME) && f.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    /**
     * Sends one export file to a group's database topic and returns its TDLib-style message id. The backup group is
     * filled by the bot when bot mode is on (so it works even if the user account cannot post there); a bot problem
     * falls back to the user account.
     */
    private suspend fun sendFile(chat: Long, file: File, caption: String): Long {
        val topic = topics.resolveService(TopicRole.DATABASE, chat)
        if (bot.usesBotFor(chat)) {
            try {
                return bot.sendDocument(chat, topic, file, caption).messageId
            } catch (e: TelegramException.FloodWait) {
                throw e
            } catch (e: TelegramException.Network) {
                throw e
            } catch (e: TelegramException) {
                Timber.w("bot upload of an export failed, using the user account: %s", e.describe())
            }
        }
        val sent = gateway.uploadDocument(chat, topic, file.path, caption) { _, _ -> }
        check(gateway.messageExists(sent.chatId, sent.messageId)) { "Export upload could not be verified" }
        return sent.messageId
    }

    /**
     * Restores cameras, topics and the recording index from the manifests found in Telegram. [RestoreOptions] picks
     * which database (main group, backup group or both) and how far back. The account must be able to read the
     * group it restores from; a bot cannot read history.
     */
    suspend fun restore(options: RestoreOptions = RestoreOptions(), onStep: (String) -> Unit): RestoreReport {
        val settings = settingsStore.settings.first()
        val chats = listOf(settings.primaryChatId, settings.backupChatId).filter { it != 0L }.distinct()
        require(chats.isNotEmpty()) { "Choose a main or backup group first" }
        require(gateway.authState.value == AuthState.Ready) { "Log in to Telegram first" }

        onStep("Searching Telegram for manifests")
        val found = chats.flatMap { chat ->
            runCatching { gateway.searchDocuments(chat, "BondCam manifest", 100) }.getOrDefault(emptyList())
        }.filter { it.fileName == "latest_manifest.json" || it.fileName.startsWith("daily_manifest_") }
        if (found.isEmpty()) error("No BondCam manifest was found. Your Telegram account must be a member of the group it restores from.")
        // Newest copy of each manifest per group; monthly manifests together cover the whole history.
        val manifests = found.groupBy { it.message.chatId to it.fileName }.map { (_, v) -> v.maxBy { it.message.messageId } }

        val entries = LinkedHashMap<Pair<String, Long?>, ManifestEntry>()
        for ((i, doc) in manifests.withIndex()) {
            onStep("Reading manifest ${i + 1} of ${manifests.size}")
            val m = runCatching { json.decodeFromString<Manifest>(readDownload(doc.message.chatId, doc.message.messageId)) }.getOrNull() ?: continue
            if (m.formatVersion > EXPORT_FORMAT_VERSION) continue
            m.files.forEach { entries.putIfAbsent(it.name to it.chatId, it) }
        }
        val wanted = entries.values.filter { e ->
            when (options.source) {
                RestoreSource.PRIMARY_DB -> e.name.startsWith("primary_db")
                RestoreSource.BACKUP_DB -> e.name.startsWith("backup_db")
                RestoreSource.BOTH -> e.name.startsWith("primary_db") || e.name.startsWith("backup_db")
            }
        }.groupBy { it.name }
        if (wanted.isEmpty()) error("The manifests list no database exports for the selected source")

        var skipped = 0
        var read = 0
        val parsed = mutableListOf<ExportFile>()
        for ((index, group) in wanted.values.withIndex()) {
            onStep("Downloading export ${index + 1} of ${wanted.size}")
            val kindChat = if (group.first().name.startsWith("primary")) settings.primaryChatId else settings.backupChatId
            // Same file, one copy per group: try the matching group first, then the other one.
            val candidates = group.sortedBy { if (it.chatId == kindChat) 0 else 1 }.filter { it.chatId == null || it.chatId in chats }
            val file = candidates.firstNotNullOfOrNull { entry -> fetch(entry) }
            if (file == null) { skipped++; continue }
            parsed += file
            read++
        }

        val cutoff = if (options.days > 0) time.nowMillis() - options.days * 86_400_000L else Long.MIN_VALUE
        onStep("Merging into the local database")
        var added = 0
        var merged = 0
        var cameraCount = 0
        db.withTransaction {
            val seenCameras = HashSet<Long>()
            for (export in parsed) {
                for (c in export.cameras) {
                    if (!seenCameras.add(c.id)) continue
                    if (db.cameraDao().get(c.id) == null) {
                        db.cameraDao().upsertAll(
                            listOf(
                                CameraEntity(
                                    id = c.id, name = c.name, host = c.host, port = c.port, path = c.path,
                                    username = c.username, transport = runCatching { RtspTransport.valueOf(c.transport) }.getOrDefault(RtspTransport.TCP),
                                    enabled = false, audioEnabled = c.audioEnabled, needsPassword = true, createdAt = time.nowMillis(), secure = c.secure,
                                ),
                            ),
                        )
                        cameraCount++
                    }
                }
                db.topicDao().upsertAll(
                    export.topics.mapNotNull { t ->
                        runCatching { TopicMappingEntity(t.key, TopicRole.valueOf(t.role), t.chatId, t.topicId, t.name, time.nowMillis()) }.getOrNull()
                    },
                )
                for (r in export.recordings) {
                    if (r.startMillis < cutoff) continue
                    val existing = db.recordingDao().get(r.fileId)
                    if (existing == null) {
                        db.recordingDao().upsert(r.toEntity(time.nowMillis()))
                        added++
                    } else {
                        db.recordingDao().upsert(
                            existing.copy(
                                primaryChatId = existing.primaryChatId ?: r.primaryChatId,
                                primaryTopicId = existing.primaryTopicId ?: r.primaryTopicId,
                                primaryMessageId = existing.primaryMessageId ?: r.primaryMessageId,
                                primaryRemoteFileId = existing.primaryRemoteFileId ?: r.primaryRemoteFileId,
                                backupChatId = existing.backupChatId ?: r.backupChatId,
                                backupTopicId = existing.backupTopicId ?: r.backupTopicId,
                                backupMessageId = existing.backupMessageId ?: r.backupMessageId,
                                backupRemoteFileId = existing.backupRemoteFileId ?: r.backupRemoteFileId,
                            ),
                        )
                        merged++
                    }
                }
            }
        }
        Timber.i("restore finished: %d added, %d merged", added, merged)
        return RestoreReport(cameraCount, added, merged, skipped, read)
    }

    /** Downloads one export by the message id the manifest recorded, falling back to a search by file name. */
    private suspend fun fetch(entry: ManifestEntry): ExportFile? {
        val chat = entry.chatId ?: return null
        val path = try {
            entry.messageId?.let { gateway.downloadMessageFile(chat, it) { _, _ -> } }
        } catch (e: TelegramException.FloodWait) {
            throw e
        } catch (e: TelegramException) {
            null
        } ?: runCatching {
            val stem = entry.name.removeSuffix(".json")
            val doc: RemoteDocument? = gateway.searchDocuments(chat, stem, 20).firstOrNull { it.fileName == entry.name }
            doc?.let { gateway.downloadMessageFile(chat, it.message.messageId) { _, _ -> } }
        }.getOrNull() ?: return null
        val file = File(path)
        if (MediaInspector.sha256(file) != entry.sha256) return null
        return runCatching { json.decodeFromString<ExportFile>(file.readText()) }.getOrNull()
    }

    private suspend fun readDownload(chatId: Long, messageId: Long): String =
        File(gateway.downloadMessageFile(chatId, messageId) { _, _ -> }).readText()

    private fun RecordingFileEntity.toExport(kind: String) = ExportRecording(
        fileId = fileId, cameraId = cameraId, cameraName = cameraName, sessionId = sessionId,
        startMillis = startMillis, endMillis = endMillis, zoneId = zoneId, partIndex = partIndex,
        sizeBytes = sizeBytes, sha256 = sha256, codec = codec, width = width, height = height,
        durationMs = durationMs, clockJump = clockJump, partialRecovered = partialRecovered, pinned = pinned,
        primaryChatId = primaryChatId.takeIf { kind == "primary" },
        primaryTopicId = primaryTopicId.takeIf { kind == "primary" },
        primaryMessageId = primaryMessageId.takeIf { kind == "primary" },
        primaryRemoteFileId = primaryRemoteFileId.takeIf { kind == "primary" },
        backupChatId = backupChatId.takeIf { kind == "backup" },
        backupTopicId = backupTopicId.takeIf { kind == "backup" },
        backupMessageId = backupMessageId.takeIf { kind == "backup" },
        backupRemoteFileId = backupRemoteFileId.takeIf { kind == "backup" },
    )

    private fun ExportRecording.toEntity(now: Long) = RecordingFileEntity(
        fileId = fileId, cameraId = cameraId, cameraName = cameraName, sessionId = sessionId,
        startMillis = startMillis, endMillis = endMillis, zoneId = zoneId, partIndex = partIndex,
        engine = RecordingEngine.ENGINE_A,
        status = when {
            backupMessageId != null -> TransferStatus.BACKUP_DONE
            primaryMessageId != null -> TransferStatus.PRIMARY_DONE
            else -> TransferStatus.FAILED
        },
        tempPath = null, finalPath = null, thumbnailPath = null, sizeBytes = sizeBytes, sha256 = sha256,
        codec = codec, width = width, height = height, durationMs = durationMs, clockJump = clockJump,
        partialRecovered = partialRecovered, pinned = pinned, localDeleted = true,
        primaryChatId = primaryChatId, primaryTopicId = primaryTopicId, primaryMessageId = primaryMessageId,
        primaryRemoteFileId = primaryRemoteFileId, backupChatId = backupChatId, backupTopicId = backupTopicId,
        backupMessageId = backupMessageId, backupRemoteFileId = backupRemoteFileId, createdAt = now,
    )

    private companion object {
        /** Room schema version of this build; bump together with BondCamDatabase.version. */
        const val SCHEMA_VERSION = 2
        const val RETRY_MS = 15 * 60_000L
        const val MAX_SLEEP_MS = 5 * 60_000L
        const val LOCAL_EXPORT_KEEP_DAYS = 30
        val EXPORT_FILE_NAME = Regex("^(primary|backup)_db_.*\\.json$")
    }
}
