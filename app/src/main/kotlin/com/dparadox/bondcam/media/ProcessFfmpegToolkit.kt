package com.dparadox.bondcam.media

import com.dparadox.bondcam.core.common.describe
import android.content.Context
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.RecordingSession
import com.dparadox.bondcam.core.model.SegmentRecordingRequest
import com.dparadox.bondcam.core.model.SessionResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Runs an ffmpeg executable shipped as app/src/main/jniLibs/<abi>/libffmpeg.so. Android only lets
 * apps execute binaries from the native library directory, which is why the file is named like a
 * library. No ffmpeg API classes are linked, so the project compiles with or without the binary.
 *
 * Status: implemented, untested against a real camera in the authoring environment. Without the
 * binary [available] is false and recording is reported as unavailable.
 * Use an LGPL build (no --enable-gpl, no --enable-nonfree) that is 16 KB page aligned.
 */
@Singleton
class ProcessFfmpegToolkit @Inject constructor(@ApplicationContext private val context: Context) : MediaToolkit {

    override val name: String = "ffmpeg executable"

    private val binary: File get() = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    override val available: Boolean get() = binary.exists() && binary.canExecute()

    override fun startSegmentRecording(request: SegmentRecordingRequest): RecordingSession {
        val args = mutableListOf(
            binary.path, "-hide_banner", "-loglevel", "warning", "-nostdin",
            "-rtsp_transport", if (request.tcp) "tcp" else "udp",
            // The RTSP demuxer takes "timeout" (socket I/O timeout in microseconds, FFmpeg 5+).
            // "rw_timeout" is only a protocol-level option and fails with "Option rw_timeout not found".
            "-timeout", "15000000",
            "-i", request.rtspUrl,
            "-map", "0:v:0",
        )
        if (request.includeAudio) args += listOf("-map", "0:a:0?") else args += "-an"
        args += listOf(
            "-c", "copy",
            "-f", "segment",
            "-segment_time", request.segmentSeconds.toString(),
            "-segment_format", "mpegts",
            "-reset_timestamps", "1",
            "-strftime", "1",
            request.outputPattern,
        )
        return ProcessSession(ProcessBuilder(args).redirectErrorStream(true).start())
    }

    override suspend fun remuxToFaststartMp4(input: String, output: String): Boolean = withContext(Dispatchers.IO) {
        val args = listOf(
            binary.path, "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
            "-i", input,
            "-map", "0:v:0", "-map", "0:a:0?",
            "-c", "copy",
            "-bsf:a", "aac_adtstoasc",
            "-movflags", "+faststart",
            "-f", "mp4",
            output,
        )
        try {
            val process = ProcessBuilder(args).redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().readText()
            val finished = process.waitFor(10, TimeUnit.MINUTES)
            if (!finished) process.destroyForcibly()
            val ok = finished && process.exitValue() == 0 && File(output).length() > 0
            if (!ok) Timber.w("remux failed: %s", log.takeLast(300))
            ok
        } catch (e: Exception) {
            Timber.w("remux could not run: %s", e.describe())
            false
        }
    }

    override suspend fun compressForUpload(input: String, output: String): Boolean = withContext(Dispatchers.IO) {
        for (args in CompressionArgs.candidates(input, output)) {
            File(output).delete()
            val session = ProcessSession(ProcessBuilder(listOf(binary.path) + args).redirectErrorStream(true).start())
            val result = try {
                session.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                session.stop()
                File(output).delete()
                throw e
            }
            if (result.success && !result.cancelled && File(output).length() > 0) return@withContext true
            Timber.w("compression attempt failed: %s", result.message?.takeLast(300) ?: "-")
            File(output).delete()
        }
        false
    }

    private class ProcessSession(private val process: Process) : RecordingSession {
        @Volatile private var stopRequested = false
        private val tail = ArrayDeque<String>()

        init {
            Thread {
                try {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(tail) { tail.addLast(line); if (tail.size > 20) tail.removeFirst() }
                        Timber.d("ffmpeg: %s", line)
                    }
                } catch (e: Exception) { Timber.v("ffmpeg log reader stopped") }
            }.apply { isDaemon = true; start() }
        }

        override suspend fun await(): SessionResult {
            val exit = runInterruptible(Dispatchers.IO) { process.waitFor() }
            val message = synchronized(tail) { tail.joinToString("\n") }.ifEmpty { null }
            return SessionResult(success = exit == 0 || stopRequested, cancelled = stopRequested, message = message)
        }

        override fun stop() {
            stopRequested = true
            process.destroy()
            Thread {
                if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
            }.apply { isDaemon = true; start() }
        }
    }
}
