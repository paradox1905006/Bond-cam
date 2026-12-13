package com.dparadox.bondcam.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.domain.EventRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Feeds the Events tab badge with the number of events the user has not acknowledged yet. */
@HiltViewModel
class ShellViewModel @Inject constructor(events: EventRepository) : ViewModel() {
    val unreadEvents: StateFlow<Int> = events.observeUnacknowledgedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}
