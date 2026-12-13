package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.security.SecretNames
import com.dparadox.bondcam.core.security.SecretStore
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

enum class BotProblemCode {
    NO_TOKEN, TOKEN_REJECTED, UNREACHABLE, NO_BACKUP_GROUP, MAIN_NOT_MEMBER, BACKUP_NOT_ADMIN,
    BACKUP_NO_TOPIC_RIGHT, BACKUP_NOT_FORUM, MAIN_NOT_ADMIN_NOTE,
}

data class BotProblem(val code: BotProblemCode, val chat: String = "")

data class BotCheck(val username: String?, val problems: List<BotProblem>) {
    val ok: Boolean get() = username != null && problems.none { it.code != BotProblemCode.MAIN_NOT_ADMIN_NOTE }
}

/**
 * The optional bot that fills the backup group (see docs/BOT_BACKUP.md). The user account still uploads to the main
 * group; the bot copies each file from the main group into the backup group on Telegram's servers, so a banned or
 * deleted main group does not take the backup with it. The token is entered by the user and lives only in the
 * encrypted secret store.
 */
class BotBackup(
    private val secrets: SecretStore,
    private val settingsStore: SettingsDataStore,
    private val factory: (String) -> BotApi = { HttpBotApi(it) },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    @Volatile private var cached: Pair<String, BotApi>? = null

    fun hasToken(): Boolean = secrets.contains(SecretNames.TELEGRAM_BOT_TOKEN)

    fun saveToken(token: String) {
        val t = token.trim()
        require(Regex("""\d{5,}:[A-Za-z0-9_-]{30,}""").matches(t)) { "That does not look like a bot token (123456:ABC...)" }
        secrets.put(SecretNames.TELEGRAM_BOT_TOKEN, t)
        cached = null
    }

    fun clearToken() {
        secrets.remove(SecretNames.TELEGRAM_BOT_TOKEN)
        cached = null
    }

    private fun api(): BotApi? {
        val token = runCatching { secrets.get(SecretNames.TELEGRAM_BOT_TOKEN) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        cached?.let { if (it.first == token) return it.second }
        return factory(token).also { cached = token to it }
    }

    private fun need(): BotApi = api() ?: throw TelegramException.Permission("No bot token is saved")

    /** True when files for [chatId] should go through the bot: bot mode is on, a token exists and it is the backup group. */
    suspend fun usesBotFor(chatId: Long): Boolean {
        val s = settingsStore.settings.first()
        return s.backupViaBot && s.backupConfigured && chatId == s.backupChatId && api() != null
    }

    /** Copies a message the user account posted (TDLib id) into the backup group. Returns the copy with a TDLib-style id. */
    suspend fun copy(fromChat: Long, tdlibMessageId: Long, toChat: Long, toTopic: Long): SentMessage {
        val botId = retrying {
            need().copyMessage(fromChat, BotIds.messageToBot(tdlibMessageId), toChat, BotIds.topicToBot(toTopic))
        }
        return SentMessage(toChat, toTopic, BotIds.messageFromBot(botId), null, System.currentTimeMillis() / 1000)
    }

    suspend fun sendDocument(chat: Long, topic: Long, file: File, caption: String): SentMessage {
        val botId = retrying { need().sendDocument(chat, BotIds.topicToBot(topic), file, caption) }
        return SentMessage(chat, topic, BotIds.messageFromBot(botId), null, System.currentTimeMillis() / 1000)
    }

    /** The bot's role in a chat, or null if the bot is not in it or the chat is unknown to the bot. */
    suspend fun memberOf(chat: Long): BotMember? {
        val bot = api() ?: return null
        return try {
            val me = bot.getMe()
            bot.getMember(chat, me.id).takeIf { it.isMember }
        } catch (e: TelegramException) {
            null
        }
    }

    /** Title of a chat as the bot sees it, or null. */
    suspend fun chatTitle(chat: Long): String? = try {
        api()?.getChat(chat)?.title?.takeIf { it.isNotBlank() }
    } catch (e: TelegramException) {
        null
    }

    suspend fun isForum(chat: Long): Boolean = retrying { need().getChat(chat).isForum }

    suspend fun createTopic(chat: Long, name: String): Long = retrying { need().createForumTopic(chat, name) }

    /** Setup test for the UI: token valid, bot present in both groups, rights on the backup group. */
    suspend fun check(): BotCheck {
        val bot = api() ?: return BotCheck(null, listOf(BotProblem(BotProblemCode.NO_TOKEN)))
        val s = settingsStore.settings.first()
        val me = try {
            bot.getMe()
        } catch (e: TelegramException.Permission) {
            return BotCheck(null, listOf(BotProblem(BotProblemCode.TOKEN_REJECTED)))
        } catch (e: TelegramException) {
            return BotCheck(null, listOf(BotProblem(BotProblemCode.UNREACHABLE)))
        }
        val problems = mutableListOf<BotProblem>()
        if (!s.backupConfigured) problems += BotProblem(BotProblemCode.NO_BACKUP_GROUP)
        if (s.primaryConfigured) {
            val m = runCatching { bot.getMember(s.primaryChatId, me.id) }.getOrNull()
            if (m == null || !m.isMember) problems += BotProblem(BotProblemCode.MAIN_NOT_MEMBER, s.primaryChatTitle)
            else if (!m.isAdmin) problems += BotProblem(BotProblemCode.MAIN_NOT_ADMIN_NOTE, s.primaryChatTitle)
        }
        if (s.backupConfigured) {
            val m = runCatching { bot.getMember(s.backupChatId, me.id) }.getOrNull()
            val chat = runCatching { bot.getChat(s.backupChatId) }.getOrNull()
            if (m == null || !m.isAdmin) problems += BotProblem(BotProblemCode.BACKUP_NOT_ADMIN, s.backupChatTitle)
            else if (chat?.isForum == true && !m.canManageTopics) problems += BotProblem(BotProblemCode.BACKUP_NO_TOPIC_RIGHT, s.backupChatTitle)
            if (chat != null && !chat.isForum) problems += BotProblem(BotProblemCode.BACKUP_NOT_FORUM, s.backupChatTitle)
        }
        return BotCheck(me.username, problems)
    }

    /** Honours Telegram's retry_after a few times; if it keeps saying wait, the caller's own backoff takes over. */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: TelegramException.FloodWait) {
                attempt++
                if (attempt >= 3 || e.seconds > 60) throw e
                sleep(e.seconds * 1000L + 300L)
            }
        }
    }
}
