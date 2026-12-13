package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.model.TelegramException
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class BotIdentity(val id: Long, val username: String, val name: String)
data class BotChat(val id: Long, val title: String, val isForum: Boolean)
data class BotMember(val status: String, val canManageTopics: Boolean) {
    val isMember: Boolean get() = status == "creator" || status == "administrator" || status == "member" || status == "restricted"
    val isAdmin: Boolean get() = status == "creator" || status == "administrator"
}

/**
 * Telegram message ids differ between the two APIs: TDLib (the user account) uses server id shifted left by 20 bits,
 * the Bot API uses the plain server id. Topic ids are plain server ids in recent TDLib and shifted in old TDLib.
 * BondCam stores TDLib-style message ids everywhere, so ids are converted at the Bot API boundary only.
 */
object BotIds {
    private const val SHIFT = 20
    private const val LOW_MASK = (1L shl SHIFT) - 1

    fun messageToBot(tdlibId: Long): Long = if (tdlibId >= (1L shl SHIFT) && tdlibId and LOW_MASK == 0L) tdlibId shr SHIFT else tdlibId
    fun messageFromBot(botId: Long): Long = botId shl SHIFT

    /** Accepts both forms: a value that looks shifted (low 20 bits zero) is shifted back. */
    fun topicToBot(topicId: Long): Long = messageToBot(topicId)
}

/** The few Bot API calls BondCam needs. Errors are thrown as [TelegramException] so callers handle one hierarchy. */
interface BotApi {
    suspend fun getMe(): BotIdentity
    suspend fun getChat(chatId: Long): BotChat
    suspend fun getMember(chatId: Long, userId: Long): BotMember

    /** Server-side copy, no size limit. Takes Bot API ids and returns the new Bot API message id. */
    suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, threadId: Long): Long
    suspend fun createForumTopic(chatId: Long, name: String): Long

    /** Bots can upload at most 50 MB; this is only used for the small database exports. */
    suspend fun sendDocument(chatId: Long, threadId: Long, file: File, caption: String): Long
}

/**
 * Bot API over plain HTTPS. The token is part of every URL, so nothing from the URL or the connection is ever put into
 * an exception message or a log line.
 */
class HttpBotApi(
    private val token: String,
    private val baseUrl: String = "https://api.telegram.org",
) : BotApi {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun getMe(): BotIdentity {
        val r = call("getMe", buildJsonObject { })
        return BotIdentity(r.long("id"), r.str("username"), r.str("first_name"))
    }

    override suspend fun getChat(chatId: Long): BotChat {
        val r = call("getChat", buildJsonObject { put("chat_id", chatId) })
        return BotChat(r.long("id"), r.str("title"), r["is_forum"]?.jsonPrimitive?.booleanOrNull == true)
    }

    override suspend fun getMember(chatId: Long, userId: Long): BotMember {
        val r = call("getChatMember", buildJsonObject { put("chat_id", chatId); put("user_id", userId) })
        val manage = r["can_manage_topics"]?.jsonPrimitive?.booleanOrNull == true || r.str("status") == "creator"
        return BotMember(r.str("status"), manage)
    }

    override suspend fun copyMessage(fromChatId: Long, messageId: Long, toChatId: Long, threadId: Long): Long {
        val r = call(
            "copyMessage",
            buildJsonObject {
                put("chat_id", toChatId)
                put("from_chat_id", fromChatId)
                put("message_id", messageId)
                if (threadId > 0) put("message_thread_id", threadId)
            },
        )
        return r.long("message_id")
    }

    override suspend fun createForumTopic(chatId: Long, name: String): Long {
        val r = call("createForumTopic", buildJsonObject { put("chat_id", chatId); put("name", name.take(128)) })
        return r.long("message_thread_id")
    }

    override suspend fun sendDocument(chatId: Long, threadId: Long, file: File, caption: String): Long {
        if (file.length() > MAX_BOT_UPLOAD) throw TelegramException.Other(413, "File is over the 50 MB Bot API upload limit")
        val boundary = "bondcam-" + UUID.randomUUID()
        val r = withContext(Dispatchers.IO) {
            val conn = open("sendDocument", 300_000)
            try {
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                conn.setChunkedStreamingMode(64 * 1024)
                conn.outputStream.use { out ->
                    fun field(name: String, value: String) {
                        out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                    }
                    field("chat_id", chatId.toString())
                    if (threadId > 0) field("message_thread_id", threadId.toString())
                    if (caption.isNotEmpty()) field("caption", caption.take(1000))
                    val safeName = file.name.replace("\"", "_")
                    out.write(
                        ("--$boundary\r\nContent-Disposition: form-data; name=\"document\"; filename=\"$safeName\"\r\n" +
                            "Content-Type: application/octet-stream\r\n\r\n").toByteArray(),
                    )
                    file.inputStream().use { it.copyTo(out) }
                    out.write("\r\n--$boundary--\r\n".toByteArray())
                }
                read(conn)
            } catch (e: IOException) {
                throw TelegramException.Network("Bot API upload failed (${e.javaClass.simpleName})")
            } finally {
                conn.disconnect()
            }
        }
        return r.long("message_id")
    }

    // ------------------------------------------------------------------ plumbing

    private suspend fun call(method: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val conn = open(method, 60_000)
        try {
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            read(conn)
        } catch (e: IOException) {
            throw TelegramException.Network("Bot API unreachable (${e.javaClass.simpleName})")
        } finally {
            conn.disconnect()
        }
    }

    private fun open(method: String, readTimeoutMs: Int): HttpURLConnection {
        val conn = try {
            URL("$baseUrl/bot$token/$method").openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw TelegramException.Network("Bot API unreachable (${e.javaClass.simpleName})")
        }
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15_000
        conn.readTimeout = readTimeoutMs
        return conn
    }

    /** Telegram answers errors with a JSON body too, so the body is read for any HTTP status. */
    private fun read(conn: HttpURLConnection): JsonObject {
        val code = conn.responseCode
        val text = (if (code >= 400) conn.errorStream else conn.inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw if (code >= 500) TelegramException.Network("Bot API error $code")
            else TelegramException.Other(code, "Unexpected Bot API answer")
        }
        if (root["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            return (root["result"] as? JsonObject) ?: JsonObject(emptyMap())
        }
        val errorCode = root["error_code"]?.jsonPrimitive?.intOrNull ?: code
        val description = root["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val retry = root["parameters"]?.jsonObject?.get("retry_after")?.jsonPrimitive?.intOrNull
        throw mapBotError(errorCode, description, retry)
    }

    private fun JsonObject.long(key: String): Long =
        this[key]?.jsonPrimitive?.longOrNull ?: throw TelegramException.Other(0, "Bot API answer has no $key")

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    companion object {
        const val MAX_BOT_UPLOAD = 50L * 1024 * 1024

        fun mapBotError(code: Int, description: String, retryAfter: Int?): TelegramException {
            val d = description.lowercase()
            return when {
                code == 429 -> TelegramException.FloodWait(retryAfter ?: 30)
                code == 401 || code == 404 -> TelegramException.Permission("The bot token was rejected by Telegram")
                code == 403 -> TelegramException.Permission(description)
                d.contains("chat not found") || d.contains("not enough rights") || d.contains("have no rights") ->
                    TelegramException.Permission(description)
                d.contains("thread") || d.contains("topic") -> TelegramException.TopicMissing(description)
                d.contains("not found") -> TelegramException.NotFound(description)
                code >= 500 -> TelegramException.Network("Bot API error $code")
                else -> TelegramException.Other(code, description)
            }
        }
    }
}
