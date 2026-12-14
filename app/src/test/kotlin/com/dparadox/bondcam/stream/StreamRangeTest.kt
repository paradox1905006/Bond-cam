package com.dparadox.bondcam.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamRangeTest {
    private val size = 1_000L

    @Test fun noHeaderMeansWholeFile() = assertEquals(RangeResult.Full, StreamRange.parse(null, size))

    @Test fun fromStartToEnd() = assertEquals(RangeResult.Part(0, 999), StreamRange.parse("bytes=0-", size))

    @Test fun closedRange() = assertEquals(RangeResult.Part(100, 199), StreamRange.parse("bytes=100-199", size))

    @Test fun endBeyondTheFileIsClipped() = assertEquals(RangeResult.Part(900, 999), StreamRange.parse("bytes=900-5000", size))

    @Test fun lastBytes() = assertEquals(RangeResult.Part(950, 999), StreamRange.parse("bytes=-50", size))

    @Test fun lastBytesLongerThanTheFileGivesTheWholeFile() = assertEquals(RangeResult.Part(0, 999), StreamRange.parse("bytes=-5000", size))

    @Test fun startPastTheEndIsUnsatisfiable() = assertEquals(RangeResult.Unsatisfiable, StreamRange.parse("bytes=1000-", size))

    @Test fun backwardsRangeIsUnsatisfiable() = assertEquals(RangeResult.Unsatisfiable, StreamRange.parse("bytes=500-100", size))

    @Test fun severalRangesAreIgnored() = assertEquals(RangeResult.Full, StreamRange.parse("bytes=0-10,20-30", size))

    @Test fun otherUnitsAreIgnored() = assertEquals(RangeResult.Full, StreamRange.parse("items=0-10", size))
}
