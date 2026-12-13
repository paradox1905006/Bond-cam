package com.dparadox.bondcam.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Matches EventEntity in spec section 17. */
@Entity(
    tableName = "events",
    indices = [Index("timestamp"), Index("acknowledged")],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventType: String,
    val severity: String,
    val cameraId: Long?,
    val recordingFileId: Long?,
    val title: String,
    val message: String,
    val metadataJson: String?,
    val acknowledged: Boolean,
    val timestamp: Long,
)
