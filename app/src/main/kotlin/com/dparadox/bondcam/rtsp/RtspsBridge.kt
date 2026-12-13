package com.dparadox.bondcam.rtsp

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import timber.log.Timber
import com.dparadox.bondcam.core.common.describe

/**
 * Lets the built-in player (Media3, plain rtsp:// only) show an rtsps:// camera. It listens on 127.0.0.1 and, for every
 * connection the player opens, opens a TLS connection to the camera and copies bytes both ways. RTSP over TCP is just
 * bytes, so nothing is parsed or changed. The bridge never sees the password: the player sends it to the camera itself.
 * Only this device can connect (loopback). Close it when the preview closes.
 */
internal class RtspsBridge(private val cameraHost: String, private val cameraPort: Int) : Closeable {

    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val open = CopyOnWriteArrayList<Socket>()

    @Volatile
    private var closed = false

    /** The port on 127.0.0.1 the player should connect to. */
    val localPort: Int get() = server.localPort

    init {
        Timber.tag(TAG).i("preview bridge listening on 127.0.0.1:%d, camera %s:%d over TLS", server.localPort, cameraHost, cameraPort)
        thread(name = "rtsps-bridge-accept", isDaemon = true) {
            while (!closed) {
                val client = try {
                    server.accept()
                } catch (e: IOException) {
                    break
                }
                open += client
                thread(name = "rtsps-bridge-conn", isDaemon = true) { serve(client) }
            }
        }
    }

    private fun serve(client: Socket) {
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            upstream = RtspSockets.open(cameraHost, cameraPort, secure = true, timeoutMs = CONNECT_TIMEOUT_MS)
            upstream.soTimeout = 0 // streaming: no read timeout
            Timber.tag(TAG).i("TLS connection to the camera is open")
            open += upstream
            val up = upstream
            thread(name = "rtsps-bridge-up", isDaemon = true) {
                pump(client.getInputStream(), up.getOutputStream())
                closeQuietly(client)
                closeQuietly(up)
            }
            pump(up.getInputStream(), client.getOutputStream())
        } catch (e: Throwable) {
            if (!closed) Timber.tag(TAG).w("bridge connection failed: %s", e.describe())
        } finally {
            closeQuietly(client)
            upstream?.let { closeQuietly(it) }
        }
    }

    private fun pump(from: InputStream, to: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (!closed) {
                val n = from.read(buf)
                if (n < 0) break
                to.write(buf, 0, n)
                to.flush()
            }
        } catch (e: IOException) {
            if (!closed) Timber.tag(TAG).i("bridge connection ended: %s", e.describe())
        }
    }

    override fun close() {
        if (!closed) Timber.tag(TAG).i("preview bridge closed")
        closed = true
        closeQuietly(server)
        open.forEach { closeQuietly(it) }
        open.clear()
    }

    private fun closeQuietly(c: Closeable) {
        runCatching { c.close() }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val TAG = "Preview"
    }
}
