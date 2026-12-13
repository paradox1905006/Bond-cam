package com.dparadox.bondcam.core.testing

import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.ChatInfo
import com.dparadox.bondcam.core.model.RemoteDocument
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.VideoUpload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** In-memory gateway for tests. Queue failures with [failNext] to simulate FloodWait, outages, etc. */
class FakeTelegramGateway : TelegramGateway {
    override val authState = MutableStateFlow<AuthState>(AuthState.Ready)
    override val uploadLimitBytes: StateFlow<Long> = MutableStateFlow(1_900L * 1024 * 1024)

    val failures = ArrayDeque<TelegramException>()
    val calls = mutableListOf<String>()
    val messages = mutableMapOf<Pair<Long, Long>, SentMessage>()
    val captions = mutableMapOf<Pair<Long, Long>, String>()
    var chats: List<ChatInfo> = emptyList()
    private var nextMessageId = 1000L
    private var nextTopicId = 10L

    fun failNext(e: TelegramException) { failures.addLast(e) }

    private fun enter(name: String) {
        calls += name
        failures.removeFirstOrNull()?.let { throw it }
    }

    private fun store(chatId: Long, topicId: Long, caption: String): SentMessage {
        val m = SentMessage(chatId, topicId, nextMessageId++, "remote-${nextMessageId}", 1_700_000_000L)
        messages[chatId to m.messageId] = m
        captions[chatId to m.messageId] = caption
        return m
    }

    override suspend fun start(apiId: Int, apiHash: String, databaseKey: String) { enter("start") }
    override suspend fun submitPhone(phone: String) { enter("submitPhone") }
    override suspend fun submitCode(code: String) { enter("submitCode") }
    override suspend fun submitPassword(password: String) { enter("submitPassword") }
    override suspend fun logOut() { enter("logOut") }
    override suspend fun listChats(limit: Int): List<ChatInfo> { enter("listChats"); return chats }
    override suspend fun createForumTopic(chatId: Long, title: String): Long { enter("createForumTopic"); return nextTopicId++ }
    override suspend fun sendText(chatId: Long, topicId: Long, text: String): SentMessage { enter("sendText"); return store(chatId, topicId, text) }
    override suspend fun editText(chatId: Long, messageId: Long, text: String) { enter("editText"); captions[chatId to messageId] = text }

    override suspend fun uploadVideo(request: VideoUpload, onProgress: (Long, Long) -> Unit): SentMessage {
        enter("uploadVideo")
        onProgress(1, 1)
        return store(request.chatId, request.topicId, request.caption)
    }

    override suspend fun uploadDocument(chatId: Long, topicId: Long, path: String, caption: String, onProgress: (Long, Long) -> Unit): SentMessage {
        enter("uploadDocument")
        return store(chatId, topicId, caption)
    }

    override suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, toTopicId: Long): SentMessage {
        enter("copyMessage")
        return store(toChatId, toTopicId, captions[fromChatId to messageId].orEmpty())
    }

    override suspend fun messageExists(chatId: Long, messageId: Long): Boolean { enter("messageExists"); return (chatId to messageId) in messages }

    override suspend fun findByToken(chatId: Long, topicId: Long, token: String): SentMessage? {
        enter("findByToken")
        return messages.entries.firstOrNull { (k, _) -> k.first == chatId && captions[k]?.contains(token) == true }?.value
    }

    override suspend fun listDocuments(chatId: Long, topicId: Long, limit: Int): List<RemoteDocument> { enter("listDocuments"); return emptyList() }
    override suspend fun downloadMessageFile(chatId: Long, messageId: Long, onProgress: (Long, Long) -> Unit): String { enter("download"); return "/tmp/fake" }
    override suspend fun messageEditOrSendDate(chatId: Long, messageId: Long): Long? { enter("editDate"); return messages[chatId to messageId]?.dateSeconds }
}
