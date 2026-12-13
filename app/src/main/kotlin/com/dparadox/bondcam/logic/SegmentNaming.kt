package com.dparadox.bondcam.logic

import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Recording files are named cam<ID>_<yyyyMMdd>_<HHmmss>.ts while recording (spec section 9). */
object SegmentNaming {
    private val formatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    private val regex = Regex("""^cam(\d+)_(\d{8}_\d{6})\.ts$""")

    data class Parsed(val cameraId: Long, val startMillis: Long)

    /** ffmpeg strftime pattern for the segment muxer. */
    fun ffmpegPattern(dir: File, cameraId: Long): String =
        File(dir, "cam${cameraId}_%Y%m%d_%H%M%S.ts").path

    fun parse(fileName: String, zone: ZoneId): Parsed? {
        val m = regex.matchEntire(fileName) ?: return null
        return try {
            val start = LocalDateTime.parse(m.groupValues[2], formatter).atZone(zone).toInstant().toEpochMilli()
            Parsed(m.groupValues[1].toLong(), start)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun finalName(cameraId: Long, startMillis: Long, partIndex: Int, zone: ZoneId): String {
        val stamp = formatter.format(java.time.Instant.ofEpochMilli(startMillis).atZone(zone))
        return "cam${cameraId}_${stamp}_p$partIndex.mp4"
    }
}
