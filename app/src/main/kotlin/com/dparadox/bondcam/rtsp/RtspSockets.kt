package com.dparadox.bondcam.rtsp

import android.annotation.SuppressLint
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Opens the TCP (or TLS, for rtsps://) connection to a camera. Shared by the connection test and the live preview bridge. */
internal object RtspSockets {

    /** A connected socket; for RTSPS the TLS handshake is already done. Read timeout is [timeoutMs]; set soTimeout = 0 for streaming. */
    fun open(host: String, port: Int, secure: Boolean, timeoutMs: Int): Socket {
        val plain = Socket()
        try {
            plain.soTimeout = timeoutMs
            plain.connect(InetSocketAddress(host, port), timeoutMs)
            if (!secure) return plain
            val factory = if (isLocalHost(host)) trustAllFactory else SSLSocketFactory.getDefault() as SSLSocketFactory
            val tls = factory.createSocket(plain, host, port, true) as SSLSocket
            tls.soTimeout = timeoutMs
            tls.startHandshake()
            return tls
        } catch (e: Throwable) {
            runCatching { plain.close() }
            throw e
        }
    }

    /** Private IPv4 ranges, loopback, link-local, and names that cannot be on the public internet. */
    fun isLocalHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h.endsWith(".local") || !h.contains('.')) return true
        val p = h.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) ||
            (p[0] == 172 && p[1] in 16..31) || (p[0] == 169 && p[1] == 254)
    }

    /**
     * Accepts any certificate. Used only for cameras on the local network, whose RTSPS certificates are self-signed,
     * and only for individual short-lived sockets: it is never installed as the app-wide default.
     */
    @get:SuppressLint("TrustAllX509TrustManager", "CustomX509TrustManager")
    private val trustAllFactory: SSLSocketFactory by lazy {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), SecureRandom()) }.socketFactory
    }
}
