package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.model.ChatInfo
import com.dparadox.bondcam.core.model.ForumTopic
import com.dparadox.bondcam.core.model.RemoteDocument
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.VideoUpload
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The single, global Telegram choke point (spec rule 23). A FloodWait from any call blocks every
 * other call until the wait has passed, and calls are spaced out so bursts cannot trigger one.
 * Long transfers are not held under the gate while they run; only their start is.
 */
class RateLimitedGateway(
    private val delegate: TelegramGateway,
    private val time: TimeSource,
    private val minSpacingMs: Long = 350L,
    private val maxAttempts: Int = 4,
) : TelegramGateway by delegate {

    private val gate = Mutex()
    @Volatile private var blockedUntil = 0L
    private var lastCallAt = 0L

    private suspend fun waitForTurn() = gate.withLock {
        val now = time.nowMillis()
        val wait = maxOf(blockedUntil - now, lastCallAt + minSpacingMs - now)
        if (wait > 0) delay(wait)
        lastCallAt = time.nowMillis()
    }

    private suspend fun <T> call(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            waitForTurn()
            try {
                return block()
            } catch (e: TelegramException.FloodWait) {
                attempt++
                blockedUntil = maxOf(blockedUntil, time.nowMillis() + e.seconds * 1000L + 500L)
                if (attempt >= maxAttempts) throw e
            }
        }
    }

    override suspend fun start(apiId: Int, apiHash: String, databaseKey: String) = call { delegate.start(apiId, apiHash, databaseKey) }
    override suspend fun submitPhone(phone: String) = call { delegate.submitPhone(phone) }
    override suspend fun submitCode(code: String) = call { delegate.submitCode(code) }
    override suspend fun submitPassword(password: String) = call { delegate.submitPassword(password) }
    override suspend fun logOut() = call { delegate.logOut() }
    override suspend fun listChats(limit: Int): List<ChatInfo> = call { delegate.listChats(limit) }
    override suspend fun createForumTopic(chatId: Long, title: String): Long = call { delegate.createForumTopic(chatId, title) }
    override suspend fun sendText(chatId: Long, topicId: Long, text: String): SentMessage = call { delegate.sendText(chatId, topicId, text) }
    override suspend fun editText(chatId: Long, messageId: Long, text: String) = call { delegate.editText(chatId, messageId, text) }
    override suspend fun uploadVideo(request: VideoUpload, onProgress: (Long, Long) -> Unit): SentMessage =
        call { delegate.uploadVideo(request, onProgress) }
    override suspend fun uploadDocument(chatId: Long, topicId: Long, path: String, caption: String, onProgress: (Long, Long) -> Unit): SentMessage =
        call { delegate.uploadDocument(chatId, topicId, path, caption, onProgress) }
    override suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, toTopicId: Long): SentMessage =
        call { delegate.copyMessage(fromChatId, messageId, toChatId, toTopicId) }
    override suspend fun messageExists(chatId: Long, messageId: Long): Boolean = call { delegate.messageExists(chatId, messageId) }
    override suspend fun findByToken(chatId: Long, topicId: Long, token: String): SentMessage? = call { delegate.findByToken(chatId, topicId, token) }
    override suspend fun listDocuments(chatId: Long, topicId: Long, limit: Int): List<RemoteDocument> = call { delegate.listDocuments(chatId, topicId, limit) }
    override suspend fun searchDocuments(chatId: Long, query: String, limit: Int): List<RemoteDocument> = call { delegate.searchDocuments(chatId, query, limit) }
    override suspend fun listForumTopics(chatId: Long): List<ForumTopic> = call { delegate.listForumTopics(chatId) }
    override suspend fun downloadMessageFile(chatId: Long, messageId: Long, onProgress: (Long, Long) -> Unit): String =
        call { delegate.downloadMessageFile(chatId, messageId, onProgress) }
    override suspend fun messageEditOrSendDate(chatId: Long, messageId: Long): Long? = call { delegate.messageEditOrSendDate(chatId, messageId) }
}
