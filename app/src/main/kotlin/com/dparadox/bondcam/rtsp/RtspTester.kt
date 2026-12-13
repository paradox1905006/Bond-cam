package com.dparadox.bondcam.rtsp

import com.dparadox.bondcam.core.model.Camera
import java.io.InputStream
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import timber.log.Timber
import com.dparadox.bondcam.core.common.describe

data class RtspTestResult(
    val ok: Boolean,
    val statusCode: Int?,
    val videoCodec: String?,
    val audioCodec: String?,
    val hasAudio: Boolean,
    val failure: Failure?,
    /** The camera did not answer plain RTSP but did answer RTSPS: the Secure connection switch should be on. */
    val secureDetected: Boolean = false,
) {
    enum class Failure { UNREACHABLE, TIMEOUT, AUTH_FAILED, NOT_FOUND, PROTOCOL, TLS, OTHER }
}

/**
 * Sends an RTSP DESCRIBE (with Basic or Digest authentication when challenged) and reads the SDP.
 * Plain RTSP and RTSPS (RTSP inside TLS) over TCP. For RTSPS the certificate is checked normally, except for cameras on
 * the local network (private IP address, .local name), which almost always use a self-signed certificate. ONVIF
 * discovery is not supported.
 */
class RtspTester(private val io: CoroutineDispatcher) {

    /**
     * Tests the camera as configured. When plain RTSP gets no usable answer (a TLS-only camera never replies to plain RTSP),
     * it tries RTSPS once and, if the camera answers that way, reports [RtspTestResult.secureDetected].
     */
    suspend fun test(camera: Camera, password: String?): RtspTestResult {
        val first = testOnce(camera, password)
        logResult(camera, first)
        if (!camera.secure && (first.failure == RtspTestResult.Failure.TIMEOUT || first.failure == RtspTestResult.Failure.PROTOCOL)) {
            Timber.tag(TAG).i("no usable answer to plain RTSP, trying RTSPS on the same host and port")
            val secured = camera.copy(secure = true)
            val second = testOnce(secured, password)
            logResult(secured, second)
            if (second.ok || second.statusCode != null) {
                Timber.tag(TAG).i("the camera answers RTSPS: Secure connection (RTSPS) should be on")
                return second.copy(secureDetected = true)
            }
        }
        return first
    }

    private suspend fun testOnce(camera: Camera, password: String?): RtspTestResult = withContext(io) {
        try {
            val uriNoCreds = "${if (camera.secure) "rtsps" else "rtsp"}://${camera.host}:${camera.port}${if (camera.path.startsWith("/")) camera.path else "/" + camera.path}"
            val first = describe(camera, uriNoCreds, authHeader = null)
                ?: return@withContext fail(RtspTestResult.Failure.PROTOCOL, null)
            var response = first
            if (first.statusCode == 401 && camera.username.isNotEmpty()) {
                val challenge = first.headers["www-authenticate"] ?: ""
                val digest = RtspProtocol.parseDigest(challenge)
                val auth = if (digest != null) {
                    RtspProtocol.digestHeader(camera.username, password.orEmpty(), "DESCRIBE", uriNoCreds, digest)
                } else {
                    RtspProtocol.basicHeader(camera.username, password.orEmpty())
                }
                response = describe(camera, uriNoCreds, auth) ?: return@withContext fail(RtspTestResult.Failure.PROTOCOL, null)
            }
            when (response.statusCode) {
                200 -> {
                    val sdp = RtspProtocol.parseSdp(response.body)
                    RtspTestResult(true, 200, sdp.videoCodec, sdp.audioCodec, sdp.hasAudio, null)
                }
                401, 403 -> fail(RtspTestResult.Failure.AUTH_FAILED, response.statusCode)
                404 -> fail(RtspTestResult.Failure.NOT_FOUND, 404)
                else -> fail(RtspTestResult.Failure.OTHER, response.statusCode)
            }
        } catch (e: java.net.SocketTimeoutException) {
            Timber.tag(TAG).w("%s", e.describe())
            fail(RtspTestResult.Failure.TIMEOUT, null)
        } catch (e: SSLException) {
            Timber.tag(TAG).w("%s", e.describe())
            fail(RtspTestResult.Failure.TLS, null)
        } catch (e: java.io.IOException) {
            Timber.tag(TAG).w("%s", e.describe())
            fail(RtspTestResult.Failure.UNREACHABLE, null)
        }
    }

    /** One log line that says what happened and the most likely reason, so the Log screen explains a failed test. */
    private fun logResult(camera: Camera, r: RtspTestResult) {
        val target = "${if (camera.secure) "rtsps" else "rtsp"}://${camera.host}:${camera.port}${camera.path}"
        if (r.ok) {
            Timber.tag(TAG).i("test %s OK: video %s, audio %s", target, r.videoCodec ?: "?", if (r.hasAudio) r.audioCodec ?: "yes" else "none")
            return
        }
        val why = when (r.failure) {
            RtspTestResult.Failure.TIMEOUT -> "connected, but no reply within ${TIMEOUT_MS / 1000}s. A camera that only speaks RTSPS ignores plain RTSP, or the stream is blocked"
            RtspTestResult.Failure.PROTOCOL -> "connected, but the reply was empty or not RTSP. The camera closed the connection, often because it expects RTSPS (TLS)"
            RtspTestResult.Failure.UNREACHABLE -> "could not connect. Wrong IP or port, phone and camera on different networks, camera off, or a firewall"
            RtspTestResult.Failure.TLS -> "TLS handshake failed. The camera may not use RTSPS on this port, or its certificate is not accepted (only local-network cameras may be self-signed)"
            RtspTestResult.Failure.AUTH_FAILED -> "the camera rejected the username or password (status ${r.statusCode})"
            RtspTestResult.Failure.NOT_FOUND -> "the camera was reached but has no stream at this path (404)"
            RtspTestResult.Failure.OTHER -> "unexpected reply, status ${r.statusCode}"
            null -> "unknown"
        }
        Timber.tag(TAG).w("test %s FAILED: %s", target, why)
    }

    private fun fail(f: RtspTestResult.Failure, code: Int?) =
        RtspTestResult(false, code, null, null, false, f)

    private fun describe(camera: Camera, uri: String, authHeader: String?): RtspProtocol.Response? {
        RtspSockets.open(camera.host, camera.port, camera.secure, TIMEOUT_MS).use { socket ->
            val request = buildString {
                append("DESCRIBE $uri RTSP/1.0\r\n")
                append("CSeq: 2\r\n")
                append("User-Agent: BondCam\r\n")
                append("Accept: application/sdp\r\n")
                if (authHeader != null) append("Authorization: $authHeader\r\n")
                append("\r\n")
            }
            socket.getOutputStream().apply { write(request.toByteArray(Charsets.US_ASCII)); flush() }
            return RtspProtocol.parseResponse(readResponse(socket.getInputStream()))
        }
    }

    private fun readResponse(input: InputStream): String {
        val out = StringBuilder()
        val buf = ByteArray(4096)
        var contentLength = -1
        var headerEnd = -1
        while (out.length < MAX_BYTES) {
            val n = input.read(buf)
            if (n < 0) break
            out.append(String(buf, 0, n, Charsets.ISO_8859_1))
            if (headerEnd < 0) {
                headerEnd = out.indexOf("\r\n\r\n")
                if (headerEnd >= 0) {
                    contentLength = Regex("""(?i)content-length:\s*(\d+)""").find(out.substring(0, headerEnd))
                        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
                }
            }
            if (headerEnd >= 0 && out.length >= headerEnd + 4 + contentLength) break
        }
        return out.toString()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000
        const val TAG = "RTSP-Test"
        const val MAX_BYTES = 64 * 1024
    }
}
