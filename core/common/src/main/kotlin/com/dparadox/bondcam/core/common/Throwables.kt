package com.dparadox.bondcam.core.common

/** "SocketTimeoutException: connect timed out": the class name plus the message, for log lines. Passwords are masked later by the log tree. */
fun Throwable.describe(): String = javaClass.simpleName + (message?.takeIf { it.isNotBlank() }?.let { ": " + it.take(300) } ?: "")
