package com.dparadox.bondcam.core.model

enum class RtspTransport { TCP, UDP }

/**
 * A network camera. The password is never part of this class: it lives in the SecretStore under
 * [passwordSecretName] and is read only when a stream URL is needed.
 */
data class Camera(
    val id: Long = 0,
    val name: String,
    val host: String,
    val port: Int = 554,
    val path: String = "/",
    val username: String = "",
    val transport: RtspTransport = RtspTransport.TCP,
    val enabled: Boolean = true,
    val audioEnabled: Boolean = false,
    val needsPassword: Boolean = false,
    /** RTSPS: RTSP inside TLS (rtsps://). Many phone-camera apps and newer IP cameras only offer this. */
    val secure: Boolean = false,
) {
    companion object {
        fun passwordSecretName(cameraId: Long) = "camera_${cameraId}_password"
    }
}

object RtspUrl {
    /** Builds rtsp(s)://[user:pass@]host:port/path. Only for in-memory use, never log or persist the result. */
    fun build(camera: Camera, password: String?, includeCredentials: Boolean = true): String {
        val path = if (camera.path.startsWith("/")) camera.path else "/" + camera.path
        val creds = if (includeCredentials && camera.username.isNotEmpty()) {
            val user = encode(camera.username)
            val pass = if (password.isNullOrEmpty()) "" else ":" + encode(password)
            "$user$pass@"
        } else ""
        return "${if (camera.secure) "rtsps" else "rtsp"}://$creds${camera.host}:${camera.port}$path"
    }

    /** The fields of a camera address a user pasted, for example rtsps://192.168.1.20:8554/live. */
    data class Parsed(val secure: Boolean, val host: String, val port: Int, val path: String, val username: String, val password: String)

    private val addressPattern = Regex("""(?i)^(rtsps?)://(?:([^:@/\s]*)(?::([^@/\s]*))?@)?([^:/\s\[\]@]+)(?::(\d{1,5}))?(/\S*)?$""")

    /** Returns null when [text] is not an rtsp:// or rtsps:// address. Never logs or stores anything. */
    fun parse(text: String): Parsed? {
        val m = addressPattern.find(text.trim()) ?: return null
        val secure = m.groupValues[1].equals("rtsps", ignoreCase = true)
        val port = m.groupValues[5].toIntOrNull()?.takeIf { it in 1..65535 } ?: if (secure) 322 else 554
        val path = m.groupValues[6].ifEmpty { "/" }
        return Parsed(secure, m.groupValues[4], port, path, decode(m.groupValues[2]), decode(m.groupValues[3]))
    }

    private val ipColonTypo = Regex("""(?i)^(rtsps?://(?:[^@/\s]*@)?)(\d{1,3}\.\d{1,3}\.\d{1,3}):(\d{1,3})(:\d{1,5})(/\S*)?$""")

    /**
     * Fixes the most common typing mistake in a pasted address: a ':' where the last '.' of the IP address belongs,
     * for example rtsps://192.168.10:141:8554/live becomes rtsps://192.168.10.141:8554/live. Returns null when [text]
     * does not have that mistake or the corrected text still is not a valid address.
     */
    fun suggestFix(text: String): String? {
        val m = ipColonTypo.find(text.trim()) ?: return null
        val g = m.groupValues
        val fixed = g[1] + g[2] + "." + g[3] + g[4] + g[5]
        return fixed.takeIf { parse(it) != null }
    }

    private fun decode(s: String): String =
        if (s.isEmpty()) s else runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private fun encode(raw: String): String = buildString {
        for (b in raw.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt().toChar()
            if (c.isLetterOrDigit() && b >= 0 || c in "-._~") append(c) else append("%%%02X".format(b.toInt() and 0xFF))
        }
    }
}
