package com.dparadox.bondcam.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.security.AppLockManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RootState {
    data object Loading : RootState
    data class Ready(val settings: AppSettings) : RootState
}

@HiltViewModel
class RootViewModel @Inject constructor(
    private val settingsStore: SettingsDataStore,
    private val lock: AppLockManager,
) : ViewModel() {

    val state: StateFlow<RootState> = settingsStore.settings
        .map<AppSettings, RootState> { RootState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RootState.Loading)

    val locked: StateFlow<Boolean> = lock.locked

    fun verifyPin(pin: String, nowElapsed: Long) = lock.verify(pin, nowElapsed)
    fun unlockWithBiometric() = lock.unlockWithBiometric()

    fun acceptLegalNotice() {
        viewModelScope.launch {
            settingsStore.setLegalNoticeAcceptedVersion(AppSettings.CURRENT_LEGAL_NOTICE_VERSION)
        }
    }
}
