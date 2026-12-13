package com.dparadox.bondcam.runtime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Restarts recording after a reboot or an app update when it was running before. */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject lateinit var settingsStore: SettingsDataStore
    @Inject lateinit var controller: ServiceController

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val settings = settingsStore.settings.first()
                if (settings.recordingEnabled && settings.autoStartOnBoot) controller.start()
            } finally {
                pending.finish()
            }
        }
    }
}
