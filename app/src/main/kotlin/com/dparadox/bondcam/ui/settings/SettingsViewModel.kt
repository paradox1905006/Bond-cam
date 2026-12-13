package com.dparadox.bondcam.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.model.ThemeMode
import com.dparadox.bondcam.security.AppLockManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsDataStore,
    private val lock: AppLockManager,
    gateway: TelegramGateway,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val auth: StateFlow<AuthState> = gateway.authState

    fun update(transform: (AppSettings) -> AppSettings) { viewModelScope.launch { store.update(transform) } }
    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun pinIsSet(): Boolean = lock.isPinSet()

    fun enableLock(pin: String) {
        lock.setPin(pin)
        update { it.copy(appLockEnabled = true) }
    }

    fun disableLock() {
        lock.clearPin()
        update { it.copy(appLockEnabled = false, biometricEnabled = false) }
    }
}
