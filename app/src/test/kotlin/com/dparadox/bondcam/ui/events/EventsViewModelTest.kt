package com.dparadox.bondcam.ui.events

import app.cash.turbine.test
import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.core.testing.FakeTimeSource
import com.dparadox.bondcam.core.testing.MainDispatcherRule
import com.dparadox.bondcam.domain.AcknowledgeEventUseCase
import com.dparadox.bondcam.domain.EventRepository
import com.dparadox.bondcam.domain.ObserveEventsUseCase
import com.dparadox.bondcam.domain.RecordEventUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private class FakeEventRepository : EventRepository {
    val events = MutableStateFlow<List<Event>>(emptyList())
    val acknowledgedIds = mutableListOf<Long>()
    private var nextId = 1L

    override fun observeLatest(limit: Int): Flow<List<Event>> = events
    override fun observeUnacknowledgedCount(): Flow<Int> = events.map { list -> list.count { !it.acknowledged } }

    override suspend fun record(event: Event): Long {
        val saved = event.copy(id = nextId++)
        events.value = listOf(saved) + events.value
        return saved.id
    }

    override suspend fun acknowledge(id: Long) {
        acknowledgedIds += id
    }

    override suspend fun acknowledgeAll() = Unit
}

class EventsViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val repository = FakeEventRepository()
    private val timeSource = FakeTimeSource(now = 5_000L)
    private lateinit var viewModel: EventsViewModel

    @Before
    fun setUp() {
      viewModel = EventsViewModel(
        observeEvents = ObserveEventsUseCase(repository),
        acknowledgeEvent = AcknowledgeEventUseCase(repository),
        recordEvent = RecordEventUseCase(repository, timeSource),
      )
    }

    @Test
    fun emitsEmptyThenNewEvent() = runTest {
        viewModel.state.test {
            var item = awaitItem()
            if (item is EventsUiState.Loading) item = awaitItem()
            assertEquals(EventsUiState.Ready(emptyList()), item)

            viewModel.onRecordTestEvent("Title", "Message")

            val next = awaitItem() as EventsUiState.Ready
            assertEquals(1, next.events.size)
            assertEquals("Title", next.events.first().title)
            assertEquals(EventType.SYSTEM, next.events.first().type)
            assertEquals(EventSeverity.INFO, next.events.first().severity)
            assertEquals(5_000L, next.events.first().timestamp)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun acknowledgeForwardsToRepository() = runTest {
        viewModel.onAcknowledge(7L)
        assertTrue(repository.acknowledgedIds.contains(7L))
    }
}
