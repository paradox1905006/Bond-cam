package com.dparadox.bondcam.rtsp

import com.dparadox.bondcam.core.model.RtspUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RtspUrlTest {

    @Test
    fun parsesCorrectSecureAddress() {
        val p = RtspUrl.parse("rtsps://192.168.10.141:8554/live")
        assertNotNull(p)
        assertEquals(true, p!!.secure)
        assertEquals("192.168.10.141", p.host)
        assertEquals(8554, p.port)
        assertEquals("/live", p.path)
    }

    @Test
    fun rejectsColonInsideIp() {
        assertNull(RtspUrl.parse("rtsps://192.168.10:141:8554/live"))
    }

    @Test
    fun suggestsFixForColonInsideIp() {
        assertEquals("rtsps://192.168.10.141:8554/live", RtspUrl.suggestFix("rtsps://192.168.10:141:8554/live"))
        assertEquals("rtsps://192.168.10.141:8554", RtspUrl.suggestFix("rtsps://192.168.10:141:8554"))
        assertEquals("rtsp://user:pw@10.0.0.5:554/a", RtspUrl.suggestFix("rtsp://user:pw@10.0.0:5:554/a"))
    }

    @Test
    fun noSuggestionForOtherMistakes() {
        assertNull(RtspUrl.suggestFix("rtsps://192.168.10.141:8554/live"))
        assertNull(RtspUrl.suggestFix("http://192.168.10.141"))
        assertNull(RtspUrl.suggestFix("not an address"))
    }
}
