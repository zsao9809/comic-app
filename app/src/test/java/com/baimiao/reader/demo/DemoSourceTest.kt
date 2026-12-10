package com.baimiao.reader.demo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.baimiao.reader.core.model.SearchFilters
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoSourceTest {
    private val source = DemoSource(
        context = ApplicationProvider.getApplicationContext<Context>(),
        clock = { 1_766_000_000_000L },
    )

    @Test
    fun `demo catalog has deterministic original titles`() = runTest {
        val popular = source.popular(limit = 20, offset = 0)
        val latest = source.latest(limit = 20, offset = 0)

        assertEquals(8, popular.total)
        assertTrue(popular.items.all { it.sourceId == "demo" })
        assertFalse(latest.items.isEmpty())
        assertTrue(latest.items.all { it.coverUrl?.startsWith("android.resource://") == true })
        // Coil 3 only resolves numeric android.resource ids, not /drawable/name paths.
        assertTrue(popular.items.all { it.coverUrl?.substringAfterLast('/')?.toLongOrNull() != null })
    }

    @Test
    fun `chapters are descending with four demo pages each`() = runTest {
        val chapters = source.chapters("demo-yamatsuki", offset = 0, limit = 100)
        val pages = source.pages(chapters.items.first().id, dataSaver = false)

        assertEquals(12, chapters.total)
        assertEquals("12", chapters.items.first().number)
        assertEquals(4, pages.size)
        assertTrue(pages.all { it.imageUrl.startsWith("android.resource://") })
        assertTrue(pages.all { it.imageUrl.substringAfterLast('/').toLongOrNull() != null })
    }

    @Test
    fun `search filters by tag id`() = runTest {
        val page = source.search(
            filters = SearchFilters(tagIds = setOf("fantasy")),
            limit = 20,
            offset = 0,
        )

        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.all { manga -> manga.tags.contains("奇幻") })
        assertTrue(page.items.none { it.title == "无声雨" })
    }

    @Test
    fun `search query matches title author and tags`() = runTest {
        assertEquals(
            listOf("月落青崖"),
            source.search(SearchFilters(query = "砚舟"), 20, 0).items.map { it.title },
        )
        val mystery = source.search(SearchFilters(query = "悬疑"), 20, 0).items.map { it.title }
        assertTrue(mystery.contains("夜航"))
        assertTrue(mystery.contains("深海来信"))
    }
}
