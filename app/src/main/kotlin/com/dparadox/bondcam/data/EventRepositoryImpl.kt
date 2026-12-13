package com.dparadox.bondcam.data

import com.dparadox.bondcam.core.database.EventDao
import com.dparadox.bondcam.core.database.toEntity
import com.dparadox.bondcam.core.database.toModel
import com.dparadox.bondcam.core.model.Event
import com.dparadox.bondcam.domain.EventRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class EventRepositoryImpl @Inject constructor(private val dao: EventDao) : EventRepository {

    override fun observeLatest(limit: Int): Flow<List<Event>> =
        dao.observeLatest(limit).map { rows -> rows.map { it.toModel() } }

    override fun observeUnacknowledgedCount(): Flow<Int> = dao.observeUnacknowledgedCount()

    override suspend fun record(event: Event): Long = dao.insert(event.toEntity())

    override suspend fun acknowledge(id: Long) = dao.acknowledge(id)

    override suspend fun acknowledgeAll() = dao.acknowledgeAll()
}
