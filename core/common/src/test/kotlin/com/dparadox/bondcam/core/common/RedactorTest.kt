package com.dparadox.bondcam.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactorTest {

    @Test
    fun masksCredentialsInRtspUrl() {
        assertEquals(
            "open rtsp://***:***@192.168.1.10:554/live",
            Redactor.redact("open rtsp://admin:hunter2@192.168.1.10:554/live"),
        )
    }

    @Test
    fun masksBotToken() {
        val token = "123456789:" + "A".repeat(35)
        assertEquals("sent with <bot-token> ok", Redactor.redact("sent with $token ok"))
    }

    @Test
    fun masksKeyValueSecrets() {
        assertEquals("password=<redacted>", Redactor.redact("password: hunter2"))
    }

    @Test
    fun masksApiHashLikeHex32() {
        assertEquals("hash=<hex32>", Redactor.redact("hash=0123456789abcdef0123456789abcdef"))
    }

    @Test
    fun leavesSha256AndPlainTextAlone() {
        val sha256 = "a".repeat(64)
        assertEquals("checksum $sha256", Redactor.redact("checksum $sha256"))
        assertEquals("Segment 42 uploaded", Redactor.redact("Segment 42 uploaded"))
    }
}
