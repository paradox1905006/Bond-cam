package com.dparadox.bondcam.core.model

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

/** How Telegram forum topics are organised (spec section 14). */
enum class TopicStrategy(val topicsPerYearPerCamera: Int) {
    CAMERA_DAY(366),
    CAMERA_MONTH(12),
    DAY_ALL_CAMERAS(366),
    CAMERA_PERMANENT(1),
}

enum class DeviceRole { RECORDER, VIEWER }

/** Non-secret user settings. Secrets never live here; see :core:security. */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val reduceMotion: Boolean = false,
    val legalNoticeAcceptedVersion: Int = 0,

    val segmentMinutes: Int = 60,
    val recordingEnabled: Boolean = false,
    val autoStartOnBoot: Boolean = true,

    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val minBatteryPercent: Int = 15,
    val uploadParallelism: Int = 1,
    val sendHevcAsDocument: Boolean = true,
    /** Re-encode each video to a smaller file before upload. The original stays on the phone. */
    val compressUploads: Boolean = false,
    /** After Telegram has the video and its SHA-256 matches the phone copy, delete the phone copy. Off by default. */
    val deleteAfterUpload: Boolean = false,

    val preferSdCard: Boolean = true,
    val sdFallbackToInternal: Boolean = true,
    val maxLocalUsageGb: Int = 0,
    val storageWarnPercent: Int = 85,

    val topicStrategy: TopicStrategy = TopicStrategy.DAY_ALL_CAMERAS,
    val primaryChatId: Long = 0,
    val primaryChatTitle: String = "",
    val backupChatId: Long = 0,
    val backupChatTitle: String = "",
    val telegramRiskAcknowledged: Boolean = false,
    /** Backup group is filled by a bot (token in the secret store) instead of the user account. */
    val backupViaBot: Boolean = false,
    val botUsername: String = "",

    val deviceRole: DeviceRole = DeviceRole.RECORDER,
    val heartbeatMinutes: Int = 10,
    /** Sizes of the most recent compressed upload (0 = none yet), shown on the dashboard and in Settings. */
    /** Let other devices on the same Wi-Fi watch recordings in a browser. Off by default. */
    val streamOnLan: Boolean = false,
    val lastOriginalBytes: Long = 0,
    val lastCompressedBytes: Long = 0,
    val statusMessageId: Long = 0,
    val lastDbExportDate: String = "",

    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = 60,
    val secureScreen: Boolean = true,
) {
    val legalNoticeAccepted: Boolean
        get() = legalNoticeAcceptedVersion >= CURRENT_LEGAL_NOTICE_VERSION

    val primaryConfigured: Boolean get() = primaryChatId != 0L
    val backupConfigured: Boolean get() = backupChatId != 0L

    companion object {
        /** Bump when the first-run legal notice text changes materially. */
        const val CURRENT_LEGAL_NOTICE_VERSION = 1
    }
}
