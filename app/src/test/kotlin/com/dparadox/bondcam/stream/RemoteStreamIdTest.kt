package com.dparadox.bondcam.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteStreamIdTest {
    @Test fun roundTripsAGroupChatId() {
        val id = remoteStreamId(-1001234567890L, 4242L)
        assertEquals("tg.-1001234567890.4242", id)
        assertEquals(-1001234567890L to 4242L, parseRemoteStreamId(id))
    }

    @Test fun normalRecordingIdsAreNotRemote() = assertNull(parseRemoteStreamId("0f7e1c2a-1111-2222-3333-444455556666"))

    @Test fun brokenIdsAreRejected() {
        assertNull(parseRemoteStreamId("tg.abc.5"))
        assertNull(parseRemoteStreamId("tg.-100.5.6"))
        assertNull(parseRemoteStreamId("tg.-100"))
    }
}
