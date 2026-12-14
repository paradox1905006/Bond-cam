package com.dparadox.bondcam.core.model

import kotlinx.coroutines.flow.StateFlow

/** Where the Telegram user client is in its login lifecycle. */
sealed interface AuthState {
    /** TDLib native library or classes are not bundled in this build. */
    data object NotInstalled : AuthState
    data object Idle : AuthState
    /** The client is starting and reading the saved login from its database. Not a logout. */
    data object Connecting : AuthState
    data object WaitPhone : AuthState
    data object WaitCode : AuthState
    data object WaitPassword : AuthState
    data object Ready : AuthState
    data object LoggingOut : AuthState
    data class Failed(val message: String) : AuthState
}

data class ChatInfo(
    val id: Long,
    val title: String,
    val isForum: Boolean,
    val isSupergroup: Boolean,
    val canPost: Boolean,
)

data class SentMessage(
    val chatId: Long,
    val topicId: Long,
    val messageId: Long,
    val remoteFileId: String?,
    val dateSeconds: Long,
)

data class ForumTopic(val id: Long, val name: String)

data class RemoteDocument(
    val message: SentMessage,
    val fileName: String,
    val sizeBytes: Long,
)

data class VideoUpload(
    val chatId: Long,
    val topicId: Long,
    val path: String,
    val caption: String,
    val durationSeconds: Int,
    val width: Int,
    val height: Int,
    val thumbnailPath: String?,
    val supportsStreaming: Boolean = true,
    val asDocument: Boolean = false,
)

/** Typed failures so callers can react without parsing strings. */
sealed class TelegramException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class FloodWait(val seconds: Int) : TelegramException("Telegram asked to wait $seconds s")
    class NotLoggedIn(message: String = "Telegram is not logged in") : TelegramException(message)
    class TopicMissing(message: String) : TelegramException(message)
    class NotFound(message: String) : TelegramException(message)
    class Permission(message: String) : TelegramException(message)
    class Network(message: String, cause: Throwable? = null) : TelegramException(message, cause)
    class Unavailable(message: String) : TelegramException(message)
    class Other(val code: Int, message: String) : TelegramException("[$code] $message")
}

/**
 * The only surface the app uses to talk to Telegram (spec rule 23). Everything is a user-client
 * operation. Bot API support is not implemented: the user client does every job itself, which the
 * spec allows when no bot is configured.
 */
interface TelegramGateway {
    val authState: StateFlow<AuthState>

    /** Largest file the logged-in account can upload, in bytes. Conservative estimate. */
    val uploadLimitBytes: StateFlow<Long>

    /**
     * Why Telegram ended the saved login (revoked from another device, account deactivated, ...), or null.
     * Set only when the end was not requested from inside the app; cleared on the next successful login.
     */
    val sessionLoss: StateFlow<String?> get() = kotlinx.coroutines.flow.MutableStateFlow(null)

    suspend fun start(apiId: Int, apiHash: String, databaseKey: String)

    /** Closes the client and deletes TDLib's local data (the saved login). For recovering from a database that cannot be opened. */
    suspend fun wipeLocalSession() {}
    suspend fun submitPhone(phone: String)
    suspend fun submitCode(code: String)
    suspend fun submitPassword(password: String)
    suspend fun logOut()

    suspend fun listChats(limit: Int = 100): List<ChatInfo>
    suspend fun createForumTopic(chatId: Long, title: String): Long

    suspend fun sendText(chatId: Long, topicId: Long, text: String): SentMessage
    suspend fun editText(chatId: Long, messageId: Long, text: String)

    suspend fun uploadVideo(request: VideoUpload, onProgress: (done: Long, total: Long) -> Unit): SentMessage
    suspend fun uploadDocument(
        chatId: Long,
        topicId: Long,
        path: String,
        caption: String,
        onProgress: (done: Long, total: Long) -> Unit,
    ): SentMessage

    /** Server-side copy; nothing is re-uploaded. */
    suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, toTopicId: Long): SentMessage
    suspend fun messageExists(chatId: Long, messageId: Long): Boolean

    /** Recent search for a token in message captions or text, used for idempotency and status lookup. */
    suspend fun findByToken(chatId: Long, topicId: Long, token: String): SentMessage?
    suspend fun listDocuments(chatId: Long, topicId: Long, limit: Int): List<RemoteDocument>
    /** Documents whose caption or file name matches [query], newest first, anywhere in the chat (all topics). */
    suspend fun searchDocuments(chatId: Long, query: String, limit: Int): List<RemoteDocument> = listDocuments(chatId, 0, limit)

    /** Existing forum topics of a chat (the General topic excluded). Empty when the TDLib build cannot list them. */
    suspend fun listForumTopics(chatId: Long): List<ForumTopic> = emptyList()
    suspend fun downloadMessageFile(chatId: Long, messageId: Long, onProgress: (done: Long, total: Long) -> Unit): String
    suspend fun messageEditOrSendDate(chatId: Long, messageId: Long): Long?

    /**
     * Opens the video of a message for reading in pieces, so it can be played while it is still in Telegram.
     * Nothing is downloaded yet; [readStream] fetches only the bytes asked for.
     */
    suspend fun openStream(chatId: Long, messageId: Long): RemoteStream =
        throw TelegramException.Unavailable("Streaming is not available in this build")

    /**
     * Video messages of a chat, newest first, optionally only those whose text matches [query] (a camera hashtag such as
     * "#frontgate"; an empty query lists every video). At most [limit] results. Nothing is downloaded.
     */
    suspend fun searchVideos(chatId: Long, query: String, limit: Int): List<RemoteVideo> =
        throw TelegramException.Unavailable("Searching Telegram is not available in this build")

    /** Up to [count] bytes of an opened stream starting at [offset]. Fewer only at the end of the file. */
    suspend fun readStream(fileHandle: Int, offset: Long, count: Int): ByteArray =
        throw TelegramException.Unavailable("Streaming is not available in this build")
}

/** A video message found in a chat: enough to list it and to stream it, nothing is downloaded. */
data class RemoteVideo(
    val message: SentMessage,
    val caption: String,
    val sizeBytes: Long,
    val durationSeconds: Int,
)

/** A Telegram video that can be read in pieces. [fileHandle] is valid for this Telegram session only. */
data class RemoteStream(val fileHandle: Int, val sizeBytes: Long, val mimeType: String)
