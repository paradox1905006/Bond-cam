package com.dparadox.bondcam.ui.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dparadox.bondcam.BuildConfig
import com.dparadox.bondcam.R
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.SignalWifi4Bar
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.text.style.TextAlign
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import com.dparadox.bondcam.core.common.LogBuffer
import com.dparadox.bondcam.ui.components.NoteBox
import com.dparadox.bondcam.ui.components.ProtoCard
import com.dparadox.bondcam.ui.components.ProtoSwitch
import com.dparadox.bondcam.ui.components.SectionLabel
import com.dparadox.bondcam.ui.components.SegmentedControl
import com.dparadox.bondcam.ui.components.SettingsRow
import com.dparadox.bondcam.ui.components.StatusPill
import com.dparadox.bondcam.ui.components.TabHeader
import com.dparadox.bondcam.ui.components.formatBytes
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.AuthState
import com.dparadox.bondcam.core.model.DeviceRole
import com.dparadox.bondcam.core.model.ThemeMode
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ChoiceRow
import com.dparadox.bondcam.ui.components.NavRow
import com.dparadox.bondcam.ui.components.RadioRow
import com.dparadox.bondcam.ui.components.ScreenScaffold
import com.dparadox.bondcam.ui.components.SectionTitle
import com.dparadox.bondcam.ui.components.SwitchRow

/** The detail pages behind the Settings list. One page per topic keeps every page short. */
enum class SettingsSection(@StringRes val titleRes: Int) {
    RECORDING(R.string.settings_recording),
    STORAGE(R.string.settings_storage),
    NETWORK(R.string.settings_network),
    DEVICE(R.string.settings_role),
    SECURITY(R.string.settings_security),
    APPEARANCE(R.string.settings_theme),
}

/** Settings home: a short grouped list. Each row says what it holds and shows its current value. */
@Composable
fun SettingsScreen(
    onTelegram: () -> Unit,
    onGroups: () -> Unit,
    onBot: () -> Unit,
    onBackup: () -> Unit,
    onDownloads: () -> Unit,
    onDiagnostics: () -> Unit,
    onLogs: () -> Unit,
    onSetup: () -> Unit,
    onQueue: () -> Unit,
    onSection: (SettingsSection) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    val loginSummary = stringResource(if (auth == AuthState.Ready) R.string.sum_logged_in else R.string.sum_not_logged_in)
    val groupsSummary = if (s.primaryConfigured || s.backupConfigured) {
        stringResource(R.string.groups_selected, s.primaryChatTitle.ifEmpty { "-" }, s.backupChatTitle.ifEmpty { "-" })
    } else stringResource(R.string.sum_not_set)
    val botSummary = stringResource(if (s.backupViaBot) R.string.sum_on else R.string.sum_off)
    val backupSummary = if (s.lastDbExportDate.isNotEmpty()) stringResource(R.string.settings_db_saved, s.lastDbExportDate) else stringResource(R.string.settings_db_not_saved)
    val themeModes = ThemeMode.entries
    val roles = listOf(DeviceRole.RECORDER, DeviceRole.VIEWER)

    Column(Modifier.fillMaxSize().background(scheme.background)) {
        TabHeader(stringResource(R.string.nav_settings), stringResource(R.string.settings_sub))
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SectionLabel(stringResource(R.string.settings_group_telegram))
            ProtoCard(Modifier.fillMaxWidth()) {
                SettingsRow(Icons.Outlined.Send, BondStatusColors.Healthy, stringResource(R.string.settings_open_login), loginSummary, onClick = onTelegram, divider = false)
                SettingsRow(Icons.Outlined.Groups, scheme.primary, stringResource(R.string.settings_open_groups), groupsSummary, onClick = onGroups)
                SettingsRow(Icons.Outlined.SmartToy, BondStatusColors.Warning, stringResource(R.string.settings_open_bot), botSummary, onClick = onBot)
                SettingsRow(Icons.Outlined.Storage, scheme.primary, stringResource(R.string.settings_open_backup), backupSummary, onClick = onBackup)
                SettingsRow(Icons.Outlined.CloudUpload, scheme.primary, stringResource(R.string.settings_open_queue), stringResource(R.string.settings_queue_sub), onClick = onQueue)
                SettingsRow(
                    Icons.Outlined.MonitorHeart, BondStatusColors.Healthy, stringResource(R.string.settings_heartbeat),
                    stringResource(R.string.settings_heartbeat_sub, s.heartbeatMinutes), onClick = { onSection(SettingsSection.DEVICE) },
                )
            }

            SectionLabel(stringResource(R.string.settings_group_recording))
            ProtoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Timer, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
                        Text(stringResource(R.string.settings_segment), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        StatusPill(stringResource(R.string.settings_videos_per_day, 1440 / s.segmentMinutes.coerceAtLeast(1)), scheme.primary, scheme.primaryContainer)
                    }
                    val segs = listOf(15, 30, 45, 60)
                    SegmentedControl(segs.map { stringResource(R.string.seg_minutes, it) }, segs.indexOf(s.segmentMinutes), { i -> viewModel.update { it.copy(segmentMinutes = segs[i]) } })
                    NoteBox(
                        stringResource(R.string.settings_segment_safety, s.segmentMinutes + 2),
                        Icons.Outlined.Info, scheme.onSurfaceVariant,
                    )
                }
                SettingsRow(
                    Icons.Outlined.Compress, scheme.primary, stringResource(R.string.settings_compress),
                    if (s.lastOriginalBytes > 0 && s.lastCompressedBytes > 0) stringResource(R.string.settings_compress_latest, formatBytes(s.lastOriginalBytes), formatBytes(s.lastCompressedBytes))
                    else stringResource(R.string.settings_compress_short),
                    trailing = { ProtoSwitch(s.compressUploads) { v -> viewModel.update { it.copy(compressUploads = v) } } },
                )
                SettingsRow(
                    Icons.Outlined.CleaningServices, scheme.onSurfaceVariant, stringResource(R.string.settings_delete_after_upload),
                    stringResource(if (s.deleteAfterUpload) R.string.settings_cleanup_on else R.string.settings_cleanup_off),
                    trailing = { ProtoSwitch(s.deleteAfterUpload) { v -> viewModel.update { it.copy(deleteAfterUpload = v) } } },
                )
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    NoteBox(
                        stringResource(R.string.settings_delete_after_upload_summary), Icons.Outlined.WarningAmber, BondStatusColors.Warning,
                        title = stringResource(R.string.settings_cleanup_warning_title),
                    )
                }
                SettingsRow(
                    Icons.Outlined.PowerSettingsNew, scheme.primary, stringResource(R.string.settings_boot), stringResource(R.string.settings_boot_sub),
                    trailing = { ProtoSwitch(s.autoStartOnBoot) { v -> viewModel.update { it.copy(autoStartOnBoot = v) } } },
                )
                SettingsRow(
                    Icons.Outlined.Wifi, scheme.primary, stringResource(R.string.settings_wifi_only), stringResource(R.string.settings_wifi_only_sub),
                    trailing = { ProtoSwitch(s.wifiOnly) { v -> viewModel.update { it.copy(wifiOnly = v) } } },
                )
            }

            SectionLabel(stringResource(R.string.settings_group_app))
            ProtoCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Palette, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
                        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleSmall)
                    }
                    SegmentedControl(themeModes.map { stringResource(themeSegmentRes(it)) }, themeModes.indexOf(s.themeMode), { i -> viewModel.update { it.copy(themeMode = themeModes[i]) } })
                }
                SettingsRow(
                    Icons.Outlined.AutoAwesome, scheme.primary, stringResource(R.string.settings_dynamic_color), stringResource(R.string.settings_dynamic_color_sub),
                    trailing = { ProtoSwitch(s.dynamicColor) { v -> viewModel.update { it.copy(dynamicColor = v) } } },
                )
                SettingsRow(
                    Icons.Outlined.FlashOn, scheme.primary, stringResource(R.string.settings_reduce_motion), stringResource(R.string.settings_reduce_motion_sub),
                    trailing = { ProtoSwitch(s.reduceMotion) { v -> viewModel.update { it.copy(reduceMotion = v) } } },
                )
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.settings_role), style = MaterialTheme.typography.titleSmall)
                    SegmentedControl(
                        listOf(stringResource(R.string.role_recorder_label), stringResource(R.string.role_viewer_label)),
                        roles.indexOf(s.deviceRole), { i -> viewModel.update { it.copy(deviceRole = roles[i]) } },
                    )
                    Text(
                        stringResource(if (s.deviceRole == DeviceRole.RECORDER) R.string.role_recorder_desc else R.string.role_viewer_desc),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
                SettingsRow(
                    Icons.Outlined.Lock, scheme.primary, stringResource(R.string.settings_security),
                    stringResource(if (s.appLockEnabled) R.string.sum_lock_on else R.string.sum_lock_off),
                    onClick = { onSection(SettingsSection.SECURITY) },
                )
            }

            SectionLabel(stringResource(R.string.settings_group_stream))
            ProtoCard(Modifier.fillMaxWidth()) {
                SettingsRow(
                    Icons.Outlined.Cast, scheme.primary, stringResource(R.string.settings_stream_lan), stringResource(R.string.settings_stream_lan_sub),
                    divider = false,
                    trailing = { ProtoSwitch(s.streamOnLan) { v -> viewModel.update { it.copy(streamOnLan = v) } } },
                )
            }

            SectionLabel(stringResource(R.string.settings_more))
            ProtoCard(Modifier.fillMaxWidth()) {
                SettingsRow(Icons.Outlined.SdStorage, scheme.primary, stringResource(R.string.settings_storage), stringResource(if (s.preferSdCard) R.string.sum_sd_first else R.string.sum_internal), onClick = { onSection(SettingsSection.STORAGE) }, divider = false)
                SettingsRow(Icons.Outlined.SignalWifi4Bar, scheme.primary, stringResource(R.string.settings_network), stringResource(if (s.wifiOnly) R.string.sum_wifi_only else R.string.sum_any_network), onClick = { onSection(SettingsSection.NETWORK) })
                SettingsRow(Icons.Outlined.Videocam, scheme.primary, stringResource(R.string.settings_recording), stringResource(R.string.sum_minutes_files, s.segmentMinutes), onClick = { onSection(SettingsSection.RECORDING) })
                SettingsRow(Icons.Outlined.Download, scheme.primary, stringResource(R.string.settings_open_downloads), null, onClick = onDownloads)
            }

            SectionLabel(stringResource(R.string.settings_tools))
            ProtoCard(Modifier.fillMaxWidth()) {
                SettingsRow(Icons.Outlined.Checklist, scheme.primary, stringResource(R.string.settings_open_setup), stringResource(R.string.settings_setup_sub), onClick = onSetup, divider = false)
                SettingsRow(Icons.Outlined.Speed, scheme.primary, stringResource(R.string.settings_open_diagnostics), stringResource(R.string.settings_diagnostics_sub), onClick = onDiagnostics)
                SettingsRow(Icons.Outlined.Description, scheme.primary, stringResource(R.string.settings_open_log), stringResource(R.string.settings_log_sub, LogBuffer.snapshot().size), onClick = onLogs)
            }
            Text(
                stringResource(R.string.settings_footer, BuildConfig.VERSION_NAME),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun SettingsSectionScreen(section: SettingsSection, viewModel: SettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    ScreenScaffold(title = section.titleRes) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (section) {
                SettingsSection.RECORDING -> RecordingSection(s, viewModel)
                SettingsSection.STORAGE -> StorageSection(s, viewModel)
                SettingsSection.NETWORK -> NetworkSection(s, viewModel)
                SettingsSection.DEVICE -> DeviceSection(s, viewModel)
                SettingsSection.SECURITY -> SecuritySection(s, viewModel)
                SettingsSection.APPEARANCE -> AppearanceSection(s, viewModel)
            }
        }
    }
}

@Composable
private fun minutesOptions(values: List<Int>): List<Pair<String, Int>> =
    values.map { stringResource(R.string.settings_minutes, it) to it }

@Composable
private fun RecordingSection(s: AppSettings, vm: SettingsViewModel) {
    ChoiceRow(R.string.settings_segment, minutesOptions(listOf(15, 30, 45, 60)), s.segmentMinutes, { m -> vm.update { it.copy(segmentMinutes = m) } })
    SwitchRow(R.string.settings_boot, s.autoStartOnBoot, { v -> vm.update { it.copy(autoStartOnBoot = v) } })
    SwitchRow(R.string.settings_hevc_doc, s.sendHevcAsDocument, { v -> vm.update { it.copy(sendHevcAsDocument = v) } }, summary = R.string.settings_hevc_doc_summary)
    SwitchRow(R.string.settings_compress, s.compressUploads, { v -> vm.update { it.copy(compressUploads = v) } }, summary = R.string.settings_compress_summary)
}

@Composable
private fun StorageSection(s: AppSettings, vm: SettingsViewModel) {
    val access = rememberPublicStorageAccess()
    val info: StorageInfoViewModel = hiltViewModel()
    val folder = remember(s, access.granted) { info.folderPath(s) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.storage_folder_title), style = MaterialTheme.typography.titleSmall)
        SelectionContainer {
            Text(folder ?: stringResource(R.string.storage_folder_none), style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            stringResource(if (access.granted) R.string.storage_visible_on else R.string.storage_visible_off),
            style = MaterialTheme.typography.bodySmall,
        )
        if (!access.granted) ActionButton(R.string.storage_allow_access, access.request, modifier = Modifier.fillMaxWidth())
    }
    SwitchRow(R.string.settings_delete_after_upload, s.deleteAfterUpload, { v -> vm.update { it.copy(deleteAfterUpload = v) } }, summary = R.string.settings_delete_after_upload_summary)
    SwitchRow(R.string.settings_prefer_sd, s.preferSdCard, { v -> vm.update { it.copy(preferSdCard = v) } })
    SwitchRow(
        R.string.settings_sd_fallback, s.sdFallbackToInternal, { v -> vm.update { it.copy(sdFallbackToInternal = v) } },
        summary = R.string.settings_sd_fallback_summary, enabled = s.preferSdCard,
    )
}

@Composable
private fun NetworkSection(s: AppSettings, vm: SettingsViewModel) {
    SwitchRow(R.string.settings_wifi_only, s.wifiOnly, { v -> vm.update { it.copy(wifiOnly = v) } })
    SwitchRow(R.string.settings_charging_only, s.chargingOnly, { v -> vm.update { it.copy(chargingOnly = v) } })
    ChoiceRow(
        R.string.settings_parallel,
        listOf(stringResource(R.string.settings_parallel_1) to 1, stringResource(R.string.settings_parallel_2) to 2),
        s.uploadParallelism, { n -> vm.update { it.copy(uploadParallelism = n) } },
        hint = R.string.settings_restart_note,
    )
}

@Composable
private fun DeviceSection(s: AppSettings, vm: SettingsViewModel) {
    RadioRow(stringResource(R.string.role_recorder), s.deviceRole == DeviceRole.RECORDER) { vm.update { it.copy(deviceRole = DeviceRole.RECORDER) } }
    RadioRow(stringResource(R.string.role_viewer), s.deviceRole == DeviceRole.VIEWER) { vm.update { it.copy(deviceRole = DeviceRole.VIEWER) } }
    Text(
        stringResource(R.string.settings_role_note), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ChoiceRow(R.string.settings_heartbeat, minutesOptions(listOf(5, 10, 30, 60)), s.heartbeatMinutes, { m -> vm.update { it.copy(heartbeatMinutes = m) } }, hint = R.string.settings_restart_note)
}

@Composable
private fun SecuritySection(s: AppSettings, vm: SettingsViewModel) {
    var pin by remember { mutableStateOf("") }
    SwitchRow(R.string.settings_secure_screen, s.secureScreen, { v -> vm.update { it.copy(secureScreen = v) } }, summary = R.string.settings_secure_screen_summary)
    if (!s.appLockEnabled) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                pin, { pin = it.filter(Char::isDigit).take(12) }, label = { Text(stringResource(R.string.settings_new_pin)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            ActionButton(R.string.settings_enable_lock, { vm.enableLock(pin); pin = "" }, enabled = pin.length >= 4)
        }
    } else {
        SwitchRow(R.string.settings_biometric, s.biometricEnabled, { v -> vm.update { it.copy(biometricEnabled = v) } })
        ChoiceRow(
            R.string.settings_lock_timeout,
            listOf(
                stringResource(R.string.settings_lock_immediately) to 0,
                stringResource(R.string.settings_minutes, 1) to 60,
                stringResource(R.string.settings_minutes, 5) to 300,
            ),
            s.lockTimeoutSeconds, { sec -> vm.update { it.copy(lockTimeoutSeconds = sec) } },
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { ActionButton(R.string.settings_disable_lock, vm::disableLock, primary = false) }
    }
}

@Composable
private fun AppearanceSection(s: AppSettings, vm: SettingsViewModel) {
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ThemeMode.entries.forEach { mode ->
        RadioRow(stringResource(themeLabelRes(mode)), s.themeMode == mode) { vm.setThemeMode(mode) }
    }
    SwitchRow(
        R.string.settings_dynamic_color, s.dynamicColor && dynamicSupported, { v -> vm.update { it.copy(dynamicColor = v) } },
        summary = if (dynamicSupported) null else R.string.settings_dynamic_color_summary, enabled = dynamicSupported,
    )
    SwitchRow(R.string.settings_reduce_motion, s.reduceMotion, { v -> vm.update { it.copy(reduceMotion = v) } })
}

/** Short labels for the segmented theme bar (the long names stay for the list in the Appearance section). */
private fun themeSegmentRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.seg_theme_system
    ThemeMode.LIGHT -> R.string.seg_theme_light
    ThemeMode.DARK -> R.string.seg_theme_dark
    ThemeMode.AMOLED -> R.string.seg_theme_amoled
}

private fun themeLabelRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
    ThemeMode.AMOLED -> R.string.theme_amoled
}
