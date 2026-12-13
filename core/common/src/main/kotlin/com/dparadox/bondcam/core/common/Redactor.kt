package com.dparadox.bondcam.core.common

/**
 * Removes credentials from text before it reaches logs (spec sections 2 and 31).
 * Best effort: it is a safety net, not a license to log secrets.
 */
object Redactor {
    private val rules: List<Pair<Regex, String>> = listOf(
        // user:password@ inside URLs, for example rtsp://admin:pass@host/stream
        Regex("""(?i)\b(rtsps?|https?)://[^/\s:@]+:[^/\s@]+@""") to "$1://***:***@",
        // Telegram bot token: 6-12 digits, colon, 30+ url-safe characters
        Regex("""\b\d{6,12}:[A-Za-z0-9_-]{30,}\b""") to "<bot-token>",
        // key=value style secrets
        Regex("""(?i)\b(password|passwd|pwd|token|api_hash|apihash|secret)\s*[=:]\s*\S+""") to "$1=<redacted>",
        // 32-character hex strings look like a Telegram api_hash. Longer hashes (SHA-256) are untouched.
        Regex("""\b[a-fA-F0-9]{32}\b""") to "<hex32>",
    )

    fun redact(input: String): String =
        rules.fold(input) { text, (regex, replacement) -> regex.replace(text, replacement) }
}
