package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.model.TelegramException
import com.dparadox.bondcam.core.testing.FakeTelegramGateway
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RateLimitedGatewayTest {

    private fun TestScope.virtualTime() = object : TimeSource {
        override fun nowMillis(): Long = currentTime
        override fun zoneId(): ZoneId = ZoneOffset.UTC
    }

    @Test
    fun floodWaitDelaysAndRetries() = runTest {
        val fake = FakeTelegramGateway()
        fake.failNext(TelegramException.FloodWait(5))
        val gateway = RateLimitedGateway(fake, virtualTime())

        val id = gateway.sendText(1, 0, "hello").messageId

        assertTrue(id > 0)
        assertTrue("waited at least the flood wait", currentTime >= 5_000)
        assertEquals(listOf("sendText", "sendText"), fake.calls)
    }

    @Test
    fun floodWaitBlocksOtherCallersGlobally() = runTest {
        val fake = FakeTelegramGateway()
        fake.failNext(TelegramException.FloodWait(10))
        val gateway = RateLimitedGateway(fake, virtualTime())

        val first = async { gateway.sendText(1, 0, "a") }
        val second = async { gateway.messageExists(1, 1) }
        first.await()
        second.await()

        assertTrue("second caller also waited out the flood wait", currentTime >= 10_000)
    }

    @Test
    fun givesUpAfterMaxAttempts() = runTest {
        val fake = FakeTelegramGateway()
        repeat(3) { fake.failNext(TelegramException.FloodWait(1)) }
        val gateway = RateLimitedGateway(fake, virtualTime(), maxAttempts = 3)
        var thrown: Throwable? = null
        try { gateway.sendText(1, 0, "x") } catch (e: TelegramException.FloodWait) { thrown = e }
        assertTrue(thrown is TelegramException.FloodWait)
    }
}
