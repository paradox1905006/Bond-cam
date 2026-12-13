package com.dparadox.bondcam.core.common

import java.time.ZoneId

/** All code reads time through this so midnight, time zone and DST tests are deterministic. */
interface TimeSource {
    fun nowMillis(): Long
    fun zoneId(): ZoneId
}

object SystemTimeSource : TimeSource {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun zoneId(): ZoneId = ZoneId.systemDefault()
}
