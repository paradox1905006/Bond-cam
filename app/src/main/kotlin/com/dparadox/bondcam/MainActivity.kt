package com.dparadox.bondcam

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.security.AppLockManager
import com.dparadox.bondcam.ui.BondCamRoot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** FragmentActivity (not just ComponentActivity) because BiometricPrompt needs one. */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var lock: AppLockManager
    @Inject lateinit var settingsStore: SettingsDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { lock.refreshOnStart() }
        lifecycleScope.launch {
            settingsStore.settings.map { it.secureScreen }.collect { secure ->
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        setContent { BondCamRoot() }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { lock.onForegrounded(SystemClock.elapsedRealtime()) }
    }

    override fun onStop() {
        lifecycleScope.launch { lock.onBackgrounded(SystemClock.elapsedRealtime()) }
        super.onStop()
    }
}
