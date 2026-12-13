package com.dparadox.bondcam.telegram

import com.dparadox.bondcam.core.common.describe
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.security.SecretNames
import com.dparadox.bondcam.core.security.SecretStore
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * Starts the Telegram client from credentials the user typed in. api_id and api_hash come from
 * my.telegram.org and are stored only in the encrypted secret store, never in the APK (spec section 31).
 */
@Singleton
class TelegramSession @Inject constructor(
    private val gateway: TelegramGateway,
    private val secrets: SecretStore,
) {
    fun hasCredentials(): Boolean = secrets.contains(SecretNames.TELEGRAM_API_ID) && secrets.contains(SecretNames.TELEGRAM_API_HASH)

    fun saveCredentials(apiId: Int, apiHash: String) {
        secrets.put(SecretNames.TELEGRAM_API_ID, apiId.toString())
        secrets.put(SecretNames.TELEGRAM_API_HASH, apiHash.trim())
    }

    private val startLock = Mutex()
    private val _startError = MutableStateFlow<String?>(null)

    /** Why the last start attempt failed, in plain words, or null. Shown instead of silently showing a login form. */
    val startError: StateFlow<String?> = _startError

    /** Idempotent and safe to call from several places at once. Returns false if credentials are missing or the library is not installed. */
    suspend fun ensureStarted(): Boolean = startLock.withLock {
        if (gateway.authState.value == AuthState.NotInstalled) return@withLock false
        if (!hasCredentials()) return@withLock false
        try {
            val apiId = secrets.get(SecretNames.TELEGRAM_API_ID)?.toIntOrNull() ?: return@withLock false
            val hash = secrets.get(SecretNames.TELEGRAM_API_HASH) ?: return@withLock false
            gateway.start(apiId, hash, databaseKey())
            _startError.value = null
            true
        } catch (e: Exception) {
            Timber.w("telegram start failed: %s", e.describe())
            _startError.value = "Telegram could not start (${e.javaClass.simpleName}${e.message?.let { ": $it" } ?: ""})"
            false
        }
    }

    /** Deletes the local Telegram data and its key so a fresh login can be made. The api_id and api_hash stay. */
    suspend fun resetLocalData() = startLock.withLock {
        gateway.wipeLocalSession()
        secrets.remove(SecretNames.TDLIB_DATABASE_KEY)
        _startError.value = null
    }

    /** Called only under [startLock], so two starters can never create two different keys. */
    private fun databaseKey(): String {
        secrets.get(SecretNames.TDLIB_DATABASE_KEY)?.let { return it }
        val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
        val key = Base64.getEncoder().encodeToString(bytes)
        secrets.put(SecretNames.TDLIB_DATABASE_KEY, key)
        return key
    }
}
