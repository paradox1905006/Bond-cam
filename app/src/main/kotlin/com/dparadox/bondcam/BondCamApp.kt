package com.dparadox.bondcam

import com.dparadox.bondcam.core.common.describe
import android.app.Application
import android.util.Log
import com.dparadox.bondcam.core.common.RedactingTree
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.EventSeverity
import com.dparadox.bondcam.core.model.EventType
import com.dparadox.bondcam.runtime.EventRaiser
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.telegram.TelegramSession
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltAndroidApp
class BondCamApp : Application() {
    @Inject lateinit var telegramSession: TelegramSession
    @Inject lateinit var telegramGateway: TelegramGateway
    @Inject lateinit var events: EventRaiser

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Release builds log warnings and above only. Every message is redacted.
        // The Log screen also keeps Info lines in release builds, so there is something to read when a problem happens.
        Timber.plant(RedactingTree(if (BuildConfig.DEBUG) Log.VERBOSE else Log.WARN, if (BuildConfig.DEBUG) Log.VERBOSE else Log.INFO))
        Timber.tag("App").i("BondCam %s started (Android %d, %s %s)", BuildConfig.VERSION_NAME, android.os.Build.VERSION.SDK_INT, android.os.Build.MANUFACTURER, android.os.Build.MODEL)
        keepTelegramConnected()
        reportTelegramSessionLoss()
    }

    /** If Telegram ends the saved login, say so in the event center instead of silently showing a login form. */
    private fun reportTelegramSessionLoss() {
        appScope.launch {
            telegramGateway.sessionLoss.collect { why ->
                if (why != null) {
                    events.raise(
                        EventType.TELEGRAM, EventSeverity.CRITICAL, "Telegram login ended",
                        why + " Log in again in Setup. Uploads wait until then; recordings stay on the phone.",
                        dedupeKey = "tg-session-lost", cooldownMs = 60_000,
                    )
                }
            }
        }
    }

    /**
     * The saved Telegram login lives in TDLib's database, but it only counts once a TDLib client has opened that
     * database. Do that at every app start (not only when the recording service runs) and again whenever the client
     * has gone idle, so the app never shows "not logged in" for a session that is still valid.
     */
    private fun keepTelegramConnected() {
        appScope.launch {
            while (isActive) {
                try {
                    if (telegramGateway.authState.value == AuthState.Idle && telegramSession.hasCredentials()) {
                        if (!telegramSession.ensureStarted()) {
                            telegramSession.startError.value?.let { why ->
                                events.raise(
                                    EventType.TELEGRAM, EventSeverity.WARNING, "Telegram could not start", why,
                                    dedupeKey = "tg-start-failed", cooldownMs = 3_600_000L,
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    Timber.w("telegram keep-alive failed: %s", e.describe())
                }
                delay(20_000)
            }
        }
    }
}
