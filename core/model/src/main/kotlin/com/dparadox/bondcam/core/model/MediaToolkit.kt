package com.dparadox.bondcam.core.model

data class SegmentRecordingRequest(
    val rtspUrl: String,
    val tcp: Boolean,
    val includeAudio: Boolean,
    val segmentSeconds: Int,
    /** ffmpeg strftime pattern, for example /path/cam1_%Y%m%d_%H%M%S.ts */
    val outputPattern: String,
)

data class SessionResult(val success: Boolean, val cancelled: Boolean, val message: String?)

interface RecordingSession {
    suspend fun await(): SessionResult
    fun stop()
}

/**
 * Stream-copy recording and remuxing. The only implementation shipped runs an ffmpeg executable
 * the user places in jniLibs (see docs/BUILD_AND_SETUP.md). When it is missing, [available] is false
 * and recording is reported as unavailable instead of pretending to work.
 */
interface MediaToolkit {
    val name: String
    val available: Boolean
    fun startSegmentRecording(request: SegmentRecordingRequest): RecordingSession

    /** Stream-copy remux to MP4 with the moov atom first. Returns true when output looks complete. */
    suspend fun remuxToFaststartMp4(input: String, output: String): Boolean

    /**
     * Re-encodes [input] to a smaller H.264 MP4 at [output] for upload. Returns true only when a non-empty file was
     * written; the caller decides whether it is actually smaller. Cancelling the coroutine stops the encoder.
     * Engines without an encoder return false, and the original is uploaded instead.
     */
    suspend fun compressForUpload(input: String, output: String): Boolean = false
}
