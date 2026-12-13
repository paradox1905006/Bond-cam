package com.dparadox.bondcam.domain

import com.dparadox.bondcam.core.model.Event
import kotlinx.coroutines.flow.Flow

interface EventRepository {
    fun observeLatest(limit: Int): Flow<List<Event>>
    fun observeUnacknowledgedCount(): Flow<Int>
    suspend fun record(event: Event): Long
    suspend fun acknowledge(id: Long)
    suspend fun acknowledgeAll()
}
