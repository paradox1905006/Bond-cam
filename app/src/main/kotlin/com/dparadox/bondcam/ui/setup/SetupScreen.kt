package com.dparadox.bondcam.ui.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dparadox.bondcam.R
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ScreenScaffold
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SetupState(
    val settings: AppSettings = AppSettings(),
    val auth: AuthState = AuthState.Idle,
    val cameraCount: Int = 0,
    val toolkit: Boolean = false,
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    settingsStore: SettingsDataStore,
    gateway: TelegramGateway,
    cameras: CameraDao,
    private val toolkit: MediaToolkit,
) : ViewModel() {
    val state: StateFlow<SetupState> = combine(settingsStore.settings, gateway.authState, cameras.observeAll()) { s, a, c ->
        SetupState(s, a, c.size, toolkit.available)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SetupState())
}

@Composable
fun SetupScreen(
    onTelegram: () -> Unit,
    onGroups: () -> Unit,
    onCameras: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel(),
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val notificationsOk = refresh >= 0 && (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    val batteryOk = refresh >= 0 && context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    ScreenScaffold(title = R.string.setup_title) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge) }
            item {
                Step(R.string.setup_notifications, R.string.setup_notifications_desc, notificationsOk, R.string.setup_allow) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            item {
                Step(R.string.setup_battery, R.string.setup_battery_desc, batteryOk, R.string.setup_open_settings) {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    refresh++
                }
            }
            item { Step(R.string.setup_ffmpeg, R.string.setup_ffmpeg_desc, st.toolkit, null) {} }
            item { Step(R.string.setup_tdlib, R.string.setup_tdlib_desc, st.auth != AuthState.NotInstalled, null) {} }
            item { Step(R.string.setup_login, R.string.setup_login_desc, st.auth == AuthState.Ready, R.string.setup_open, onTelegram) }
            item { Step(R.string.setup_groups, R.string.setup_groups_desc, st.settings.primaryConfigured && st.settings.backupConfigured, R.string.setup_open, onGroups) }
            item { Step(R.string.setup_camera, R.string.setup_camera_desc, st.cameraCount > 0, R.string.setup_open, onCameras) }
            item { Text(stringResource(R.string.setup_oem_note), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Step(title: Int, description: Int, done: Boolean, actionLabel: Int?, onAction: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(description), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(if (done) R.string.setup_done else R.string.setup_todo),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (!done && actionLabel != null) ActionButton(actionLabel, onAction)
        }
    }
}
