package com.baimiao.reader.demo

import android.content.Context
import com.baimiao.reader.core.model.Chapter
import com.baimiao.reader.core.model.ChapterListPage
import com.baimiao.reader.core.model.ComicPage
import com.baimiao.reader.core.model.ContentRating
import com.baimiao.reader.core.model.Manga
import com.baimiao.reader.core.model.MangaListPage
import com.baimiao.reader.core.model.MangaSort
import com.baimiao.reader.core.model.PublicationStatus
import com.baimiao.reader.core.model.SearchFilters
import com.baimiao.reader.core.model.SourceTag
import com.baimiao.reader.data.source.ComicSource
import java.math.BigDecimal

/**
 * Offline, original demo catalog used only in debug builds and in deterministic screenshots.
 * It exercises the same source contract as MangaDex without network access or third-party art.
 */
class DemoSource internal constructor(
    context: Context,
    private val clock: () -> Long,
) : ComicSource {
    private val appContext = context.applicationContext

    private fun drawableUri(name: String): String {
        val id = appContext.resources.getIdentifier(name, "drawable", appContext.packageName)
        require(id != 0) { "Missing demo drawable: $name" }
        // Coil 3's Android resource fetcher accepts the numeric resource-id form only.
        return "android.resource://${appContext.packageName}/$id"
    }

    override val id: String = SOURCE_ID
    override val name: String = "演示书库"
    override val description: String = "内置原创示例，用于离线体验与界面测试，不会发布到正式内容源"
    override val websiteUrl: String = ""
    override val supportsLatest: Boolean = true

    private val demoManga: List<Manga> = listOf(
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-yamatsuki",
            title = "月落青崖",
            altTitle = "Moon Over the Green Cliff",
            description = "山中无甲子，寒尽不知年。\n\n一个替人抄书的年轻人，在月色最好的那晚走进山里。他听见山在呼吸，也听见一个被自己遗忘的名字。\n\n原创虚构示例。",
            coverUrl = drawableUri("demo_cover_1"),
            author = "砚舟",
            artist = "砚舟",
            status = PublicationStatus.ONGOING,
            contentRating = ContentRating.SAFE,
            tags = listOf("奇幻", "水墨", "文学"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 12 话",
            updatedAt = clock() - 2 * HOUR,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-night-flight",
            title = "夜航",
            altTitle = "Night Passage",
            description = "一艘只在无月之夜出现的船，载着没能说完告别的人。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_2"),
            author = "迟野",
            artist = "迟野",
            status = PublicationStatus.ONGOING,
            tags = listOf("悬疑", "奇幻", "海上"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 8 话",
            updatedAt = clock() - 6 * HOUR,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-silent-rain",
            title = "无声雨",
            altTitle = "The Quiet Rain",
            description = "城市下了整整一个月的雨，只有她听得见雨停之后的声音。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_3"),
            author = "林雾",
            artist = "林雾",
            status = PublicationStatus.ONGOING,
            tags = listOf("日常", "治愈", "都市"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 16 话",
            updatedAt = clock() - 1 * DAY,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-paper-city",
            title = "纸上城",
            description = "一座用纸搭起来的城市，正在等待最后一位绘图师。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_4"),
            author = "安屿",
            artist = "安屿",
            status = PublicationStatus.COMPLETED,
            tags = listOf("科幻", "建筑", "思辨"),
            year = 2025,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 10 话",
            updatedAt = clock() - 2 * DAY,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-white-bird",
            title = "白鸟",
            description = "外婆说，人走后会变成一只白鸟。她在海边等了三个夏天。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_5"),
            author = "鹿川",
            artist = "鹿川",
            status = PublicationStatus.COMPLETED,
            tags = listOf("治愈", "家庭", "短篇"),
            year = 2025,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 6 话",
            updatedAt = clock() - 4 * DAY,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-lychee-lane",
            title = "荔枝巷",
            description = "夏天、旧巷、冰镇荔枝，还有一场迟到了十年的告白。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_6"),
            author = "苏木",
            artist = "苏木",
            status = PublicationStatus.ONGOING,
            tags = listOf("恋爱", "青春", "美食"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 24 话",
            updatedAt = clock() - 8 * HOUR,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-before-wind-stops",
            title = "风停之前",
            description = "小城的风穿过旧电线、天台和没有寄出的信。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_7"),
            author = "顾南",
            artist = "顾南",
            status = PublicationStatus.ONGOING,
            tags = listOf("青春", "校园", "成长"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 9 话",
            updatedAt = clock() - 3 * DAY,
        ),
        Manga(
            sourceId = SOURCE_ID,
            id = "demo-deep-sea-letter",
            title = "深海来信",
            description = "每隔七年，海底会寄来一封没有署名的信。\n\n原创示例作品。",
            coverUrl = drawableUri("demo_cover_8"),
            author = "谢知遥",
            artist = "谢知遥",
            status = PublicationStatus.ONGOING,
            tags = listOf("奇幻", "悬疑", "海洋"),
            year = 2026,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = "第 7 话",
            updatedAt = clock() - 5 * DAY,
        ),
    )

    private val chapterCounts = mapOf(
        "demo-yamatsuki" to 12,
        "demo-night-flight" to 8,
        "demo-silent-rain" to 16,
        "demo-paper-city" to 10,
        "demo-white-bird" to 6,
        "demo-lychee-lane" to 24,
        "demo-before-wind-stops" to 9,
        "demo-deep-sea-letter" to 7,
    )

    override suspend fun popular(limit: Int, offset: Int): MangaListPage =
        page(demoManga, limit, offset)

    override suspend fun latest(limit: Int, offset: Int): MangaListPage =
        page(demoManga.sortedByDescending { it.updatedAt }, limit, offset)

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): MangaListPage {
        val selectedTagNames = tagNamesForIds(filters.tagIds)
        val results = demoManga.filter { manga ->
            val matchesQuery = filters.query.isBlank() ||
                manga.title.contains(filters.query, ignoreCase = true) ||
                manga.altTitle?.contains(filters.query, ignoreCase = true) == true ||
                manga.author?.contains(filters.query, ignoreCase = true) == true ||
                manga.tags.any { it.contains(filters.query, ignoreCase = true) }
            val matchesStatus = filters.statuses.isEmpty() || manga.status in filters.statuses
            val matchesTags = selectedTagNames.isEmpty() ||
                manga.tags.any { tag -> selectedTagNames.contains(tag) }
            matchesQuery && matchesStatus && matchesTags
        }.let { list ->
            when (filters.sort) {
                MangaSort.LATEST -> list.sortedByDescending { it.updatedAt }
                MangaSort.POPULAR, MangaSort.RELEVANCE -> list
                MangaSort.TITLE -> list.sortedBy { it.title }
                MangaSort.YEAR -> list.sortedByDescending { it.year }
            }
        }
        return page(results, limit, offset)
    }

    override suspend fun manga(mangaId: String): Manga =
        demoManga.firstOrNull { it.id == mangaId } ?: error("Demo title not found")

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage {
        val manga = manga(mangaId)
        val count = chapterCounts[mangaId] ?: 1
        val all = (1..count).map { number ->
            Chapter(
                sourceId = SOURCE_ID,
                id = "$mangaId-chapter-$number",
                mangaId = mangaId,
                title = chapterTitle(number, manga.title),
                number = number.toString(),
                language = "zh",
                pageCount = 4,
                publishedAt = (manga.updatedAt ?: clock()) - (count - number) * DAY,
                scanlationGroup = "白描示例组",
            )
        }.sortedByDescending { BigDecimal(it.number ?: "0") }
        val items = all.drop(offset).take(limit)
        return ChapterListPage(
            items = items,
            hasMore = offset + items.size < all.size,
            total = all.size,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> =
        (1..4).map { index ->
            ComicPage(
                index = index - 1,
                imageUrl = drawableUri("demo_page_$index"),
                width = 900,
                height = 1320,
            )
        }

    override suspend fun tags(): List<SourceTag> = listOf(
        SourceTag("fantasy", "奇幻", "题材"),
        SourceTag("mystery", "悬疑", "题材"),
        SourceTag("romance", "恋爱", "题材"),
        SourceTag("slice", "日常", "题材"),
        SourceTag("drama", "剧情", "题材"),
        SourceTag("healing", "治愈", "主题"),
        SourceTag("youth", "青春", "主题"),
    )

    private fun tagNamesForIds(ids: Set<String>): Set<String> = demoTagMap
        .filterKeys { it in ids }
        .values
        .toSet()

    private val demoTagMap = mapOf(
        "fantasy" to "奇幻",
        "mystery" to "悬疑",
        "romance" to "恋爱",
        "slice" to "日常",
        "drama" to "剧情",
        "healing" to "治愈",
        "youth" to "青春",
    )

    private fun page(items: List<Manga>, limit: Int, offset: Int): MangaListPage {
        val sliced = items.drop(offset).take(limit)
        return MangaListPage(
            items = sliced,
            hasMore = offset + sliced.size < items.size,
            total = items.size,
        )
    }

    private fun chapterTitle(number: Int, mangaTitle: String): String = when (mangaTitle) {
        "月落青崖" -> listOf("山中无甲子", "月出", "旧书", "山鬼", "灯下", "回声", "名字", "雪", "归途", "一年", "再入山", "山月")[number - 1]
        "夜航" -> listOf("无月", "船票", "潮声", "灯", "客人", "旧约", "靠岸", "天亮")[number - 1]
        "无声雨" -> "雨的第 ${number} 天"
        "纸上城" -> "第 ${number} 页"
        "白鸟" -> "夏天 $number"
        "荔枝巷" -> "第 ${number} 颗荔枝"
        "风停之前" -> "起风的第 ${number} 天"
        "深海来信" -> "第 ${number} 封信"
        else -> "第 $number 话"
    }

    companion object {
        const val SOURCE_ID = "demo"
        private const val HOUR = 60L * 60L * 1000L
        private const val DAY = 24L * HOUR
    }
}
