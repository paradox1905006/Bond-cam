package com.dparadox.bondcam.stream

import com.dparadox.bondcam.core.common.describe
import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * A small HTTP server inside the app that plays recordings to a video player: `GET /s/<token>/<fileId>.mp4` with Range
 * support (that is what makes seeking work), and `GET /s/<token>/` as a page that lists the recordings, for a browser on the
 * same Wi-Fi. The player on this phone uses 127.0.0.1. With [bindAll] the server also answers on the Wi-Fi address.
 *
 * Every path contains [token], a random word known only to this app run, so another app or another device on the network
 * cannot guess a link. There are no cookies and nothing is written to disk.
 */
internal class StreamServer(
    private val bindAll: Boolean,
    preferredPort: Int,
    private val token: String,
    private val scope: CoroutineScope,
    private val sourceFor: suspend (fileId: String) -> StreamSource?,
    private val indexHtml: suspend () -> String,
) : Closeable {

    private val serverSocket: ServerSocket = openSocket(bindAll, preferredPort)
    private val clients: MutableSet<Socket> = ConcurrentHashMap.newKeySet()

    @Volatile private var closed = false

    /** The port the server really listens on (another one when the preferred one was busy). */
    val port: Int get() = serverSocket.localPort

    init {
        thread(name = "stream-accept", isDaemon = true) {
            while (!closed) {
                val client = try {
                    serverSocket.accept()
                } catch (e: IOException) {
                    break
                }
                clients += client
                scope.launch(Dispatchers.IO) {
                    try {
                        handle(client)
                    } catch (e: Exception) {
                        if (!closed) Timber.tag(TAG).d("connection ended: %s", e.describe())
                    } finally {
                        clients -= client
                        runCatching { client.close() }
                    }
                }
            }
        }
        Timber.tag(TAG).i("stream server listening on port %d (%s)", port, if (bindAll) "this phone and the Wi-Fi" else "this phone only")
    }

    /** Stops listening. With [dropConnections] false the streams that are already running keep going until they end. */
    fun close(dropConnections: Boolean) {
        closed = true
        runCatching { serverSocket.close() }
        if (dropConnections) clients.forEach { runCatching { it.close() } }
    }

    override fun close() = close(dropConnections = true)

    // ------------------------------------------------------------------ one request

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    private suspend fun handle(sock: Socket) {
        sock.soTimeout = READ_TIMEOUT_MS
        sock.tcpNoDelay = true
        val request = withContext(Dispatchers.IO) { readRequest(sock.getInputStream()) }
        val out = sock.getOutputStream()
        if (request == null) return respond(out, "400 Bad Request", "Bad request")
        if (request.method != "GET" && request.method != "HEAD") return respond(out, "405 Method Not Allowed", "Only GET")
        val head = request.method == "HEAD"

        // /s/<token>/<rest>
        val segments = request.path.substringBefore('?').split('/')
        val ok = segments.size >= 3 && segments[0].isEmpty() && segments[1] == "s" &&
            MessageDigest.isEqual(segments[2].toByteArray(), token.toByteArray())
        if (!ok) return respond(out, "404 Not Found", "Not found")
        val rest = segments.drop(3).joinToString("/")
        when {
            rest.isEmpty() || rest == "index.html" -> {
                val body = indexHtml().toByteArray(Charsets.UTF_8)
                writeHead(out, "200 OK", listOf("Content-Type" to "text/html; charset=utf-8", "Content-Length" to body.size.toString(), "Cache-Control" to "no-store"))
                if (!head) withContext(Dispatchers.IO) { out.write(body); out.flush() }
            }
            rest.endsWith(".mp4") -> serveVideo(sock, out, request, rest.removeSuffix(".mp4"), head)
            else -> respond(out, "404 Not Found", "Not found")
        }
    }

    private suspend fun serveVideo(sock: Socket, out: OutputStream, request: Request, fileId: String, head: Boolean) {
        val source = try {
            sourceFor(fileId)
        } catch (e: Exception) {
            Timber.tag(TAG).w("could not open %s: %s", fileId.take(8), e.describe())
            null
        } ?: return respond(out, "404 Not Found", "Not found")

        val range = StreamRange.parse(request.headers["range"], source.size)
        val common = listOf(
            "Content-Type" to source.mimeType,
            "Accept-Ranges" to "bytes",
            "Cache-Control" to "no-store",
            "Content-Disposition" to "inline",
        )
        when (range) {
            RangeResult.Unsatisfiable -> {
                writeHead(out, "416 Range Not Satisfiable", listOf("Content-Range" to "bytes */${source.size}", "Content-Length" to "0"))
            }
            else -> {
                val start = (range as? RangeResult.Part)?.start ?: 0L
                val end = (range as? RangeResult.Part)?.end ?: (source.size - 1)
                val partial = range is RangeResult.Part
                val headers = common + listOfNotNull(
                    "Content-Length" to (end - start + 1).toString(),
                    if (partial) "Content-Range" to "bytes $start-$end/${source.size}" else null,
                )
                writeHead(out, if (partial) "206 Partial Content" else "200 OK", headers)
                if (head) return
                Timber.tag(TAG).d("%s %d-%d of %d from %s", fileId.take(8), start, end, source.size, source.label)
                sock.soTimeout = 0
                pump(source, out, start, end)
            }
        }
    }

    /** Copies bytes [start]..[end] from the source to the client, fetching the next piece while the current one is being sent. */
    private suspend fun pump(source: StreamSource, out: OutputStream, start: Long, end: Long) = coroutineScope {
        fun fetch(at: Long): Deferred<ByteArray> = async { source.read(at, minOf(CHUNK.toLong(), end - at + 1).toInt()) }
        var pos = start
        var pending: Deferred<ByteArray>? = fetch(pos)
        try {
            while (pos <= end) {
                var data = pending!!.await()
                if (data.isEmpty()) {
                    Timber.tag(TAG).w("%s gave no data at %d, closing the stream", source.label, pos)
                    break
                }
                val room = end - pos + 1
                if (data.size > room) data = data.copyOf(room.toInt())
                val next = pos + data.size
                pending = if (next <= end) fetch(next) else null
                withContext(Dispatchers.IO) { out.write(data); out.flush() }
                pos = next
            }
        } catch (e: IOException) {
            // The player closed the connection (it was only probing, or the user left).
        } finally {
            pending?.cancel()
        }
    }

    // ------------------------------------------------------------------ http plumbing

    private fun readRequest(input: InputStream): Request? {
        val reader = BufferedReader(InputStreamReader(input, Charsets.ISO_8859_1))
        val first = reader.readLine() ?: return null
        if (first.length > 4096) return null
        val parts = first.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (++count > 64 || line.length > 8192) return null
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        return Request(parts[0].uppercase(), parts[1], headers)
    }

    private suspend fun writeHead(out: OutputStream, status: String, headers: List<Pair<String, String>>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
        sb.append("Connection: close\r\n\r\n")
        withContext(Dispatchers.IO) { out.write(sb.toString().toByteArray(Charsets.ISO_8859_1)); out.flush() }
    }

    private suspend fun respond(out: OutputStream, status: String, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        writeHead(out, status, listOf("Content-Type" to "text/plain; charset=utf-8", "Content-Length" to body.size.toString()))
        withContext(Dispatchers.IO) { out.write(body); out.flush() }
    }

    private companion object {
        const val TAG = "Stream"
        const val CHUNK = 1 shl 20
        const val READ_TIMEOUT_MS = 15_000

        fun openSocket(bindAll: Boolean, preferredPort: Int): ServerSocket {
            val address = InetAddress.getByName(if (bindAll) "0.0.0.0" else "127.0.0.1")
            fun tryOpen(port: Int): ServerSocket {
                val s = ServerSocket()
                try {
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(address, port), 16)
                } catch (e: IOException) {
                    runCatching { s.close() }
                    throw e
                }
                return s
            }
            return try {
                tryOpen(preferredPort)
            } catch (e: IOException) {
                tryOpen(0)
            }
        }
    }
}
