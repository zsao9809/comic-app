package com.baimiao.reader.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.TimeProvider
import com.baimiao.reader.data.local.BaimiaoDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchHistoryRepositoryTest {
    private lateinit var database: BaimiaoDatabase
    private var now = 1_000L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            BaimiaoDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository() = SearchHistoryRepository(
        dao = database.searchHistoryDao(),
        time = TimeProvider { now++ },
    )

    @Test
    fun `record trims ignores blanks and moves repeated query to front`() = runBlocking {
        val repository = repository()

        repository.record(" 山月 ")
        repository.record("夜航")
        repository.record("   ")
        repository.record("山月")

        assertEquals(listOf("山月", "夜航"), repository.observeRecent(5).first())
    }

    @Test
    fun `history persists across repository instances and trims to twenty entries`() = runBlocking {
        val first = repository()
        repeat(25) { index -> first.record("query-$index") }

        val restarted = repository()
        assertEquals(
            listOf("query-24", "query-23", "query-22", "query-21", "query-20"),
            restarted.observeRecent(5).first(),
        )
        assertEquals(20, restarted.observeRecent(50).first().size)

        restarted.remove("query-24")
        assertEquals("query-23", restarted.observeRecent(5).first().first())
        restarted.clear()
        assertTrue(restarted.observeRecent(5).first().isEmpty())
    }
}
