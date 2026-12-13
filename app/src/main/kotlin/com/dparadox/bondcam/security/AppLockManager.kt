package com.dparadox.bondcam.security

import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.security.PinHasher
import com.dparadox.bondcam.core.security.SecretStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * App lock with a PIN (PBKDF2) and optional biometrics. The PIN hash lives in the encrypted
 * secret store. Locking happens on cold start and after the app has been in the background longer
 * than the configured timeout. Status: implemented; wrong-PIN attempts get an increasing delay.
 */
@Singleton
class AppLockManager @Inject constructor(
    private val secrets: SecretStore,
    private val settingsStore: SettingsDataStore,
) {
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked

    private var backgroundedAt = 0L
    private var failures = 0
    private var blockedUntil = 0L

    fun isPinSet(): Boolean = secrets.contains(PIN_NAME)

    suspend fun refreshOnStart() {
        _locked.value = settingsStore.settings.first().appLockEnabled && isPinSet()
    }

    suspend fun onBackgrounded(nowElapsed: Long) { backgroundedAt = nowElapsed }

    suspend fun onForegrounded(nowElapsed: Long) {
        val s = settingsStore.settings.first()
        if (!s.appLockEnabled || !isPinSet()) { _locked.value = false; return }
        if (backgroundedAt != 0L && nowElapsed - backgroundedAt >= s.lockTimeoutSeconds * 1000L) _locked.value = true
    }

    fun setPin(pin: String) { secrets.put(PIN_NAME, PinHasher.hash(pin.toCharArray())) }

    fun clearPin() { secrets.remove(PIN_NAME); _locked.value = false }

    /** Returns remaining wait in milliseconds when throttled, or 0 when the attempt was processed. */
    fun verify(pin: String, nowElapsed: Long): VerifyResult {
        if (nowElapsed < blockedUntil) return VerifyResult.Throttled(blockedUntil - nowElapsed)
        val stored = runCatching { secrets.get(PIN_NAME) }.getOrNull() ?: return VerifyResult.Wrong
        return if (PinHasher.verify(pin.toCharArray(), stored)) {
            failures = 0
            _locked.value = false
            VerifyResult.Success
        } else {
            failures++
            if (failures >= 3) blockedUntil = nowElapsed + minOf(30_000L * (failures - 2), 5 * 60_000L)
            VerifyResult.Wrong
        }
    }

    fun unlockWithBiometric() { failures = 0; _locked.value = false }

    sealed interface VerifyResult {
        data object Success : VerifyResult
        data object Wrong : VerifyResult
        data class Throttled(val waitMillis: Long) : VerifyResult
    }

    private companion object { const val PIN_NAME = "app_lock_pin" }
}
