package com.dparadox.bondcam.stream

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamServerTest {
    private class MemorySource(private val data: ByteArray) : StreamSource {
        override val size: Long = data.size.toLong()
        override val mimeType: String = "video/mp4"
        override val label: String = "test"
        override suspend fun read(offset: Long, count: Int): ByteArray =
            data.copyOfRange(offset.toInt(), minOf(offset + count, size).toInt())
    }

    private val data = ByteArray(2_500_000) { (it % 251).toByte() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val server = StreamServer(
        bindAll = false,
        preferredPort = 0,
        token = "tok",
        scope = scope,
        sourceFor = { id -> if (id == "a") MemorySource(data) else null },
        indexHtml = { "<html>list</html>" },
    )

    @After
    fun stop() {
        server.close()
        scope.cancel()
    }

    private fun open(path: String, range: String? = null, method: String = "GET"): HttpURLConnection {
        val c = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        if (range != null) c.setRequestProperty("Range", range)
        return c
    }

    @Test
    fun sendsTheWholeFile() {
        val c = open("/s/tok/a.mp4")
        assertEquals(200, c.responseCode)
        assertEquals("video/mp4", c.contentType)
        assertEquals("bytes", c.getHeaderField("Accept-Ranges"))
        assertArrayEquals(data, c.inputStream.readBytes())
    }

    @Test
    fun answersARangeWith206() {
        val c = open("/s/tok/a.mp4", range = "bytes=1000-1999")
        assertEquals(206, c.responseCode)
        assertEquals("bytes 1000-1999/${data.size}", c.getHeaderField("Content-Range"))
        assertArrayEquals(data.copyOfRange(1000, 2000), c.inputStream.readBytes())
    }

    @Test
    fun openEndedRangeAcrossSeveralChunks() {
        val c = open("/s/tok/a.mp4", range = "bytes=1500000-")
        assertEquals(206, c.responseCode)
        assertArrayEquals(data.copyOfRange(1_500_000, data.size), c.inputStream.readBytes())
    }

    @Test
    fun rangeOutsideTheFileIs416() {
        assertEquals(416, open("/s/tok/a.mp4", range = "bytes=${data.size + 10}-").responseCode)
    }

    @Test
    fun headHasTheLengthAndNoBody() {
        val c = open("/s/tok/a.mp4", method = "HEAD")
        assertEquals(200, c.responseCode)
        assertEquals(data.size.toLong(), c.contentLengthLong)
    }

    @Test
    fun wrongTokenIs404() = assertEquals(404, open("/s/nope/a.mp4").responseCode)

    @Test
    fun unknownRecordingIs404() = assertEquals(404, open("/s/tok/zzz.mp4").responseCode)

    @Test
    fun otherMethodsAreRefused() = assertEquals(405, open("/s/tok/a.mp4", method = "POST").responseCode)

    @Test
    fun listPageIsServed() {
        val c = open("/s/tok/")
        assertEquals(200, c.responseCode)
        assertTrue(c.inputStream.readBytes().decodeToString().contains("list"))
    }
}
