package com.dparadox.bondcam.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LogBufferTest {

    @Before
    fun reset() = LogBuffer.clear()

    @Test
    fun keepsOnlyTheNewestLines() {
        repeat(LogBuffer.CAPACITY + 10) { LogBuffer.add(4, "T", "line $it", timeMillis = 0L) }
        val all = LogBuffer.snapshot()
        assertEquals(LogBuffer.CAPACITY, all.size)
        assertEquals("line 10", all.first().message)
        assertEquals("line ${LogBuffer.CAPACITY + 9}", all.last().message)
    }

    @Test
    fun clearEmptiesAndChangesVersion() {
        LogBuffer.add(4, "T", "a")
        val before = LogBuffer.version.value
        LogBuffer.clear()
        assertTrue(LogBuffer.snapshot().isEmpty())
        assertTrue(LogBuffer.version.value != before)
    }

    @Test
    fun cutsVeryLongMessages() {
        LogBuffer.add(4, "T", "x".repeat(20_000))
        assertTrue(LogBuffer.snapshot().single().message.length < 6100)
    }
}
