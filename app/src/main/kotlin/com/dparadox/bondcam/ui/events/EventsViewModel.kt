package com.dparadox.bondcam.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.domain.AcknowledgeEventUseCase
import com.dparadox.bondcam.domain.ObserveEventsUseCase
import com.dparadox.bondcam.domain.RecordEventUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface EventsUiState {
    data object Loading : EventsUiState
    data class Ready(val events: List<Event>) : EventsUiState
}

@HiltViewModel
class EventsViewModel @Inject constructor(
    observeEvents: ObserveEventsUseCase,
    private val acknowledgeEvent: AcknowledgeEventUseCase,
    private val recordEvent: RecordEventUseCase,
) : ViewModel() {

    val state: StateFlow<EventsUiState> = observeEvents()
        .map<List<Event>, EventsUiState> { EventsUiState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventsUiState.Loading)

    fun onAcknowledge(id: Long) {
        viewModelScope.launch { acknowledgeEvent(id) }
    }

    /** Marks every event that still needs a look as seen. */
    fun onAcknowledgeAll() {
        val events = (state.value as? EventsUiState.Ready)?.events.orEmpty()
        viewModelScope.launch { events.filter { !it.acknowledged }.forEach { acknowledgeEvent(it.id) } }
    }

    /** Debug-only helper to exercise Room end to end. Text comes from string resources in the UI. */
    fun onRecordTestEvent(title: String, message: String) {
        viewModelScope.launch {
            recordEvent(EventType.SYSTEM, EventSeverity.INFO, title, message)
        }
    }
}
