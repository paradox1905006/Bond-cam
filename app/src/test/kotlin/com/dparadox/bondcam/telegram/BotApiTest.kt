package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.model.TelegramException
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Runs HttpBotApi against a local server that answers like api.telegram.org. */
class BotApiTest {
    private lateinit var server: MockWebServer
    private val requests = mutableListOf<Pair<String, String>>()
    private var copyCalls = 0
    private lateinit var api: HttpBotApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl?.encodedPath.orEmpty()
            val body = request.body.readByteArray().toString(Charsets.ISO_8859_1)
            requests += path to body
            fun reply(code: Int, json: String): MockResponse =
                MockResponse().setResponseCode(code).setBody(json)
            return when {
                path.endsWith("/getMe") -> reply(200, """{"ok":true,"result":{"id":777,"username":"cam_bot","first_name":"Cam"}}""")
                path.endsWith("/getChat") -> reply(200, """{"ok":true,"result":{"id":-1001,"title":"Backup","is_forum":true}}""")
                path.endsWith("/getChatMember") -> reply(200, """{"ok":true,"result":{"status":"administrator","can_manage_topics":true}}""")
                path.endsWith("/copyMessage") -> {
                    copyCalls++
                    when {
                        copyCalls == 1 -> reply(429, """{"ok":false,"error_code":429,"description":"Too Many Requests: retry after 2","parameters":{"retry_after":2}}""")
                        body.contains("\"message_id\":999") -> reply(400, """{"ok":false,"error_code":400,"description":"Bad Request: message to copy not found"}""")
                        else -> reply(200, """{"ok":true,"result":{"message_id":55}}""")
                    }
                }
                path.endsWith("/createForumTopic") -> reply(200, """{"ok":true,"result":{"message_thread_id":321,"name":"x"}}""")
                path.endsWith("/sendDocument") -> reply(200, """{"ok":true,"result":{"message_id":88}}""")
                else -> reply(404, """{"ok":false,"error_code":404,"description":"Not Found"}""")
            }
        }
          }
        server.start()
        api = HttpBotApi("123456:ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghij", server.url("/").toString().trimEnd('/'))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun readsIdentityChatAndMembership() = runBlocking {
        assertEquals("cam_bot", api.getMe().username)
        assertTrue(api.getChat(-1001).isForum)
        val member = api.getMember(-1001, 777)
        assertTrue(member.isAdmin && member.canManageTopics)
    }

    @Test
    fun copyMapsFloodWaitAndNotFound() = runBlocking {
        try {
            api.copyMessage(-5, 10, -6, 0)
            throw AssertionError("expected FloodWait")
        } catch (e: TelegramException.FloodWait) {
            assertEquals(2, e.seconds)
        }
        assertEquals(55L, api.copyMessage(-5, 10, -6, 7))
        assertTrue(requests.last().second.contains("\"message_thread_id\":7"))
        try {
            api.copyMessage(-5, 999, -6, 0)
            throw AssertionError("expected NotFound")
        } catch (e: TelegramException.NotFound) {
            // expected
        }
    }

    @Test
    fun createsTopicAndSendsDocument() = runBlocking {
        assertEquals(321L, api.createForumTopic(-6, "2026-11-26 - Cam"))
        val file = File.createTempFile("export", ".json").apply { writeText("""{"a":1}""") }
        assertEquals(88L, api.sendDocument(-6, 5, file, "BondCam database export"))
        val body = requests.last().second
        assertTrue(body.contains("name=\"message_thread_id\"") && body.contains("""{"a":1}""") && body.contains("filename="))
        file.delete()
        Unit
    }

    @Test
    fun tokenNeverLeaksIntoMessages() = runBlocking {
        server.shutdown()
        try {
            api.getMe()
            throw AssertionError("expected Network")
        } catch (e: TelegramException.Network) {
            assertFalse(e.message!!.contains("ABCDEFG"))
        }
    }

    @Test
    fun idConversionRoundTrips() {
        assertEquals(55L shl 20, BotIds.messageFromBot(55))
        assertEquals(55L, BotIds.messageToBot(55L shl 20))
        assertEquals(321L, BotIds.topicToBot(321))
        assertEquals(321L, BotIds.topicToBot(321L shl 20))
    }

    @Test
    fun errorMapping() {
        assertTrue(HttpBotApi.mapBotError(401, "Unauthorized", null) is TelegramException.Permission)
        assertTrue(HttpBotApi.mapBotError(400, "Bad Request: message thread not found", null) is TelegramException.TopicMissing)
        assertTrue(HttpBotApi.mapBotError(400, "Bad Request: not enough rights to manage topics", null) is TelegramException.Permission)
    }
}
