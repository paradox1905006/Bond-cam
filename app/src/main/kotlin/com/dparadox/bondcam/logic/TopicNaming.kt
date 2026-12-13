package com.dparadox.bondcam.logic

import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TopicStrategy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Topic keys and names for Telegram forum topics (spec section 14). */
object TopicNaming {
    private val day = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val month = DateTimeFormatter.ofPattern("yyyy-MM")
    const val DATABASE_TOPIC_NAME = "BondCam Database"
    const val STATUS_TOPIC_NAME = "BondCam Status"
    const val ALL_CAMERAS = "All cameras"

    /** Camera id used inside keys: 0 when the strategy shares a topic between cameras. */
    fun keyCameraId(strategy: TopicStrategy, cameraId: Long): Long =
        if (strategy == TopicStrategy.DAY_ALL_CAMERAS) 0L else cameraId

    fun bucket(strategy: TopicStrategy, startMillis: Long, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(startMillis).atZone(zone)
        return when (strategy) {
            TopicStrategy.CAMERA_DAY, TopicStrategy.DAY_ALL_CAMERAS -> day.format(t)
            TopicStrategy.CAMERA_MONTH -> month.format(t)
            TopicStrategy.CAMERA_PERMANENT -> "permanent"
        }
    }

    fun key(role: TopicRole, chatId: Long, cameraId: Long, bucket: String): String =
        "${role.name}|$chatId|$cameraId|$bucket"

    fun serviceKey(role: TopicRole, chatId: Long): String = "${role.name}|$chatId|0|service"

    fun name(strategy: TopicStrategy, cameraName: String, startMillis: Long, zone: ZoneId): String {
        val t = Instant.ofEpochMilli(startMillis).atZone(zone)
        return when (strategy) {
            TopicStrategy.CAMERA_DAY -> "${day.format(t)} \u2022 $cameraName"
            TopicStrategy.CAMERA_MONTH -> "${month.format(t)} \u2022 $cameraName"
            TopicStrategy.DAY_ALL_CAMERAS -> "${day.format(t)} \u2022 $ALL_CAMERAS"
            TopicStrategy.CAMERA_PERMANENT -> cameraName
        }
    }

    fun estimatedTopicsPerYear(strategy: TopicStrategy, cameraCount: Int): Int = when (strategy) {
        TopicStrategy.DAY_ALL_CAMERAS -> strategy.topicsPerYearPerCamera
        else -> strategy.topicsPerYearPerCamera * cameraCount.coerceAtLeast(1)
    }
}
