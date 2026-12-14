package com.dparadox.bondcam.stream

import com.dparadox.bondcam.core.model.RemoteStream
import com.dparadox.bondcam.core.model.TelegramGateway
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the bytes of one recording come from while it is being streamed. */
internal interface StreamSource {
    val size: Long
    val mimeType: String

    /** "phone" or "telegram", for the log. */
    val label: String

    /** Up to [count] bytes from [offset]. Fewer only at the end of the file; empty means the source failed to deliver. */
    suspend fun read(offset: Long, count: Int): ByteArray
}

/** The copy that is still on this phone. Nothing leaves the phone. */
internal class LocalSource(private val file: File) : StreamSource {
    override val size: Long = file.length()
    override val mimeType: String = "video/mp4"
    override val label: String = "phone"

    override suspend fun read(offset: Long, count: Int): ByteArray = withContext(Dispatchers.IO) {
        val want = minOf(count.toLong(), size - offset).coerceAtLeast(0).toInt()
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val buf = ByteArray(want)
            var got = 0
            while (got < want) {
                val n = raf.read(buf, got, want - got)
                if (n < 0) break
                got += n
            }
            if (got == want) buf else buf.copyOf(got)
        }
    }
}

/** The copy in Telegram, read in pieces: only the bytes the player asks for are fetched. */
internal class TelegramSource(private val gateway: TelegramGateway, private val stream: RemoteStream) : StreamSource {
    override val size: Long = stream.sizeBytes
    override val mimeType: String = stream.mimeType
    override val label: String = "telegram"

    override suspend fun read(offset: Long, count: Int): ByteArray {
        val want = minOf(count.toLong(), size - offset).coerceAtLeast(0).toInt()
        if (want == 0) return ByteArray(0)
        return gateway.readStream(stream.fileHandle, offset, want)
    }
}
