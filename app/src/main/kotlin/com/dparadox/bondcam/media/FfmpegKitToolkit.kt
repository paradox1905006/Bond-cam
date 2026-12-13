package com.dparadox.bondcam.media

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.RecordingSession
import com.dparadox.bondcam.core.model.SegmentRecordingRequest
import com.dparadox.bondcam.core.model.SessionResult
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * FFmpeg through the FFmpegKit community AAR that Gradle downloads from Maven Central
 * (io.github.jamaismagic.ffmpeg:ffmpeg-kit-lts-tls-16kb, see gradle/libs.versions.toml).
 *
 * Everything is called by reflection (class names under com.arthenica.ffmpegkit), so the project still
 * compiles if the artifact is removed or its API differs, and [available] is simply false then.
 * [ProcessFfmpegToolkit] (a self-built executable in jniLibs) is preferred when it is present;
 * see [CompositeMediaToolkit].
 *
 * Status: written against the FFmpegKit 6.x API from its documentation, NOT run on a device in the
 * authoring environment. Check Diagnostics on the phone first: "Recording engine" must say installed,
 * then record a short test from a real camera.
 */
@Singleton
class FfmpegKitToolkit @Inject constructor() : MediaToolkit {

    override val name: String = "FFmpegKit"

    private val kitClass: Class<*>? by lazy { load("com.arthenica.ffmpegkit.FFmpegKit") }
    private val callbackClass: Class<*>? by lazy { load("com.arthenica.ffmpegkit.FFmpegSessionCompleteCallback") }
    private val returnCodeClass: Class<*>? by lazy { load("com.arthenica.ffmpegkit.ReturnCode") }

    /** Loading FFmpegKitConfig runs its static initializer, which loads the native libraries. */
    override val available: Boolean by lazy {
        val ok = load("com.arthenica.ffmpegkit.FFmpegKitConfig") != null &&
            kitClass != null && callbackClass != null && returnCodeClass != null
        if (!ok) Timber.i("FFmpegKit not available in this build")
        ok
    }

    private fun load(className: String): Class<*>? = try {
        Class.forName(className)
    } catch (t: Throwable) { // ClassNotFound, or UnsatisfiedLinkError from the native libraries
        Timber.v("%s could not be loaded: %s", className, t.describe())
        null
    }

    override fun startSegmentRecording(request: SegmentRecordingRequest): RecordingSession {
        val args = mutableListOf(
            "-hide_banner", "-loglevel", "warning", "-nostdin",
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
        return KitSession(args.toTypedArray())
    }

    override suspend fun remuxToFaststartMp4(input: String, output: String): Boolean = withContext(Dispatchers.IO) {
        val args = arrayOf(
            "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
            "-i", input,
            "-map", "0:v:0", "-map", "0:a:0?",
            "-c", "copy",
            "-bsf:a", "aac_adtstoasc",
            "-movflags", "+faststart",
            "-f", "mp4",
            output,
        )
        try {
            val kit = kitClass ?: return@withContext false
            val session = kit.getMethod("executeWithArguments", Array<String>::class.java).invoke(null, args)
            val ok = isSuccess(session) && File(output).length() > 0
            if (!ok) Timber.w("remux failed: %s", logTail(session))
            ok
        } catch (t: Throwable) {
            Timber.w("remux could not run: %s", t.describe())
            false
        }
    }

    override suspend fun compressForUpload(input: String, output: String): Boolean = withContext(Dispatchers.IO) {
        for (args in CompressionArgs.candidates(input, output)) {
            File(output).delete()
            val session = KitSession(args.toTypedArray())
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

    // --- reflection helpers -------------------------------------------------------------------

    private fun returnCodeOf(session: Any): Any? = session.javaClass.getMethod("getReturnCode").invoke(session)

    private fun isSuccess(session: Any?): Boolean {
        if (session == null) return false
        val rc = returnCodeOf(session) ?: return false
        return returnCodeClass!!.getMethod("isSuccess", returnCodeClass).invoke(null, rc) as Boolean
    }

    private fun isCancel(session: Any?): Boolean {
        if (session == null) return false
        val rc = returnCodeOf(session) ?: return false
        return returnCodeClass!!.getMethod("isCancel", returnCodeClass).invoke(null, rc) as Boolean
    }

    private fun logTail(session: Any?): String? = try {
        (session?.javaClass?.getMethod("getAllLogsAsString")?.invoke(session) as? String)
            ?.takeLast(1500)?.trim()?.ifBlank { null }
    } catch (t: Throwable) { null }

    /** One long-running FFmpegKit session. The completion callback is a dynamic proxy. */
    private inner class KitSession(args: Array<String>) : RecordingSession {
        private val done = CompletableDeferred<SessionResult>()
        @Volatile private var stopRequested = false
        @Volatile private var sessionId: Long = -1L

        init {
            try {
                Timber.tag("Recorder").i("ffmpeg command: %s", args.joinToString(" "))
                val callback = Proxy.newProxyInstance(
                    callbackClass!!.classLoader,
                    arrayOf(callbackClass),
                    InvocationHandler { _: Any, method: Method, params: Array<out Any?>? ->
                        if (method.name == "apply" && !params.isNullOrEmpty()) {
                            val session = params[0]
                            val cancelled = stopRequested || isCancel(session)
                            done.complete(
                                SessionResult(
                                    success = isSuccess(session) || cancelled,
                                    cancelled = cancelled,
                                    message = logTail(session),
                                ),
                            )
                        }
                        null
                    },
                )
                val session = kitClass!!
                    .getMethod("executeWithArgumentsAsync", Array<String>::class.java, callbackClass)
                    .invoke(null, args, callback)
                sessionId = session!!.javaClass.getMethod("getSessionId").invoke(session) as Long
            } catch (t: Throwable) {
                Timber.w("FFmpegKit session could not start: %s", t.describe())
                done.complete(SessionResult(success = false, cancelled = false, message = "FFmpegKit could not start"))
            }
        }

        override suspend fun await(): SessionResult = done.await()

        override fun stop() {
            stopRequested = true
            val id = sessionId
            if (id < 0) return
            try {
                kitClass!!.getMethod("cancel", Long::class.javaPrimitiveType).invoke(null, id)
            } catch (t: Throwable) {
                Timber.w("FFmpegKit cancel failed: %s", t.describe())
                done.complete(SessionResult(success = true, cancelled = true, message = null))
            }
        }
    }
}
