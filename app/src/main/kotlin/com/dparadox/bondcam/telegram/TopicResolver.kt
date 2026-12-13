package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.TopicDao
import com.dparadox.bondcam.core.database.TopicMappingEntity
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.logic.TopicNaming
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Finds or creates the forum topic for a recording (spec section 14). Primary and backup topic ids
 * are stored separately and never assumed equal. A chat that is not a forum uses topic id 0
 * (the main thread), which is reported as a limitation in the setup screen.
 */
@Singleton
class TopicResolver @Inject constructor(
    private val gateway: TelegramGateway,
    private val topics: TopicDao,
    private val time: TimeSource,
    private val bot: BotBackup,
) {
    private val mutex = Mutex()
    private var forumCache: Map<Long, Boolean> = emptyMap()
    private var forumCacheAt = 0L

    private suspend fun isForum(chatId: Long): Boolean {
        val now = time.nowMillis()
        if (bot.usesBotFor(chatId)) {
            // The bot is the one that has to create topics in the backup group, so ask it first.
            try {
                return bot.isForum(chatId)
            } catch (e: TelegramException.FloodWait) {
                throw e
            } catch (e: TelegramException) {
                // Not usable (not in the group, wrong rights): the user account answers instead.
            }
        }
        if (now - forumCacheAt > CACHE_MS || chatId !in forumCache) {
            forumCache = gateway.listChats(200).associate { it.id to it.isForum }
            forumCacheAt = now
        }
        return forumCache[chatId] == true
    }

    suspend fun resolveForRecording(
        role: TopicRole,
        chatId: Long,
        cameraId: Long,
        cameraName: String,
        startMillis: Long,
        zone: ZoneId,
        settings: AppSettings,
    ): Long = mutex.withLock {
        if (!isForum(chatId)) return@withLock 0L
        val strategy = settings.topicStrategy
        val keyCamera = TopicNaming.keyCameraId(strategy, cameraId)
        val key = TopicNaming.key(role, chatId, keyCamera, TopicNaming.bucket(strategy, startMillis, zone))
        topics.get(key)?.let { return@withLock it.topicId }
        val name = TopicNaming.name(strategy, cameraName, startMillis, zone)
        create(key, role, chatId, name)
    }

    /** Topics for non-video traffic: database exports and the status message. */
    suspend fun resolveService(role: TopicRole, chatId: Long): Long = mutex.withLock {
        if (!isForum(chatId)) return@withLock 0L
        val key = TopicNaming.serviceKey(role, chatId)
        topics.get(key)?.let { return@withLock it.topicId }
        val name = if (role == TopicRole.DATABASE) TopicNaming.DATABASE_TOPIC_NAME else TopicNaming.STATUS_TOPIC_NAME
        create(key, role, chatId, name)
    }

    /** Called when Telegram says a topic no longer exists, so the next resolve recreates it. */
    suspend fun forget(role: TopicRole, chatId: Long, cameraId: Long, startMillis: Long, zone: ZoneId, settings: AppSettings) {
        val strategy = settings.topicStrategy
        val key = TopicNaming.key(
            role, chatId, TopicNaming.keyCameraId(strategy, cameraId), TopicNaming.bucket(strategy, startMillis, zone),
        )
        topics.delete(key)
    }

    private suspend fun create(key: String, role: TopicRole, chatId: Long, name: String): Long {
        // A topic with this name may already exist in this chat (for example one mirrored from the main group).
        topics.all().firstOrNull { it.chatId == chatId && it.name == name }?.let { same ->
            topics.upsert(TopicMappingEntity(key, role, chatId, same.topicId, name, time.nowMillis()))
            return same.topicId
        }
        val id = createInChat(chatId, name)
        topics.upsert(TopicMappingEntity(key, role, chatId, id, name, time.nowMillis()))
        return id
    }

    /** The bot creates topics in the backup group when bot mode is on; any problem on its side falls back to the user account. */
    private suspend fun createInChat(chatId: Long, name: String): Long {
        if (bot.usesBotFor(chatId)) {
            try {
                return bot.createTopic(chatId, name)
            } catch (e: TelegramException.FloodWait) {
                throw e
            } catch (e: TelegramException.Network) {
                throw e
            } catch (e: TelegramException) {
                // Bot lacks the manage-topics right or is not in the group: use the user account.
            }
        }
        return gateway.createForumTopic(chatId, name)
    }

    data class MirrorResult(val created: Int, val alreadyThere: Int, val remaining: Int)

    /**
     * Makes the backup group's topic list match the main group's (same names, same structure). Topics known locally
     * keep their keys, so a later backup copy finds its topic directly; topics that exist only in the main group
     * (for example ones the user made by hand) are read from Telegram and mirrored by name. At most [maxNew] topics are
     * created per call to stay far below Telegram's flood limits; call again to continue.
     */
    suspend fun mirrorBackupTopics(settings: AppSettings, maxNew: Int = 15): MirrorResult = mutex.withLock {
        val main = settings.primaryChatId
        val backup = settings.backupChatId
        if (main == 0L || backup == 0L || main == backup || !isForum(backup)) return@withLock MirrorResult(0, 0, 0)

        val existingBackup = runCatching { gateway.listForumTopics(backup) }.getOrDefault(emptyList()).associateBy { it.name }
        var created = 0
        var there = 0
        var remaining = 0
        val wanted = LinkedHashMap<String, Pair<TopicRole, String>>() // backup key -> role and name
        for (row in topics.all()) {
            if (row.chatId != main) continue
            val parts = row.key.split('|')
            if (parts.size < 4) continue
            val role = if (row.role == TopicRole.PRIMARY) TopicRole.BACKUP else row.role
            if (role != TopicRole.BACKUP && role != TopicRole.DATABASE && role != TopicRole.STATUS) continue
            wanted["${role.name}|$backup|${parts[2]}|${parts[3]}"] = role to row.name
        }
        val knownNames = wanted.values.map { it.second }.toSet()
        runCatching { gateway.listForumTopics(main) }.getOrDefault(emptyList()).forEach { t ->
            if (t.name !in knownNames) wanted.putIfAbsent("${TopicRole.BACKUP.name}|$backup|0|mirror:${t.name}", TopicRole.BACKUP to t.name)
        }
        for ((key, target) in wanted) {
            val (role, name) = target
            if (topics.get(key) != null) { there++; continue }
            val sameName = topics.all().firstOrNull { it.chatId == backup && it.name == name }?.topicId ?: existingBackup[name]?.id
            if (sameName != null) {
                topics.upsert(TopicMappingEntity(key, role, backup, sameName, name, time.nowMillis()))
                there++
                continue
            }
            if (created >= maxNew) { remaining++; continue }
            val id = createInChat(backup, name)
            topics.upsert(TopicMappingEntity(key, role, backup, id, name, time.nowMillis()))
            created++
        }
        MirrorResult(created, there, remaining)
    }

    private companion object {
        const val CACHE_MS = 10 * 60_000L
    }
}
