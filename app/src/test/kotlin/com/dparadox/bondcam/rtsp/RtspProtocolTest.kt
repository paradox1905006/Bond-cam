package com.dparadox.bondcam.rtsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RtspProtocolTest {

    @Test
    fun digestMatchesRfc2617Example() {
        val challenge = RtspProtocol.DigestChallenge(
            realm = "testrealm@host.com",
            nonce = "dcd98b7102dd2f0e8b11d0f600bfb0c093",
            qop = "auth",
            opaque = null,
        )
        val response = RtspProtocol.digestResponse(
            user = "Mufasa",
            password = "Circle Of Life",
            method = "GET",
            uri = "/dir/index.html",
            challenge = challenge,
            nc = "00000001",
            cnonce = "0a4f113b",
        )
        assertEquals("6629fae49393a05397450978507c4ef1", response)
    }

    @Test
    fun parsesResponseAndSdp() {
        val raw = "RTSP/1.0 200 OK\r\nCSeq: 2\r\nContent-Length: 10\r\n\r\n" +
            "v=0\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\nm=audio 0 RTP/AVP 97\r\na=rtpmap:97 MPEG4-GENERIC/8000\r\n"
        val r = RtspProtocol.parseResponse(raw)
        assertNotNull(r)
        assertEquals(200, r!!.statusCode)
        val sdp = RtspProtocol.parseSdp(r.body)
        assertEquals("H264", sdp.videoCodec)
        assertEquals(true, sdp.hasAudio)
        assertEquals("MPEG4-GENERIC", sdp.audioCodec)
    }

    @Test
    fun parsesDigestChallengeAndRejectsBasic() {
        val c = RtspProtocol.parseDigest("Digest realm=\"cam\", nonce=\"abc123\", qop=\"auth\"")
        assertEquals("cam", c?.realm)
        assertEquals("abc123", c?.nonce)
        assertEquals("auth", c?.qop)
        assertNull(RtspProtocol.parseDigest("Basic realm=\"cam\""))
    }

    @Test
    fun garbageIsNotAResponse() {
        assertNull(RtspProtocol.parseResponse("hello"))
    }
}
