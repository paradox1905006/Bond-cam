package com.dparadox.bondcam.rtsp

import java.security.MessageDigest

/** Pure RTSP helpers: header parsing, Basic/Digest auth and SDP inspection. */
object RtspProtocol {

    data class Response(val statusCode: Int, val headers: Map<String, String>, val body: String)

    fun parseResponse(raw: String): Response? {
        val split = raw.indexOf("\r\n\r\n")
        val head = if (split >= 0) raw.substring(0, split) else raw
        val body = if (split >= 0) raw.substring(split + 4) else ""
        val lines = head.split("\r\n")
        val status = Regex("""^RTSP/\d\.\d\s+(\d{3})""").find(lines.firstOrNull() ?: return null)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val headers = lines.drop(1).mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim() else null
        }.toMap()
        return Response(status, headers, body)
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    data class DigestChallenge(val realm: String, val nonce: String, val qop: String?, val opaque: String?)

    fun parseDigest(header: String): DigestChallenge? {
        if (!header.trim().startsWith("Digest", ignoreCase = true)) return null
        fun field(name: String): String? =
            Regex("""$name\s*=\s*"?([^",]+)"?""", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
        val realm = field("realm") ?: return null
        val nonce = field("nonce") ?: return null
        val qop = field("qop")?.split(',')?.map { it.trim() }?.firstOrNull { it == "auth" }
        return DigestChallenge(realm, nonce, qop, field("opaque"))
    }

    fun digestResponse(
        user: String,
        password: String,
        method: String,
        uri: String,
        challenge: DigestChallenge,
        nc: String = "00000001",
        cnonce: String = "0a4f113b",
    ): String {
        val ha1 = md5("$user:${challenge.realm}:$password")
        val ha2 = md5("$method:$uri")
        return if (challenge.qop != null) {
            md5("$ha1:${challenge.nonce}:$nc:$cnonce:${challenge.qop}:$ha2")
        } else {
            md5("$ha1:${challenge.nonce}:$ha2")
        }
    }

    fun digestHeader(
        user: String,
        password: String,
        method: String,
        uri: String,
        challenge: DigestChallenge,
        cnonce: String = "0a4f113b",
    ): String {
        val response = digestResponse(user, password, method, uri, challenge, cnonce = cnonce)
        val base = "Digest username=\"$user\", realm=\"${challenge.realm}\", nonce=\"${challenge.nonce}\", " +
            "uri=\"$uri\", response=\"$response\""
        val qop = if (challenge.qop != null) ", qop=${challenge.qop}, nc=00000001, cnonce=\"$cnonce\"" else ""
        val opaque = challenge.opaque?.let { ", opaque=\"$it\"" } ?: ""
        return base + qop + opaque
    }

    fun basicHeader(user: String, password: String): String =
        "Basic " + java.util.Base64.getEncoder().encodeToString("$user:$password".toByteArray(Charsets.UTF_8))

    data class SdpInfo(val videoCodec: String?, val hasAudio: Boolean, val audioCodec: String?)

    fun parseSdp(sdp: String): SdpInfo {
        var currentMedia = ""
        var video: String? = null
        var audio: String? = null
        var hasAudio = false
        for (raw in sdp.lines()) {
            val line = raw.trim()
            if (line.startsWith("m=")) {
                currentMedia = line.substring(2).substringBefore(' ')
                if (currentMedia == "audio") hasAudio = true
            } else if (line.startsWith("a=rtpmap:")) {
                val codec = line.substringAfter(' ').substringBefore('/').uppercase()
                if (currentMedia == "video" && video == null) video = codec
                if (currentMedia == "audio" && audio == null) audio = codec
            }
        }
        return SdpInfo(video, hasAudio, audio)
    }
}
