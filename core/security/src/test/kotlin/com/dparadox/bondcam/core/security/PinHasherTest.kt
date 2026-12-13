package com.dparadox.bondcam.core.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    @Test
    fun verifiesCorrectPinOnly() {
        val stored = PinHasher.hash("2468".toCharArray())
        assertTrue(PinHasher.verify("2468".toCharArray(), stored))
        assertFalse(PinHasher.verify("2469".toCharArray(), stored))
        assertFalse(PinHasher.verify("2468".toCharArray(), "garbage"))
    }

    @Test
    fun saltMakesHashesDifferent() {
        assertNotEquals(PinHasher.hash("1111".toCharArray()), PinHasher.hash("1111".toCharArray()))
    }
}
