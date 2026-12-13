package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.ChatInfo
import com.dparadox.bondcam.core.model.RemoteDocument
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.VideoUpload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Used when the TDLib native library is not bundled. Every call fails with a clear, typed error. */
class UnavailableGateway : TelegramGateway {
    override val authState: StateFlow<AuthState> = MutableStateFlow(AuthState.NotInstalled)
    override val uploadLimitBytes: StateFlow<Long> = MutableStateFlow(0L)

    private fun unavailable(): Nothing =
        throw TelegramException.Unavailable("TDLib is not installed in this build. See docs/BUILD_AND_SETUP.md.")

    override suspend fun start(apiId: Int, apiHash: String, databaseKey: String) = unavailable()
    override suspend fun submitPhone(phone: String) = unavailable()
    override suspend fun submitCode(code: String) = unavailable()
    override suspend fun submitPassword(password: String) = unavailable()
    override suspend fun logOut() = unavailable()
    override suspend fun listChats(limit: Int): List<ChatInfo> = unavailable()
    override suspend fun createForumTopic(chatId: Long, title: String): Long = unavailable()
    override suspend fun sendText(chatId: Long, topicId: Long, text: String): SentMessage = unavailable()
    override suspend fun editText(chatId: Long, messageId: Long, text: String) = unavailable()
    override suspend fun uploadVideo(request: VideoUpload, onProgress: (Long, Long) -> Unit): SentMessage = unavailable()
    override suspend fun uploadDocument(chatId: Long, topicId: Long, path: String, caption: String, onProgress: (Long, Long) -> Unit): SentMessage = unavailable()
    override suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, toTopicId: Long): SentMessage = unavailable()
    override suspend fun messageExists(chatId: Long, messageId: Long): Boolean = unavailable()
    override suspend fun findByToken(chatId: Long, topicId: Long, token: String): SentMessage? = unavailable()
    override suspend fun listDocuments(chatId: Long, topicId: Long, limit: Int): List<RemoteDocument> = unavailable()
    override suspend fun downloadMessageFile(chatId: Long, messageId: Long, onProgress: (Long, Long) -> Unit): String = unavailable()
    override suspend fun messageEditOrSendDate(chatId: Long, messageId: Long): Long? = unavailable()
}
