package com.dparadox.bondcam.core.common

import android.util.Log
import timber.log.Timber

/**
 * Timber tree with credentials redacted. Writes to logcat (from [minPriority]) and to the in-memory [LogBuffer] that the
 * Log screen shows (from [bufferMinPriority]). No file or network logging.
 */
class RedactingTree(
    private val minPriority: Int = Log.VERBOSE,
    private val bufferMinPriority: Int = Log.INFO,
) : Timber.Tree() {

    override fun isLoggable(tag: String?, priority: Int): Boolean = priority >= minOf(minPriority, bufferMinPriority)

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        val body = Redactor.redact(if (t == null) message else message + "\n" + Log.getStackTraceString(t))
        val name = tag ?: DEFAULT_TAG
        if (priority >= minPriority) Log.println(priority, name, body)
        if (priority >= bufferMinPriority) LogBuffer.add(priority, name, body)
    }

    private companion object {
        const val DEFAULT_TAG = "BondCam"
    }
}
