package com.dparadox.bondcam.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EventDao {

    @Insert
    suspend fun insert(event: EventEntity): Long

    @Query("SELECT * FROM events ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<EventEntity>>

    @Query("SELECT COUNT(*) FROM events WHERE acknowledged = 0")
    fun observeUnacknowledgedCount(): Flow<Int>

    @Query("UPDATE events SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledge(id: Long)

    @Query("UPDATE events SET acknowledged = 1 WHERE acknowledged = 0")
    suspend fun acknowledgeAll()
}
