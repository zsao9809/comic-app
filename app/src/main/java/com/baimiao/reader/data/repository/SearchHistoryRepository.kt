package com.baimiao.reader.data.repository

import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.SearchHistoryDao
import com.baimiao.reader.data.local.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SearchHistoryRepository(
    private val dao: SearchHistoryDao,
    private val time: TimeProvider = TimeProvider.System,
) {
    fun observeRecent(limit: Int = 8): Flow<List<String>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.query } }

    suspend fun record(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return
        dao.upsert(SearchHistoryEntity(normalized, time.nowMillis()))
        dao.trim()
    }

    suspend fun remove(query: String) = dao.delete(query)

    suspend fun clear() = dao.clear()
}
