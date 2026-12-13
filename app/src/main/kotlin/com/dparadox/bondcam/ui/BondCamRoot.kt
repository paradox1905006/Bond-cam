package com.dparadox.bondcam.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dparadox.bondcam.core.designsystem.BondCamTheme
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.ui.legal.LegalNoticeScreen
import com.dparadox.bondcam.ui.legal.LockScreen
import com.dparadox.bondcam.ui.shell.MainShell

@Composable
fun BondCamRoot(viewModel: RootViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locked by viewModel.locked.collectAsStateWithLifecycle()
    val settings = (state as? RootState.Ready)?.settings ?: AppSettings()

    BondCamTheme(themeMode = settings.themeMode, dynamicColor = settings.dynamicColor) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (state) {
                RootState.Loading -> Box(Modifier.fillMaxSize())
                is RootState.Ready -> when {
                    !settings.legalNoticeAccepted -> LegalNoticeScreen(onAccept = viewModel::acceptLegalNotice)
                    settings.appLockEnabled && locked -> LockScreen(
                        biometricEnabled = settings.biometricEnabled,
                        verify = viewModel::verifyPin,
                        onBiometricSuccess = viewModel::unlockWithBiometric,
                    )
                    else -> MainShell()
                }
            }
        }
    }
}
