package com.dparadox.bondcam.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.core.model.DeviceRole
import com.dparadox.bondcam.core.model.ThemeMode
import com.dparadox.bondcam.core.model.TopicStrategy
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** Non-secret settings only. Credentials, tokens and keys go through :core:security. */
class SettingsDataStore(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { it.toSettings() }

    /** Atomic read-modify-write of the whole settings object. */
    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    suspend fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }
    suspend fun setDynamicColor(enabled: Boolean) = update { it.copy(dynamicColor = enabled) }
    suspend fun setReduceMotion(enabled: Boolean) = update { it.copy(reduceMotion = enabled) }
    suspend fun setLegalNoticeAcceptedVersion(version: Int) = update { it.copy(legalNoticeAcceptedVersion = version) }

    private object K {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val LEGAL = intPreferencesKey("legal_notice_version")
        val SEGMENT_MIN = intPreferencesKey("segment_minutes")
        val RECORDING_ENABLED = booleanPreferencesKey("recording_enabled")
        val AUTO_START = booleanPreferencesKey("auto_start_on_boot")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        val MIN_BATTERY = intPreferencesKey("min_battery_percent")
        val PARALLELISM = intPreferencesKey("upload_parallelism")
        val HEVC_DOC = booleanPreferencesKey("send_hevc_as_document")
        val COMPRESS = booleanPreferencesKey("compress_uploads")
        val DELETE_AFTER_UPLOAD = booleanPreferencesKey("delete_after_upload")
        val PREFER_SD = booleanPreferencesKey("prefer_sd_card")
        val SD_FALLBACK = booleanPreferencesKey("sd_fallback_internal")
        val MAX_LOCAL_GB = intPreferencesKey("max_local_usage_gb")
        val WARN_PERCENT = intPreferencesKey("storage_warn_percent")
        val TOPIC_STRATEGY = stringPreferencesKey("topic_strategy")
        /** Set once the saved topic choice has been through the move to "one topic per day for all cameras". */
        val TOPIC_ALL_CAMERAS_V1 = booleanPreferencesKey("topic_all_cameras_v1")
        val PRIMARY_ID = longPreferencesKey("primary_chat_id")
        val PRIMARY_TITLE = stringPreferencesKey("primary_chat_title")
        val BACKUP_ID = longPreferencesKey("backup_chat_id")
        val BACKUP_TITLE = stringPreferencesKey("backup_chat_title")
        val RISK_ACK = booleanPreferencesKey("telegram_risk_ack")
        val ROLE = stringPreferencesKey("device_role")
        val HEARTBEAT_MIN = intPreferencesKey("heartbeat_minutes")
        val STREAM_LAN = booleanPreferencesKey("stream_on_lan")
        val LAST_ORIG = longPreferencesKey("last_original_bytes")
        val LAST_COMP = longPreferencesKey("last_compressed_bytes")
        val STATUS_MSG = longPreferencesKey("status_message_id")
        val LAST_EXPORT = stringPreferencesKey("last_db_export_date")
        val BACKUP_VIA_BOT = booleanPreferencesKey("backup_via_bot")
        val BOT_USERNAME = stringPreferencesKey("bot_username")
        val LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC = booleanPreferencesKey("biometric_enabled")
        val LOCK_TIMEOUT = intPreferencesKey("lock_timeout_seconds")
        val SECURE_SCREEN = booleanPreferencesKey("secure_screen")
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = this[K.THEME]?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: d.themeMode,
            dynamicColor = this[K.DYNAMIC] ?: d.dynamicColor,
            reduceMotion = this[K.REDUCE_MOTION] ?: d.reduceMotion,
            legalNoticeAcceptedVersion = this[K.LEGAL] ?: d.legalNoticeAcceptedVersion,
            segmentMinutes = this[K.SEGMENT_MIN] ?: d.segmentMinutes,
            recordingEnabled = this[K.RECORDING_ENABLED] ?: d.recordingEnabled,
            autoStartOnBoot = this[K.AUTO_START] ?: d.autoStartOnBoot,
            wifiOnly = this[K.WIFI_ONLY] ?: d.wifiOnly,
            chargingOnly = this[K.CHARGING_ONLY] ?: d.chargingOnly,
            minBatteryPercent = this[K.MIN_BATTERY] ?: d.minBatteryPercent,
            uploadParallelism = this[K.PARALLELISM] ?: d.uploadParallelism,
            sendHevcAsDocument = this[K.HEVC_DOC] ?: d.sendHevcAsDocument,
            compressUploads = this[K.COMPRESS] ?: d.compressUploads,
            deleteAfterUpload = this[K.DELETE_AFTER_UPLOAD] ?: d.deleteAfterUpload,
            preferSdCard = this[K.PREFER_SD] ?: d.preferSdCard,
            sdFallbackToInternal = this[K.SD_FALLBACK] ?: d.sdFallbackToInternal,
            maxLocalUsageGb = this[K.MAX_LOCAL_GB] ?: d.maxLocalUsageGb,
            storageWarnPercent = this[K.WARN_PERCENT] ?: d.storageWarnPercent,
            topicStrategy = (this[K.TOPIC_STRATEGY]?.let { n -> TopicStrategy.entries.firstOrNull { it.name == n } } ?: d.topicStrategy)
                // "One topic per camera per day" was the old default. Until the choice has been saved once under this
                // version, it counts as the default and becomes one topic per day for all cameras. A later explicit pick stays.
                .let { saved -> if (this[K.TOPIC_ALL_CAMERAS_V1] != true && saved == TopicStrategy.CAMERA_DAY) TopicStrategy.DAY_ALL_CAMERAS else saved },
            primaryChatId = this[K.PRIMARY_ID] ?: d.primaryChatId,
            primaryChatTitle = this[K.PRIMARY_TITLE] ?: d.primaryChatTitle,
            backupChatId = this[K.BACKUP_ID] ?: d.backupChatId,
            backupChatTitle = this[K.BACKUP_TITLE] ?: d.backupChatTitle,
            telegramRiskAcknowledged = this[K.RISK_ACK] ?: d.telegramRiskAcknowledged,
            deviceRole = this[K.ROLE]?.let { n -> DeviceRole.entries.firstOrNull { it.name == n } } ?: d.deviceRole,
            heartbeatMinutes = this[K.HEARTBEAT_MIN] ?: d.heartbeatMinutes,
            streamOnLan = this[K.STREAM_LAN] ?: d.streamOnLan,
            lastOriginalBytes = this[K.LAST_ORIG] ?: d.lastOriginalBytes,
            lastCompressedBytes = this[K.LAST_COMP] ?: d.lastCompressedBytes,
            statusMessageId = this[K.STATUS_MSG] ?: d.statusMessageId,
            lastDbExportDate = this[K.LAST_EXPORT] ?: d.lastDbExportDate,
            backupViaBot = this[K.BACKUP_VIA_BOT] ?: d.backupViaBot,
            botUsername = this[K.BOT_USERNAME] ?: d.botUsername,
            appLockEnabled = this[K.LOCK_ENABLED] ?: d.appLockEnabled,
            biometricEnabled = this[K.BIOMETRIC] ?: d.biometricEnabled,
            lockTimeoutSeconds = this[K.LOCK_TIMEOUT] ?: d.lockTimeoutSeconds,
            secureScreen = this[K.SECURE_SCREEN] ?: d.secureScreen,
        )
    }

    private fun MutablePreferences.write(s: AppSettings) {
        this[K.THEME] = s.themeMode.name
        this[K.DYNAMIC] = s.dynamicColor
        this[K.REDUCE_MOTION] = s.reduceMotion
        this[K.LEGAL] = s.legalNoticeAcceptedVersion
        this[K.SEGMENT_MIN] = s.segmentMinutes
        this[K.RECORDING_ENABLED] = s.recordingEnabled
        this[K.AUTO_START] = s.autoStartOnBoot
        this[K.WIFI_ONLY] = s.wifiOnly
        this[K.CHARGING_ONLY] = s.chargingOnly
        this[K.MIN_BATTERY] = s.minBatteryPercent
        this[K.PARALLELISM] = s.uploadParallelism
        this[K.HEVC_DOC] = s.sendHevcAsDocument
        this[K.COMPRESS] = s.compressUploads
        this[K.DELETE_AFTER_UPLOAD] = s.deleteAfterUpload
        this[K.PREFER_SD] = s.preferSdCard
        this[K.SD_FALLBACK] = s.sdFallbackToInternal
        this[K.MAX_LOCAL_GB] = s.maxLocalUsageGb
        this[K.WARN_PERCENT] = s.storageWarnPercent
        this[K.TOPIC_STRATEGY] = s.topicStrategy.name
        this[K.TOPIC_ALL_CAMERAS_V1] = true
        this[K.PRIMARY_ID] = s.primaryChatId
        this[K.PRIMARY_TITLE] = s.primaryChatTitle
        this[K.BACKUP_ID] = s.backupChatId
        this[K.BACKUP_TITLE] = s.backupChatTitle
        this[K.RISK_ACK] = s.telegramRiskAcknowledged
        this[K.ROLE] = s.deviceRole.name
        this[K.HEARTBEAT_MIN] = s.heartbeatMinutes
        this[K.STREAM_LAN] = s.streamOnLan
        this[K.LAST_ORIG] = s.lastOriginalBytes
        this[K.LAST_COMP] = s.lastCompressedBytes
        this[K.STATUS_MSG] = s.statusMessageId
        this[K.LAST_EXPORT] = s.lastDbExportDate
        this[K.BACKUP_VIA_BOT] = s.backupViaBot
        this[K.BOT_USERNAME] = s.botUsername
        this[K.LOCK_ENABLED] = s.appLockEnabled
        this[K.BIOMETRIC] = s.biometricEnabled
        this[K.LOCK_TIMEOUT] = s.lockTimeoutSeconds
        this[K.SECURE_SCREEN] = s.secureScreen
    }
}

/** Settings are low-value data, so a corrupt file is replaced with defaults instead of crashing. */
fun createSettingsDataStore(context: Context): SettingsDataStore {
    val appContext = context.applicationContext
    val store = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { appContext.preferencesDataStoreFile("bondcam_settings") },
    )
    return SettingsDataStore(store)
}
