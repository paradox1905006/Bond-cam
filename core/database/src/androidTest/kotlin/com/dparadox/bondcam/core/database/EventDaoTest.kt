package com.dparadox.bondcam.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EventDaoTest {

    private lateinit var db: BondCamDatabase
    private lateinit var dao: EventDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BondCamDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = db.eventDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(title: String, timestamp: Long) = EventEntity(
        eventType = "SYSTEM",
        severity = "INFO",
        cameraId = null,
        recordingFileId = null,
        title = title,
        message = "message",
        metadataJson = null,
        acknowledged = false,
        timestamp = timestamp,
    )

    @Test
    fun observeLatest_returnsNewestFirst() = runTest {
        dao.insert(entity("old", 1_000))
        dao.insert(entity("new", 2_000))
        val titles = dao.observeLatest(10).first().map { it.title }
        assertEquals(listOf("new", "old"), titles)
    }

    @Test
    fun acknowledge_updatesUnacknowledgedCount() = runTest {
        val id = dao.insert(entity("a", 1_000))
        dao.insert(entity("b", 2_000))
        assertEquals(2, dao.observeUnacknowledgedCount().first())
        dao.acknowledge(id)
        assertEquals(1, dao.observeUnacknowledgedCount().first())
        dao.acknowledgeAll()
        assertEquals(0, dao.observeUnacknowledgedCount().first())
    }
}
