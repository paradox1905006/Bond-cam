package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.describe
import android.content.Context
import android.os.Build
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.ChatInfo
import com.dparadox.bondcam.core.model.ForumTopic
import com.dparadox.bondcam.core.model.RemoteDocument
import com.dparadox.bondcam.core.model.RemoteStream
import com.dparadox.bondcam.core.model.RemoteVideo
import com.dparadox.bondcam.core.model.SentMessage
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.VideoUpload
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * Reflective bridge to TDLib speaking its JSON interface. Uses org.drinkless.tdlib.JsonClient when the TDLib build
 * has it, otherwise the standard Client/TdApi through a JSON adapter (see TdTransport.kt).
 *
 * Why reflection and JSON: the TDLib Java classes (TdApi) change constructors between releases, and
 * the library is supplied by the user as an AAR. Talking JSON through four static methods keeps this
 * file compiling against any TDLib build and degrades to [UnavailableGateway] when it is absent.
 *
 * Status: partially implemented. Written against the public TDLib method names without being run
 * against a live account here. Verify login, topic creation, upload, copy and download on your own
 * TDLib build; see docs/TELEGRAM_RISKS.md for the checklist. Fields that changed between TDLib
 * versions (forum topic ids) are sent in both old and new forms.
 */
class TdlibGateway(private val context: Context) : TelegramGateway {

    companion object {
        private const val REQUEST_TIMEOUT_MS = 60_000L
        private const val TRANSFER_TIMEOUT_MS = 6L * 60 * 60 * 1000
        private const val STANDARD_LIMIT = 1_900L * 1024 * 1024
        private const val PREMIUM_LIMIT = 3_900L * 1024 * 1024

        /** True when a TDLib build with JsonClient or the standard Client/TdApi is on the classpath. */
        fun isAvailable(): Boolean = TdTransports.isAvailable()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _auth = MutableStateFlow<AuthState>(AuthState.Idle)
    override val authState: StateFlow<AuthState> = _auth
    private val _loss = MutableStateFlow<String?>(null)
    override val sessionLoss: StateFlow<String?> = _loss
    private val _limit = MutableStateFlow(STANDARD_LIMIT)
    override val uploadLimitBytes: StateFlow<Long> = _limit

    @Volatile private var bridge: TdJsonTransport? = null
    /** Bumped whenever the TDLib client is dropped, so the old receive loop ends and a new client can start. */
    @Volatile private var generation = 0
    private var clientId = 0
    private var receiver: Job? = null
    private val extraCounter = AtomicLong()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val progress = ConcurrentHashMap<Int, (Long, Long) -> Unit>()

    private val sendLock = Any()
    private val sendWaiters = HashMap<Long, CompletableDeferred<JSONObject>>()
    private val sendOutcomes = HashMap<Long, Result<JSONObject>>()

    /** One start at a time: two TDLib clients on the same database fight for its lock and one closes the other. */
    private val startLock = Mutex()
    @Volatile private var logoutRequested = false
    @Volatile private var lastAuthError: String? = null

    private val baseDir get() = File(context.noBackupFilesDir, "tdlib")
    /** Written when a login is complete, removed when the login legitimately ends. Lets us notice a saved login that vanished. */
    private val marker get() = File(baseDir, "logged_in.marker")

    @Volatile private var params: Triple<Int, String, String>? = null
    @Volatile private var waitingForParams = false

    // ---------------------------------------------------------------- lifecycle

    override suspend fun start(apiId: Int, apiHash: String, databaseKey: String) = startLock.withLock {
        params = Triple(apiId, apiHash, databaseKey)
        if (bridge == null) {
            val b = try {
                TdTransports.open()
            } catch (e: Throwable) {
                _auth.value = AuthState.NotInstalled
                throw TelegramException.Unavailable("TDLib could not be loaded: ${e.javaClass.simpleName}")
            }
            _auth.value = AuthState.Connecting
            logoutRequested = false
            b.execute("""{"@type":"setLogVerbosityLevel","new_verbosity_level":1}""")
            val id = b.newClient()
            clientId = id
            bridge = b
            val gen = generation
            receiver = scope.launch { receiveLoop(b, gen) }
            b.send(id, """{"@type":"getOption","name":"version"}""")
        }
        if (waitingForParams) sendParameters()
    }

    override suspend fun wipeLocalSession() = startLock.withLock {
        val b = bridge
        if (b != null) {
            runCatching { b.send(clientId, "{\"@type\":\"close\"}") }
            withTimeoutOrNull(8_000) { while (bridge != null) delay(100) }
            if (bridge != null) resetClient()
        }
        runCatching { baseDir.deleteRecursively() }
        logoutRequested = false
        _loss.value = null
        _auth.value = AuthState.Idle
    }

    private fun receiveLoop(b: TdJsonTransport, gen: Int) {
        while (scope.isActive && gen == generation) {
            val line = try { b.receive(1.0) } catch (e: Throwable) { Timber.w("TDLib receive failed: %s", e.describe()); null }
            if (line.isNullOrEmpty()) continue
            try {
                dispatch(JSONObject(line))
            } catch (e: Exception) {
                Timber.w("TDLib update could not be handled: %s", e.describe())
            }
        }
    }

    private fun dispatch(obj: JSONObject) {
        // Updates of a client that is no longer the current one must not reset the current one.
        val from = obj.optInt("@client_id", 0)
        if (from != 0 && clientId != 0 && from != clientId) return
        val extra = obj.optString("@extra", "")
        if (extra.isNotEmpty()) {
            pending.remove(extra)?.complete(obj)
            return
        }
        when (obj.optString("@type")) {
            "updateAuthorizationState" -> handleAuth(obj.getJSONObject("authorization_state"))
            "updateOption" -> if (obj.optString("name") == "is_premium") {
                val premium = obj.optJSONObject("value")?.optBoolean("value") ?: false
                _limit.value = if (premium) PREMIUM_LIMIT else STANDARD_LIMIT
            }
            "updateFile" -> {
                val file = obj.getJSONObject("file")
                val cb = progress[file.optInt("id")] ?: return
                val size = maxOf(file.optLong("size"), file.optLong("expected_size"))
                val uploaded = file.optJSONObject("remote")?.optLong("uploaded_size") ?: 0L
                val downloaded = file.optJSONObject("local")?.optLong("downloaded_size") ?: 0L
                cb(maxOf(uploaded, downloaded), size)
            }
            "updateMessageSendSucceeded" ->
                completeSend(obj.getLong("old_message_id"), Result.success(obj.getJSONObject("message")))
            "updateMessageSendFailed" -> {
                val err = obj.optJSONObject("error")
                completeSend(
                    obj.getLong("old_message_id"),
                    Result.failure(mapError(err?.optInt("code") ?: 0, err?.optString("message").orEmpty())),
                )
            }
        }
    }

    private fun handleAuth(state: JSONObject) {
        when (val type = state.optString("@type")) {
            "authorizationStateWaitTdlibParameters" -> { waitingForParams = true; sendParameters() }
            "authorizationStateWaitEncryptionKey" -> params?.let { p ->
                scope.launch { runCatching { request("checkDatabaseEncryptionKey") { put("encryption_key", p.third) } } }
            }
            "authorizationStateWaitPhoneNumber" -> {
                _auth.value = AuthState.WaitPhone
                if (marker.exists() && !logoutRequested) {
                    // This phone was logged in before and nobody logged it out, yet TDLib has no login. Say why we think so.
                    val files = File(baseDir, "db").list()?.size ?: 0
                    runCatching { marker.delete() }
                    _loss.value = "The saved login was not found at start although this phone was logged in before " +
                        "(local Telegram data: $files files). The data was probably cleared or could not be opened with its key."
                    Timber.w("saved telegram login missing at start, db files=%d", files)
                }
            }
            "authorizationStateWaitCode" -> _auth.value = AuthState.WaitCode
            "authorizationStateWaitPassword" -> _auth.value = AuthState.WaitPassword
            "authorizationStateReady" -> {
                _auth.value = AuthState.Ready
                runCatching { baseDir.mkdirs(); marker.writeText("1") }
                _loss.value = null
                lastAuthError = null
                scope.launch { runCatching { refreshPremium() } }
            }
            "authorizationStateLoggingOut" -> {
                _auth.value = AuthState.LoggingOut
                runCatching { marker.delete() }
                if (!logoutRequested) {
                    // Nobody asked for this inside the app: Telegram (or TDLib) ended the saved login.
                    val why = lastAuthError?.let { "Telegram ended the saved login ($it)." }
                        ?: "Telegram ended the saved login."
                    _loss.value = why
                    Timber.w("telegram session ended by server: %s", lastAuthError ?: "no reason given")
                }
            }
            "authorizationStateClosing" -> if (_auth.value != AuthState.LoggingOut) _auth.value = AuthState.Idle
            // The client is finished (logout, or TDLib closed it). Drop it so the next start() builds a fresh
            // one; otherwise the app would stay "not logged in" until the process is restarted.
            "authorizationStateClosed" -> {
                _auth.value = AuthState.Idle
                resetClient()
            }
            else -> _auth.value = AuthState.Failed("Unsupported Telegram login step: $type")
        }
    }

    private fun resetClient() {
        generation++
        bridge = null
        receiver = null
        clientId = 0
        waitingForParams = false
        val closed = JSONObject().put("@type", "error").put("code", 500).put("message", "Telegram connection closed")
        pending.values.forEach { it.complete(closed) }
        pending.clear()
    }

    private fun sendParameters() {
        val p = params ?: return
        waitingForParams = false
        scope.launch {
            try {
                val base = File(context.noBackupFilesDir, "tdlib")
                val db = File(base, "db").apply { mkdirs() }
                val files = File(base, "files").apply { mkdirs() }
                request("setTdlibParameters") {
                    put("use_test_dc", false)
                    put("database_directory", db.path)
                    put("files_directory", files.path)
                    put("database_encryption_key", p.third)
                    put("use_file_database", true)
                    put("use_chat_info_database", true)
                    put("use_message_database", true)
                    put("use_secret_chats", false)
                    put("api_id", p.first)
                    put("api_hash", p.second)
                    put("system_language_code", "en")
                    put("device_model", Build.MODEL)
                    put("system_version", Build.VERSION.RELEASE)
                    put("application_version", "0.1.0")
                }
            } catch (e: TelegramException) {
                val why = e.message ?: "TDLib rejected the parameters"
                _auth.value = AuthState.Failed(why)
                // Most often "wrong database encryption key": the saved login exists but cannot be opened.
                if (marker.exists()) _loss.value = "The saved login could not be opened: $why"
                Timber.w("setTdlibParameters failed: %s", e.describe())
            }
        }
    }

    private suspend fun refreshPremium() {
        val r = request("getOption") { put("name", "is_premium") }
        _limit.value = if (r.optBoolean("value")) PREMIUM_LIMIT else STANDARD_LIMIT
    }

    // ---------------------------------------------------------------- login

    override suspend fun submitPhone(phone: String) {
        request("setAuthenticationPhoneNumber") { put("phone_number", phone) }
    }

    override suspend fun submitCode(code: String) {
        request("checkAuthenticationCode") { put("code", code) }
    }

    override suspend fun submitPassword(password: String) {
        request("checkAuthenticationPassword") { put("password", password) }
    }

    override suspend fun logOut() {
        logoutRequested = true
        request("logOut")
    }

    // ---------------------------------------------------------------- chats and topics

    override suspend fun listChats(limit: Int): List<ChatInfo> {
        val list = JSONObject().put("@type", "chatListMain")
        runCatching { request("loadChats") { put("chat_list", list); put("limit", limit) } }
        val ids = request("getChats") { put("chat_list", list); put("limit", limit) }.optJSONArray("chat_ids") ?: JSONArray()
        val out = mutableListOf<ChatInfo>()
        for (i in 0 until ids.length()) {
            val chat = runCatching { request("getChat") { put("chat_id", ids.getLong(i)) } }.getOrNull() ?: continue
            val type = chat.optJSONObject("type") ?: continue
            when (type.optString("@type")) {
                "chatTypeSupergroup" -> {
                    if (type.optBoolean("is_channel")) continue
                    val sg = runCatching { request("getSupergroup") { put("supergroup_id", type.getLong("supergroup_id")) } }
                        .getOrNull() ?: continue
                    val status = sg.optJSONObject("status")?.optString("@type").orEmpty()
                    out += ChatInfo(
                        id = chat.getLong("id"),
                        title = chat.optString("title"),
                        isForum = sg.optBoolean("is_forum"),
                        isSupergroup = true,
                        canPost = status == "chatMemberStatusCreator" || status == "chatMemberStatusAdministrator" ||
                            status == "chatMemberStatusMember",
                    )
                }
                "chatTypeBasicGroup" -> out += ChatInfo(chat.getLong("id"), chat.optString("title"), false, false, true)
            }
        }
        return out
    }

    override suspend fun createForumTopic(chatId: Long, title: String): Long {
        val r = request("createForumTopic") {
            put("chat_id", chatId)
            put("name", title)
            put("icon", JSONObject().put("@type", "forumTopicIcon").put("color", 7322096))
        }
        val info = r.optJSONObject("info") ?: r
        val id = info.optLong("message_thread_id", 0L).takeIf { it != 0L } ?: info.optLong("forum_topic_id", 0L)
        if (id == 0L) throw TelegramException.Other(0, "Telegram did not return a topic id")
        return id
    }

    // ---------------------------------------------------------------- messages

    private fun JSONObject.topic(topicId: Long) {
        if (topicId == 0L) return
        put("message_thread_id", topicId) // older TDLib
        put("topic_id", JSONObject().put("@type", "messageTopicForum").put("forum_topic_id", topicId)) // newer TDLib
    }

    private fun formatted(text: String) = JSONObject().put("@type", "formattedText").put("text", text)

    private fun textContent(text: String) = JSONObject()
        .put("@type", "inputMessageText")
        .put("text", formatted(text))
        .put("link_preview_options", JSONObject().put("@type", "linkPreviewOptions").put("is_disabled", true))

    override suspend fun sendText(chatId: Long, topicId: Long, text: String): SentMessage =
        sendAndAwait(chatId, topicId, textContent(text), null)

    override suspend fun editText(chatId: Long, messageId: Long, text: String) {
        request("editMessageText") {
            put("chat_id", chatId)
            put("message_id", messageId)
            put("input_message_content", textContent(text))
        }
    }

    override suspend fun uploadVideo(request: VideoUpload, onProgress: (Long, Long) -> Unit): SentMessage {
        if (request.asDocument) return uploadDocument(request.chatId, request.topicId, request.path, request.caption, onProgress)
        val content = JSONObject()
            .put("@type", "inputMessageVideo")
            .put("video", JSONObject().put("@type", "inputFileLocal").put("path", request.path))
            .put("duration", request.durationSeconds)
            .put("width", request.width)
            .put("height", request.height)
            .put("supports_streaming", request.supportsStreaming)
            .put("caption", formatted(request.caption))
        request.thumbnailPath?.let { thumb ->
            content.put(
                "thumbnail",
                JSONObject().put("@type", "inputThumbnail")
                    .put("thumbnail", JSONObject().put("@type", "inputFileLocal").put("path", thumb))
                    .put("width", request.width.coerceAtMost(320))
                    .put("height", request.height.coerceAtMost(320)),
            )
        }
        return sendAndAwait(request.chatId, request.topicId, content, onProgress)
    }

    override suspend fun uploadDocument(
        chatId: Long,
        topicId: Long,
        path: String,
        caption: String,
        onProgress: (Long, Long) -> Unit,
    ): SentMessage {
        val content = JSONObject()
            .put("@type", "inputMessageDocument")
            .put("document", JSONObject().put("@type", "inputFileLocal").put("path", path))
            .put("caption", formatted(caption))
        return sendAndAwait(chatId, topicId, content, onProgress)
    }

    override suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, toTopicId: Long): SentMessage {
        val r = request("forwardMessages") {
            put("chat_id", toChatId)
            topic(toTopicId)
            put("from_chat_id", fromChatId)
            put("message_ids", JSONArray().put(messageId))
            put("send_copy", true)
            put("remove_caption", false)
        }
        val first = r.optJSONArray("messages")?.optJSONObject(0)
            ?: throw TelegramException.Other(0, "Telegram returned no copied message")
        val done = awaitSend(first.getLong("id"))
        return toSent(done, toTopicId)
    }

    override suspend fun messageExists(chatId: Long, messageId: Long): Boolean = try {
        request("getMessage") { put("chat_id", chatId); put("message_id", messageId) }
        true
    } catch (e: TelegramException.NotFound) {
        false
    }

    override suspend fun findByToken(chatId: Long, topicId: Long, token: String): SentMessage? {
        val r = request("searchChatMessages") {
            put("chat_id", chatId)
            topic(topicId)
            put("query", token)
            put("from_message_id", 0)
            put("offset", 0)
            put("limit", 10)
        }
        val arr = r.optJSONArray("messages") ?: return null
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            if (contentText(m).contains(token)) return toSent(m, topicId)
        }
        return null
    }

    override suspend fun listDocuments(chatId: Long, topicId: Long, limit: Int): List<RemoteDocument> =
        searchDocs(chatId, topicId, "", limit)

    override suspend fun searchDocuments(chatId: Long, query: String, limit: Int): List<RemoteDocument> =
        searchDocs(chatId, 0L, query, limit)

    private suspend fun searchDocs(chatId: Long, topicId: Long, query: String, limit: Int): List<RemoteDocument> {
        val r = request("searchChatMessages") {
            put("chat_id", chatId)
            topic(topicId)
            put("query", query)
            put("from_message_id", 0)
            put("offset", 0)
            put("limit", limit)
            put("filter", JSONObject().put("@type", "searchMessagesFilterDocument"))
        }
        val arr = r.optJSONArray("messages") ?: return emptyList()
        val out = mutableListOf<RemoteDocument>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val doc = m.optJSONObject("content")?.optJSONObject("document") ?: continue
            out += RemoteDocument(
                message = toSent(m, topicId),
                fileName = doc.optString("file_name"),
                sizeBytes = doc.optJSONObject("document")?.optLong("size") ?: 0L,
            )
        }
        return out
    }

    /** Written against the TDLib 1.8.x method; both the old and the new offset field names are sent. Unverified on a live account. */
    override suspend fun listForumTopics(chatId: Long): List<ForumTopic> {
        val out = mutableListOf<ForumTopic>()
        var offsetDate = 0L
        var offsetMessage = 0L
        var offsetTopic = 0L
        repeat(5) {
            val r = request("getForumTopics") {
                put("chat_id", chatId)
                put("query", "")
                put("offset_date", offsetDate)
                put("offset_message_id", offsetMessage)
                put("offset_message_thread_id", offsetTopic)
                put("offset_forum_topic_id", offsetTopic)
                put("limit", 100)
            }
            val arr = r.optJSONArray("topics") ?: return out
            for (i in 0 until arr.length()) {
                val info = arr.optJSONObject(i)?.optJSONObject("info") ?: continue
                if (info.optBoolean("is_general")) continue
                val id = info.optLong("forum_topic_id", 0L).takeIf { it != 0L } ?: info.optLong("message_thread_id", 0L)
                val name = info.optString("name")
                if (id != 0L && name.isNotEmpty()) out += ForumTopic(id, name)
            }
            if (arr.length() == 0) return out
            offsetDate = r.optLong("next_offset_date")
            offsetMessage = r.optLong("next_offset_message_id")
            offsetTopic = r.optLong("next_offset_forum_topic_id", 0L).takeIf { it != 0L } ?: r.optLong("next_offset_message_thread_id")
            if (offsetDate == 0L && offsetMessage == 0L && offsetTopic == 0L) return out
        }
        return out
    }

    override suspend fun downloadMessageFile(chatId: Long, messageId: Long, onProgress: (Long, Long) -> Unit): String {
        val msg = request("getMessage") { put("chat_id", chatId); put("message_id", messageId) }
        val fileId = fileOf(msg)?.optInt("id", 0) ?: 0
        if (fileId == 0) throw TelegramException.NotFound("Message has no downloadable file")
        progress[fileId] = onProgress
        try {
            val file = request("downloadFile", TRANSFER_TIMEOUT_MS) {
                put("file_id", fileId)
                put("priority", 16)
                put("offset", 0)
                put("limit", 0)
                put("synchronous", true)
            }
            val local = file.optJSONObject("local")
            val path = local?.optString("path").orEmpty()
            if (path.isEmpty() || local?.optBoolean("is_downloading_completed") != true) {
                throw TelegramException.Network("Download did not complete")
            }
            return path
        } finally {
            progress.remove(fileId)
        }
    }

    override suspend fun openStream(chatId: Long, messageId: Long): RemoteStream {
        val msg = request("getMessage") { put("chat_id", chatId); put("message_id", messageId) }
        val file = fileOf(msg) ?: throw TelegramException.NotFound("Message has no video")
        val handle = file.optInt("id", 0)
        val size = file.optLong("size", 0L).takeIf { it > 0 } ?: file.optLong("expected_size", 0L)
        if (handle == 0 || size <= 0) throw TelegramException.NotFound("The video size is not known yet")
        val content = msg.optJSONObject("content")
        val mime = content?.optJSONObject("video")?.optString("mime_type")?.takeIf { it.isNotEmpty() }
            ?: content?.optJSONObject("document")?.optString("mime_type")?.takeIf { it.isNotEmpty() }
            ?: "video/mp4"
        return RemoteStream(handle, size, mime)
    }

    override suspend fun searchVideos(chatId: Long, query: String, limit: Int): List<RemoteVideo> {
        val out = mutableListOf<RemoteVideo>()
        var from = 0L
        while (out.size < limit) {
            val r = request("searchChatMessages") {
                put("chat_id", chatId)
                put("query", query)
                put("from_message_id", from)
                put("offset", 0)
                put("limit", minOf(100, limit - out.size))
                put("filter", JSONObject().put("@type", "searchMessagesFilterVideo"))
            }
            val arr = r.optJSONArray("messages") ?: break
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val video = m.optJSONObject("content")?.optJSONObject("video") ?: continue
                out += RemoteVideo(
                    message = toSent(m, 0L),
                    caption = contentText(m),
                    sizeBytes = video.optJSONObject("video")?.optLong("size") ?: 0L,
                    durationSeconds = video.optInt("duration"),
                )
            }
            val next = r.optLong("next_from_message_id", 0L)
            if (next == 0L) break
            from = next
        }
        return out
    }

    override suspend fun readStream(fileHandle: Int, offset: Long, count: Int): ByteArray {
        // Ask TDLib for exactly this range (it waits until the range is in its cache), then read it back.
        request("downloadFile", TRANSFER_TIMEOUT_MS) {
            put("file_id", fileHandle)
            put("priority", 32)
            put("offset", offset)
            put("limit", count.toLong())
            put("synchronous", true)
        }
        val part = request("readFilePart", TRANSFER_TIMEOUT_MS) {
            put("file_id", fileHandle)
            put("offset", offset)
            put("count", count)
        }
        val data = part.optString("data")
        return if (data.isEmpty()) ByteArray(0) else java.util.Base64.getDecoder().decode(data)
    }

    override suspend fun messageEditOrSendDate(chatId: Long, messageId: Long): Long? {
        val m = request("getMessage") { put("chat_id", chatId); put("message_id", messageId) }
        return maxOf(m.optLong("edit_date"), m.optLong("date")).takeIf { it > 0 }
    }

    // ---------------------------------------------------------------- send plumbing

    private suspend fun sendAndAwait(
        chatId: Long,
        topicId: Long,
        content: JSONObject,
        onProgress: ((Long, Long) -> Unit)?,
    ): SentMessage {
        val temp = request("sendMessage") {
            put("chat_id", chatId)
            topic(topicId)
            put("input_message_content", content)
        }
        val tempId = temp.getLong("id")
        val fileId = fileOf(temp)?.optInt("id", 0) ?: 0
        if (onProgress != null && fileId != 0) progress[fileId] = onProgress
        try {
            return toSent(awaitSend(tempId), topicId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Best effort: stop the pending send so the file is not uploaded after the job was cancelled.
            runCatching {
                bridge?.send(
                    clientId,
                    JSONObject().put("@type", "deleteMessages").put("chat_id", chatId)
                        .put("message_ids", JSONArray().put(tempId)).put("revoke", true).toString(),
                )
            }
            throw e
        } finally {
            if (fileId != 0) progress.remove(fileId)
        }
    }

    private suspend fun awaitSend(tempId: Long): JSONObject {
        val deferred = CompletableDeferred<JSONObject>()
        synchronized(sendLock) {
            val early = sendOutcomes.remove(tempId)
            if (early != null) return early.getOrThrow()
            sendWaiters[tempId] = deferred
        }
        return try {
            withTimeout(TRANSFER_TIMEOUT_MS) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            synchronized(sendLock) { sendWaiters.remove(tempId) }
            throw TelegramException.Network("Telegram upload timed out")
        }
    }

    private fun completeSend(oldId: Long, outcome: Result<JSONObject>) {
        val waiter = synchronized(sendLock) {
            val w = sendWaiters.remove(oldId)
            if (w == null) sendOutcomes[oldId] = outcome
            w
        }
        waiter?.let { outcome.fold({ v -> it.complete(v) }, { e -> it.completeExceptionally(e) }) }
    }

    private fun fileOf(message: JSONObject): JSONObject? {
        val c = message.optJSONObject("content") ?: return null
        return c.optJSONObject("video")?.optJSONObject("video")
            ?: c.optJSONObject("document")?.optJSONObject("document")
    }

    private fun contentText(message: JSONObject): String {
        val c = message.optJSONObject("content") ?: return ""
        return c.optJSONObject("caption")?.optString("text")
            ?: c.optJSONObject("text")?.optString("text")
            ?: ""
    }

    private fun toSent(m: JSONObject, fallbackTopic: Long): SentMessage = SentMessage(
        chatId = m.getLong("chat_id"),
        topicId = m.optLong("message_thread_id", 0L).takeIf { it != 0L } ?: fallbackTopic,
        messageId = m.getLong("id"),
        remoteFileId = fileOf(m)?.optJSONObject("remote")?.optString("id")?.takeIf { it.isNotEmpty() },
        dateSeconds = m.optLong("date"),
    )

    // ---------------------------------------------------------------- requests and errors

    private suspend fun request(
        type: String,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        build: JSONObject.() -> Unit = {},
    ): JSONObject {
        val b = bridge ?: throw TelegramException.NotLoggedIn("Telegram client is not started")
        val extra = "r" + extraCounter.incrementAndGet()
        val deferred = CompletableDeferred<JSONObject>()
        pending[extra] = deferred
        val req = JSONObject().put("@type", type).put("@extra", extra)
        req.build()
        b.send(clientId, req.toString())
        val resp = try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            pending.remove(extra)
            throw TelegramException.Network("Telegram request $type timed out")
        }
        if (resp.optString("@type") == "error") throw mapError(resp.optInt("code"), resp.optString("message"))
        return resp
    }

    private fun mapError(code: Int, message: String): TelegramException {
        val m = message.lowercase()
        return when {
            code == 429 || m.contains("flood") || m.contains("too many requests") -> {
                val secs = Regex("""(\d+)""").find(message.substringAfter("retry after", message))?.value?.toIntOrNull() ?: 30
                TelegramException.FloodWait(secs)
            }
            code == 401 -> {
                lastAuthError = message.take(80)
                TelegramException.NotLoggedIn(message)
            }
            code == 403 -> TelegramException.Permission(message)
            m.contains("topic") || m.contains("message thread") || m.contains("thread_invalid") -> TelegramException.TopicMissing(message)
            code == 404 -> TelegramException.NotFound(message)
            // TDLib reports a deleted or unknown message as [400] "Message not found" (also "Message to edit not found").
            code == 400 && m.contains("message") && m.contains("not found") && !m.contains("chat") -> TelegramException.NotFound(message)
            code >= 500 -> TelegramException.Network(message)
            else -> TelegramException.Other(code, message)
        }
    }
}
