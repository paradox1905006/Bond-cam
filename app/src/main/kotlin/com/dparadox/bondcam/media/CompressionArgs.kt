package com.dparadox.bondcam.media

/**
 * ffmpeg arguments for "Compress videos before upload". Several encoders are tried in order because which ones
 * exist depends on the ffmpeg build: software x264 gives the best size, the Android hardware encoder is the
 * fallback. Audio is copied untouched.
 */
internal object CompressionArgs {

    fun candidates(input: String, output: String): List<List<String>> = listOf(
        encoder(input, output, "libx264", "-preset", "veryfast", "-crf", "28", "-pix_fmt", "yuv420p"),
        encoder(input, output, "h264_mediacodec", "-b:v", "1200k"),
    )

    private fun encoder(input: String, output: String, name: String, vararg options: String): List<String> =
        listOf(
            "-hide_banner", "-loglevel", "warning", "-nostdin", "-y",
            "-i", input,
            "-map", "0:v:0", "-map", "0:a:0?",
            "-c:v", name,
        ) + options + listOf(
            "-c:a", "copy",
            "-movflags", "+faststart",
            "-f", "mp4",
            output,
        )
}
