package com.dparadox.bondcam.core.testing

import com.dparadox.bondcam.core.common.TimeSource
import java.time.ZoneId
import java.time.ZoneOffset

/** Deterministic clock for tests (midnight rollover, time zone and DST scenarios). */
class FakeTimeSource(
    var now: Long = 0L,
    var zone: ZoneId = ZoneOffset.UTC,
) : TimeSource {
    override fun nowMillis(): Long = now
    override fun zoneId(): ZoneId = zone
    fun advanceBy(millis: Long) {
        now += millis
    }
}
