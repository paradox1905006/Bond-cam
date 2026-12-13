package com.dparadox.bondcam.media

import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.RecordingSession
import com.dparadox.bondcam.core.model.SegmentRecordingRequest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Picks the engine at call time: a self-built ffmpeg executable in jniLibs if one is present
 * (ADR 003 release target), otherwise the FFmpegKit AAR that Gradle downloads (development convenience).
 */
@Singleton
class CompositeMediaToolkit @Inject constructor(
    private val executable: ProcessFfmpegToolkit,
    private val kit: FfmpegKitToolkit,
) : MediaToolkit {

    private val active: MediaToolkit get() = if (executable.available) executable else kit

    override val name: String get() = active.name

    override val available: Boolean get() = executable.available || kit.available

    override fun startSegmentRecording(request: SegmentRecordingRequest): RecordingSession =
        active.startSegmentRecording(request)

    override suspend fun remuxToFaststartMp4(input: String, output: String): Boolean =
        active.remuxToFaststartMp4(input, output)

    override suspend fun compressForUpload(input: String, output: String): Boolean =
        active.compressForUpload(input, output)
}
