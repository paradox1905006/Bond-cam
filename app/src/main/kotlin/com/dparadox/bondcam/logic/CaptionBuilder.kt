package com.dparadox.bondcam.logic

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CaptionInfo(
    val fileId: String,
    val cameraId: Long,
    val cameraName: String,
    val startMillis: Long,
    val endMillis: Long,
    val partIndex: Int,
    val width: Int,
    val height: Int,
    val codec: String,
    val sizeBytes: Long,
    val sha256: String,
    val zone: ZoneId,
)

data class MachineLine(
    val fileId: String,
    val cameraId: Long,
    val startMillis: Long,
    val endMillis: Long,
    val partIndex: Int,
    val sha256Prefix: String,
)

/**
 * Builds Telegram captions (spec section 14). Never contains credentials, URLs or local paths.
 * The final line is machine readable so the archive can be rebuilt from Telegram history.
 */
object CaptionBuilder {
    const val VERSION_TAG = "bc1"
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val hashDay = DateTimeFormatter.ofPattern("yyyy_MM_dd")

    fun machineLine(info: CaptionInfo): String =
        listOf(
            VERSION_TAG, info.fileId, info.cameraId, info.startMillis, info.endMillis, info.partIndex,
            info.sha256.take(12),
        ).joinToString("|")

    fun parseMachineLine(text: String): MachineLine? {
        val line = text.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("$VERSION_TAG|") } ?: return null
        val p = line.split('|')
        if (p.size < 7) return null
        return try {
            MachineLine(p[1], p[2].toLong(), p[3].toLong(), p[4].toLong(), p[5].toInt(), p[6])
        } catch (e: NumberFormatException) {
            null
        }
    }

    /**
     * The hashtag word for a camera, from its saved name: "Front Gate" gives "frontgate", "Back Yard" gives "backyard".
     * Lower case, letters and digits of any script only (so names in other scripts still work), no spaces or punctuation.
     * A name with nothing usable becomes "camera<id>"; a name of digits only gets "cam" in front, because Telegram does not
     * treat a number as a hashtag.
     */
    fun cameraTag(name: String, cameraId: Long): String {
        val word = name.lowercase(Locale.ROOT).filter { ch ->
            ch.isLetterOrDigit() ||
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(ch) == Character.COMBINING_SPACING_MARK.toInt()
        }
        return when {
            word.none { it.isLetterOrDigit() } -> "camera$cameraId"
            word.all { it.isDigit() } -> "cam$word"
            else -> word
        }
    }

    fun slug(name: String): String =
        name.lowercase(Locale.ROOT).map { if (it.isLetterOrDigit() && it.code < 128) it else '_' }
            .joinToString("").trim('_').replace(Regex("_+"), "_").ifEmpty { "camera" }

    fun build(info: CaptionInfo, maxLength: Int = 1000): String {
        val machine = machineLine(info)
        val start = time.format(Instant.ofEpochMilli(info.startMillis).atZone(info.zone))
        val end = time.format(Instant.ofEpochMilli(info.endMillis).atZone(info.zone))
        val seconds = ((info.endMillis - info.startMillis) / 1000).coerceAtLeast(0)
        val duration = "%d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
        val size = "%.1f MB".format(Locale.ROOT, info.sizeBytes / 1_048_576.0)
        val tags = "#bondcam #d${hashDay.format(Instant.ofEpochMilli(info.startMillis).atZone(info.zone))}"

        // The camera hashtag sits on the first line, which is the last line to be dropped when the caption is too long.
        val full = listOf(
            "${info.cameraName} #${cameraTag(info.cameraName, info.cameraId)}",
            "Start: $start",
            "End: $end",
            "Duration: $duration",
            "Part ${info.partIndex} | ${info.width}x${info.height} | ${info.codec} | $size",
            "SHA ${info.sha256.take(8)} | ID ${info.fileId.take(8)}",
            tags,
            machine,
        )
        // Drop human-readable lines from the least important end until the caption fits.
        var lines = full
        while (lines.joinToString("\n").length > maxLength && lines.size > 2) {
            lines = lines.filterIndexed { i, _ -> i != lines.size - 2 }
        }
        val text = lines.joinToString("\n")
        return if (text.length <= maxLength) text else machine.take(maxLength)
    }
}
