package com.dparadox.bondcam.core.common

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One line of the in-app log. [message] is already redacted. */
data class LogEntry(val id: Long, val timeMillis: Long, val priority: Int, val tag: String, val message: String) {
    val levelLetter: Char
        get() = when (priority) {
            Log.VERBOSE -> 'V'
            Log.DEBUG -> 'D'
            Log.INFO -> 'I'
            Log.WARN -> 'W'
            Log.ERROR, Log.ASSERT -> 'E'
            else -> '?'
        }
}

/**
 * The last [CAPACITY] log lines, kept in memory only (gone when the app process ends, never written to a file or sent
 * anywhere). Shown on the Log screen like logcat. Messages are redacted before they get here (see [RedactingTree]).
 */
object LogBuffer {
    const val CAPACITY = 3000
    private const val MAX_MESSAGE = 6000

    private val lock = Any()
    private val ring = ArrayDeque<LogEntry>()
    private var nextId = 1L
    private val versionFlow = MutableStateFlow(0L)

    /** Changes whenever a line is added or the log is cleared; collect it and call [snapshot]. */
    val version: StateFlow<Long> get() = versionFlow

    fun add(priority: Int, tag: String, message: String, timeMillis: Long = System.currentTimeMillis()) {
        val text = if (message.length > MAX_MESSAGE) message.take(MAX_MESSAGE) + " ...(cut)" else message
        synchronized(lock) {
            ring.addLast(LogEntry(nextId++, timeMillis, priority, tag, text))
            while (ring.size > CAPACITY) ring.removeFirst()
        }
        versionFlow.value = versionFlow.value + 1
    }

    fun snapshot(): List<LogEntry> = synchronized(lock) { ring.toList() }

    fun clear() {
        synchronized(lock) { ring.clear() }
        versionFlow.value = versionFlow.value + 1
    }

    /** logcat-like text: "11-28 18:03:12.345 W/RTSP: message". */
    fun format(entry: LogEntry): String {
        val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(entry.timeMillis))
        return "$time ${entry.levelLetter}/${entry.tag}: ${entry.message}"
    }

    fun toText(entries: List<LogEntry>): String {
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
        return entries.joinToString("\n") { "${fmt.format(Date(it.timeMillis))} ${it.levelLetter}/${it.tag}: ${it.message}" }
    }
}
