package com.dparadox.bondcam.stream

/** What a request's Range header asks for, checked against the size of the file. */
internal sealed interface RangeResult {
    /** No usable Range header: send the whole file. */
    data object Full : RangeResult

    /** Send bytes [start]..[end], both included. */
    data class Part(val start: Long, val end: Long) : RangeResult

    /** The range is outside the file: answer 416. */
    data object Unsatisfiable : RangeResult
}

internal object StreamRange {
    private val single = Regex("""bytes=(\d*)-(\d*)""")

    /** Understands "bytes=a-b", "bytes=a-" and "bytes=-n". Anything else (several ranges, other units) is treated as no Range header. */
    fun parse(header: String?, size: Long): RangeResult {
        if (header == null) return RangeResult.Full
        val m = single.matchEntire(header.trim()) ?: return RangeResult.Full
        val a = m.groupValues[1]
        val b = m.groupValues[2]
        if (a.isEmpty() && b.isEmpty()) return RangeResult.Full
        if (size <= 0) return RangeResult.Unsatisfiable
        val start: Long
        val end: Long
        if (a.isEmpty()) {
            // The last n bytes.
            val n = b.toLongOrNull() ?: return RangeResult.Unsatisfiable
            if (n == 0L) return RangeResult.Unsatisfiable
            start = (size - n).coerceAtLeast(0)
            end = size - 1
        } else {
            start = a.toLongOrNull() ?: return RangeResult.Unsatisfiable
            end = if (b.isEmpty()) size - 1 else minOf(b.toLongOrNull() ?: return RangeResult.Unsatisfiable, size - 1)
        }
        return if (start >= size || start > end) RangeResult.Unsatisfiable else RangeResult.Part(start, end)
    }
}
