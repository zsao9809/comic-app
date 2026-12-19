package com.baimiao.reader.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCodecTest {
    private val minimalComic =
        """{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"}"""
    private val minimalBookshelf = """{"comic":$minimalComic,"addedAt":1,"updatedAt":2}"""
    private val minimalHistory =
        """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}"""
    private val minimalProgress =
        """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}"""

    private fun envelope(
        bookshelf: String = "[]",
        history: String = "[]",
        chapterProgress: String = "[]",
        source: String? = "\"android\"",
        exportedAt: String? = "1000",
        format: String? = "\"baimiao-sync\"",
        formatVersion: String? = "1",
        tables: String? = null,
        summary: String? = "\"ignored\"",
        extraRoot: String = "",
    ): String {
        val parts = mutableListOf<String>()
        if (format != null) parts += "\"format\":$format"
        if (formatVersion != null) parts += "\"formatVersion\":$formatVersion"
        if (source != null) parts += "\"source\":$source"
        if (exportedAt != null) parts += "\"exportedAt\":$exportedAt"
        parts += if (tables != null) {
            "\"tables\":$tables"
        } else {
            "\"tables\":{\"bookshelf\":$bookshelf,\"history\":$history,\"chapterProgress\":$chapterProgress}"
        }
        if (summary != null) parts += "\"summary\":$summary"
        if (extraRoot.isNotEmpty()) parts += extraRoot
        return "{${parts.joinToString(",")}}"
    }

    private fun samplePackage(): SyncPackage = SyncPackage(
        source = "windows",
        exportedAt = 1_766_123_456_789L,
        bookshelf = listOf(
            BookshelfRecord(
                comic = ComicRecord(
                    sourceId = "dongman",
                    id = "m-1",
                    title = "示例作品",
                    status = "ongoing",
                    contentRating = "safe",
                    altTitle = "Alt title",
                    description = "简介",
                    coverUrl = "https://example.com/c.jpg",
                    author = "作者",
                    artist = "画师",
                    tags = listOf("奇幻", "冒险"),
                    year = 2024,
                    originalLanguage = "zh",
                    availableLanguages = listOf("zh", "en"),
                    latestChapter = "第 10 话",
                    followedCount = 1234,
                    updatedAt = 1_766_000_000_000L,
                ),
                addedAt = 1_766_000_000_001L,
                updatedAt = 1_766_100_000_000L,
            ),
        ),
        history = listOf(
            HistoryRecord(
                sourceId = "dongman",
                mangaId = "m-1",
                comicTitle = "示例作品",
                chapterId = "c-1",
                chapterTitle = "第 10 话",
                pageIndex = 3,
                pageCount = 20,
                updatedAt = 1_766_100_000_000L,
                comicAuthor = "作者",
                comicCoverUrl = "https://example.com/c.jpg",
                comicDescription = "简介",
                comicStatus = "ongoing",
                comicTags = listOf("奇幻"),
                chapterNumber = "10",
                chapterIndex = 9,
                verticalOffset = 1200,
            ),
        ),
        chapterProgress = listOf(
            ChapterProgressRecord(
                sourceId = "dongman",
                chapterId = "c-1",
                mangaId = "m-1",
                mangaTitle = "示例作品",
                chapterTitle = "第 10 话",
                pageIndex = 3,
                pageCount = 20,
                completed = false,
                updatedAt = 1_766_100_000_000L,
                verticalOffset = 1200,
                markedRead = true,
            ),
        ),
    )

    private fun expectInvalid(json: String, label: String = ""): SyncException {
        val error = assertThrows(SyncException::class.java) {
            SyncCodec.decode(json)
        }
        assertTrue(
            "Expected readable Chinese message for $label, got: ${error.message}",
            error.message.orEmpty().isNotBlank(),
        )
        return error
    }

    @Test
    fun `full package round trips through strict codec`() {
        val pkg = samplePackage()
        val text = SyncCodec.encode(pkg, nowMillis = 999L)

        assertEquals(pkg, SyncCodec.decode(text))
        assertEquals(pkg, SyncCodec.decode(text.toByteArray(Charsets.UTF_8)))
        // Stable: re-encoding decoded data yields identical bytes when exportedAt is unchanged.
        assertEquals(text, SyncCodec.encode(SyncCodec.decode(text), nowMillis = 1L))
    }

    @Test
    fun `encoder writes envelope, wire fields and actual summary counts`() {
        val pkg = SyncPackage(
            exportedAt = null,
            bookshelf = samplePackage().bookshelf,
            history = samplePackage().history,
            chapterProgress = samplePackage().chapterProgress,
        )
        val text = SyncCodec.encode(pkg, nowMillis = 7_777L)
        val root = Json.parseToJsonElement(text).jsonObject

        assertEquals("baimiao-sync", root["format"]!!.jsonPrimitive.content)
        assertEquals(1, root["formatVersion"]!!.jsonPrimitive.int)
        assertEquals("android", root["source"]!!.jsonPrimitive.content)
        assertEquals(7_777L, root["exportedAt"]!!.jsonPrimitive.long)

        val tables = root["tables"]!!.jsonObject
        val summary = root["summary"]!!.jsonObject
        for (name in listOf("bookshelf", "history", "chapterProgress")) {
            assertEquals(tables[name]!!.jsonArray.size, summary[name]!!.jsonPrimitive.int)
        }
        val comic = tables["bookshelf"]!!.jsonArray[0].jsonObject["comic"]!!.jsonObject
        assertEquals("示例作品", comic["title"]!!.jsonPrimitive.content)
        assertEquals("safe", comic["contentRating"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(1234), comic["followedCount"])
        val history = tables["history"]!!.jsonArray[0].jsonObject
        assertEquals("示例作品", history["comicTitle"]!!.jsonPrimitive.content)
        assertEquals("ongoing", history["comicStatus"]!!.jsonPrimitive.content)
        assertEquals(1200, history["verticalOffset"]!!.jsonPrimitive.int)
        val progress = tables["chapterProgress"]!!.jsonArray[0].jsonObject
        assertEquals("true", progress["markedRead"]!!.jsonPrimitive.content)
        assertEquals(7_777L, SyncCodec.decode(text).exportedAt)
    }

    @Test
    fun `android export defaults keep mobile fields canonical`() {
        val pkg = SyncPackage(
            exportedAt = 1234L,
            bookshelf = listOf(
                BookshelfRecord(
                    comic = ComicRecord(
                        sourceId = "s",
                        id = "m",
                        title = "T",
                        status = "ongoing",
                        contentRating = "safe",
                    ),
                    addedAt = 10,
                    updatedAt = 20,
                ),
            ),
            history = listOf(
                HistoryRecord(
                    sourceId = "s",
                    mangaId = "m",
                    comicTitle = "T",
                    chapterId = "c",
                    chapterTitle = "CT",
                    pageIndex = 0,
                    pageCount = 0,
                    updatedAt = 30,
                ),
            ),
            chapterProgress = listOf(
                ChapterProgressRecord(
                    sourceId = "s",
                    chapterId = "c",
                    mangaId = "m",
                    mangaTitle = "T",
                    chapterTitle = "CT",
                    pageIndex = 0,
                    pageCount = 0,
                    completed = true,
                    updatedAt = 40,
                ),
            ),
        )
        val root = Json.parseToJsonElement(SyncCodec.encode(pkg)).jsonObject
        val tables = root["tables"]!!.jsonObject
        val comic = tables["bookshelf"]!!.jsonArray[0].jsonObject["comic"]!!.jsonObject
        assertTrue(comic["followedCount"] is kotlinx.serialization.json.JsonNull)
        assertTrue(comic["updatedAt"] is kotlinx.serialization.json.JsonNull)
        assertTrue(comic["altTitle"] is kotlinx.serialization.json.JsonNull)
        assertEquals("[]", comic["tags"].toString())
        assertEquals("[]", comic["availableLanguages"].toString())

        val history = tables["history"]!!.jsonArray[0].jsonObject
        assertTrue(history["comicAuthor"] is kotlinx.serialization.json.JsonNull)
        assertTrue(history["comicDescription"] is kotlinx.serialization.json.JsonNull)
        assertEquals("unknown", history["comicStatus"]!!.jsonPrimitive.content)
        assertEquals("[]", history["comicTags"].toString())
        assertEquals(0, history["chapterIndex"]!!.jsonPrimitive.int)
        assertEquals(0, history["verticalOffset"]!!.jsonPrimitive.int)

        val progress = tables["chapterProgress"]!!.jsonArray[0].jsonObject
        assertEquals(0, progress["verticalOffset"]!!.jsonPrimitive.int)
        assertEquals("false", progress["markedRead"]!!.jsonPrimitive.content)
        assertEquals("true", progress["completed"]!!.jsonPrimitive.content)
    }

    @Test
    fun `decoder fills optional defaults and accepts empty titles`() {
        val pkg = SyncCodec.decode(
            envelope(
                bookshelf = "[$minimalBookshelf]",
                history = "[$minimalHistory]",
                chapterProgress = "[$minimalProgress]",
            ),
        )
        val comic = pkg.bookshelf.single().comic
        assertNull(comic.altTitle)
        assertNull(comic.description)
        assertNull(comic.coverUrl)
        assertNull(comic.author)
        assertNull(comic.artist)
        assertNull(comic.year)
        assertNull(comic.originalLanguage)
        assertNull(comic.latestChapter)
        assertNull(comic.followedCount)
        assertNull(comic.updatedAt)
        assertEquals(emptyList<String>(), comic.tags)
        assertEquals(emptyList<String>(), comic.availableLanguages)

        val history = pkg.history.single()
        assertNull(history.comicAuthor)
        assertNull(history.comicCoverUrl)
        assertNull(history.comicDescription)
        assertEquals("unknown", history.comicStatus)
        assertEquals(emptyList<String>(), history.comicTags)
        assertNull(history.chapterNumber)
        assertEquals(0, history.chapterIndex)
        assertEquals(0, history.verticalOffset)

        val progress = pkg.chapterProgress.single()
        assertEquals(0, progress.verticalOffset)
        assertEquals(false, progress.markedRead)

        // Empty chapter titles are legal, missing optional fields may be explicit null.
        val emptyTitles = envelope(
            history = """[{"sourceId":"s","mangaId":"m","comicTitle":"","comicAuthor":null,"comicCoverUrl":null,"comicDescription":null,"comicStatus":null,"comicTags":null,"chapterId":"c","chapterTitle":"","chapterNumber":null,"chapterIndex":null,"pageIndex":0,"pageCount":0,"verticalOffset":null,"updatedAt":0}]""",
            chapterProgress = """[{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"","chapterTitle":"","pageIndex":0,"pageCount":0,"verticalOffset":null,"completed":true,"markedRead":null,"updatedAt":0}]""",
        )
        val decoded = SyncCodec.decode(emptyTitles)
        assertEquals("", decoded.history.single().comicTitle)
        assertEquals("", decoded.history.single().chapterTitle)
        assertEquals("", decoded.chapterProgress.single().mangaTitle)
        assertEquals("", decoded.chapterProgress.single().chapterTitle)
        assertEquals("unknown", decoded.history.single().comicStatus)
        assertEquals(false, decoded.chapterProgress.single().markedRead)
    }

    @Test
    fun `decoder accepts arbitrary source, missing exportedAt and ignores summary and unknown fields`() {
        val json = envelope(
            source = "\"some-future-platform\"",
            exportedAt = null,
            summary = """{"bookshelf":"bad","extra":[1,2,3]}""",
            extraRoot = """"unknownRoot":{"nested":true}""",
            bookshelf = """[$minimalBookshelf]""",
            tables = """{"bookshelf":[{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","unknownComic":123},"addedAt":1,"updatedAt":2,"unknownRecord":"x"}],"unknownTable":{"not":"an array"},"history":[{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"unknownField":[1]}],"chapterProgress":[]}""",
        )
        val pkg = SyncCodec.decode(json)
        assertEquals("some-future-platform", pkg.source)
        assertNull(pkg.exportedAt)
        assertEquals(1, pkg.bookshelf.size)
        assertEquals(1, pkg.history.size)
        assertEquals(0, pkg.chapterProgress.size)

        // summary malformed / missing entirely, exportedAt 0 accepted.
        assertTrue(SyncCodec.decode(envelope(summary = "null")).bookshelf.isEmpty())
        assertTrue(SyncCodec.decode(envelope(summary = "[]")).bookshelf.isEmpty())
        assertTrue(SyncCodec.decode(envelope(summary = "123")).bookshelf.isEmpty())
        assertTrue(SyncCodec.decode(envelope(summary = null, exportedAt = "0")).bookshelf.isEmpty())
    }

    @Test
    fun `decoder treats missing tables as empty but rejects missing tables object`() {
        val pkg = SyncCodec.decode("""{"format":"baimiao-sync","formatVersion":1,"source":"x","tables":{"history":[$minimalHistory]}}""")
        assertTrue(pkg.bookshelf.isEmpty())
        assertEquals(1, pkg.history.size)
        assertTrue(pkg.chapterProgress.isEmpty())

        expectInvalid(
            """{"format":"baimiao-sync","formatVersion":1,"source":"x"}""",
            "tables missing",
        )
        for (badTables in listOf("null", "[]", "\"x\"", "1", "true")) {
            expectInvalid(envelope(tables = badTables), "tables=$badTables")
        }
        for (badTable in listOf("null", "{}", "\"x\"", "1", "true")) {
            expectInvalid(envelope(bookshelf = badTable), "bookshelf=$badTable")
            expectInvalid(envelope(history = badTable), "history=$badTable")
            expectInvalid(envelope(chapterProgress = badTable), "chapterProgress=$badTable")
        }
    }

    @Test
    fun `envelope validation rejects format version source timestamps and syntax`() {
        for (bad in listOf("{", "", "[]", "null", "123", "\"str\"")) {
            expectInvalid(bad, "not object: $bad")
        }
        expectInvalid(envelope(format = null), "missing format")
        expectInvalid(envelope(format = "\"other\""), "wrong format")
        expectInvalid(envelope(format = "1"), "numeric format")
        expectInvalid(envelope(formatVersion = null), "missing version")
        expectInvalid(envelope(formatVersion = "0"), "version 0")
        expectInvalid(envelope(formatVersion = "-1"), "negative version")
        expectInvalid(envelope(formatVersion = "\"1\""), "string version")
        expectInvalid(envelope(formatVersion = "1.0"), "decimal version")
        expectInvalid(envelope(formatVersion = "true"), "bool version")

        val newer = expectInvalid(envelope(formatVersion = "2"), "version 2")
        assertEquals("同步文件来自更新版本的应用，请先升级", newer.message)
        val hugeNewer = expectInvalid(
            envelope(formatVersion = "999999999999999999999999999"),
            "huge version",
        )
        assertEquals("同步文件来自更新版本的应用，请先升级", hugeNewer.message)

        for (badSource in listOf("\"\"", "\"   \"", "null", "1", "true", "[]")) {
            expectInvalid(envelope(source = badSource), "source=$badSource")
        }
        for (badTs in listOf("\"1000\"", "-1", "1.5", "true", "1e3", "9223372036854775808", "[]", "null")) {
            expectInvalid(envelope(exportedAt = badTs), "exportedAt=$badTs")
        }
        expectInvalid(envelope() + "{}", "trailing content")
        expectInvalid(envelope(bookshelf = "[1]"), "record not object")
        expectInvalid(envelope(history = "[null]"), "record null")
        expectInvalid(envelope(chapterProgress = "[\"x\"]"), "record string")
    }

    @Test
    fun `bookshelf strict validation rejects malformed fields and enums`() {
        val invalidRecords = listOf(
            """{"addedAt":1,"updatedAt":2}""",
            """{"comic":null,"addedAt":1,"updatedAt":2}""",
            """{"comic":[],"addedAt":1,"updatedAt":2}""",
            """{"comic":{"id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":" ","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":1,"status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ONGOING","contentRating":"safe"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"adult"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","altTitle":1},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","description":[]},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","coverUrl":true},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","author":{}},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","artist":1},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","originalLanguage":1},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","latestChapter":false},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","tags":"x"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","tags":["a",1]},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","tags":[null]},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","availableLanguages":[1]},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","year":"2024"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","year":2024.0},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","year":true},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","year":2147483648},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","followedCount":"1"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","followedCount":1.5},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","updatedAt":-1},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe","updatedAt":"1"},"addedAt":1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":-1,"updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":"1","updatedAt":2}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":-1}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2.0}""",
            """{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":true}""",
        )
        invalidRecords.forEachIndexed { index, record ->
            expectInvalid(envelope(bookshelf = "[$record]"), "bookshelf case $index")
        }

        // Valid nullable optional fields and boundary values.
        val valid = envelope(
            bookshelf = """[{"comic":{"sourceId":"s","id":"m","title":"","status":"unknown","contentRating":"pornographic","altTitle":null,"description":null,"coverUrl":null,"author":null,"artist":null,"tags":null,"year":-1,"originalLanguage":null,"availableLanguages":null,"latestChapter":null,"followedCount":-5,"updatedAt":null},"addedAt":0,"updatedAt":0}]""",
        )
        assertEquals(1, SyncCodec.decode(valid).bookshelf.size)
    }

    @Test
    fun `history strict validation rejects malformed fields, enums and page states`() {
        val invalidRecords = listOf(
            """{"mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10}""",
            """{"sourceId":"","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":1,"chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":null,"pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":-1,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":"0","pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0.0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10.0,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":true,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":-1,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":5,"pageCount":5,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":6,"pageCount":5,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":1,"pageCount":0,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":2147483648,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":-1}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":"2"}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2.5}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicAuthor":1}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicCoverUrl":[]}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicDescription":true}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicStatus":"reading"}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicStatus":1}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicTags":"x"}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"comicTags":[1]}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"chapterNumber":10}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"chapterNumber":1.0}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"chapterIndex":-1}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"chapterIndex":"0"}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"chapterIndex":2147483648}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"verticalOffset":-1}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"verticalOffset":1.5}""",
            """{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2,"verticalOffset":"0"}""",
        )
        invalidRecords.forEachIndexed { index, record ->
            expectInvalid(envelope(history = "[$record]"), "history case $index")
        }

        // pageCount == 0 with pageIndex == 0 is valid.
        val zeroPages = envelope(
            history = """[{"sourceId":"s","mangaId":"m","comicTitle":"T","chapterId":"c","chapterTitle":"CT","pageIndex":0,"pageCount":0,"updatedAt":2}]""",
        )
        assertEquals(0, SyncCodec.decode(zeroPages).history.single().pageCount)
    }

    @Test
    fun `chapter progress strict validation rejects malformed fields, booleans and page states`() {
        val invalidRecords = listOf(
            """{"chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false}""",
            """{"sourceId":"","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"verticalOffset":-1}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":1,"chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":2,"pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":null,"pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":0,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":1,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":"false","updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":null,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"markedRead":"false"}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"markedRead":0}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"markedRead":1}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"verticalOffset":"0"}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"verticalOffset":-1}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":2,"verticalOffset":2147483648}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":2,"pageCount":2,"completed":false,"updatedAt":2}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":1,"pageCount":0,"completed":false,"updatedAt":2,"verticalOffset":0,"markedRead":false}""",
            """{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"T","chapterTitle":"CT","pageIndex":0,"pageCount":10,"completed":false,"updatedAt":-1}""",
        )
        invalidRecords.forEachIndexed { index, record ->
            expectInvalid(envelope(chapterProgress = "[$record]"), "progress case $index")
        }

        val valid = envelope(
            chapterProgress = """[{"sourceId":"s","chapterId":"c","mangaId":"m","mangaTitle":"","chapterTitle":"","pageIndex":0,"pageCount":0,"completed":true,"updatedAt":0,"verticalOffset":0,"markedRead":false}]""",
        )
        val record = SyncCodec.decode(valid).chapterProgress.single()
        assertTrue(record.completed)
        assertEquals(false, record.markedRead)
    }

    @Test
    fun `duplicate primary keys validate all records first then last wins`() {
        val first =
            """{"sourceId":"s","mangaId":"m","comicTitle":"old","chapterId":"c1","chapterTitle":"CT","pageIndex":0,"pageCount":5,"updatedAt":10}"""
        val second =
            """{"sourceId":"s","mangaId":"m","comicTitle":"new","chapterId":"c2","chapterTitle":"CT","pageIndex":1,"pageCount":5,"updatedAt":20}"""
        val decoded = SyncCodec.decode(envelope(history = "[$first,$second]"))
        assertEquals(1, decoded.history.size)
        assertEquals("new", decoded.history.single().comicTitle)
        assertEquals(20L, decoded.history.single().updatedAt)
        assertEquals(SyncCounts(0, 1, 0), decoded.counts)

        // Last-wins also applies when three records share a key.
        val third =
            """{"sourceId":"s","mangaId":"m","comicTitle":"newest","chapterId":"c3","chapterTitle":"CT","pageIndex":2,"pageCount":5,"updatedAt":5}"""
        assertEquals(
            "newest",
            SyncCodec.decode(envelope(history = "[$first,$second,$third]")).history.single().comicTitle,
        )

        // An invalid record is rejected even if a later duplicate would overwrite it.
        val badFirst = first.replace("\"comicTitle\":\"old\"", "\"comicStatus\":\"invalid\"")
        expectInvalid(envelope(history = "[$badFirst,$second]"), "invalid duplicate")

        // Same key in different tables is not a duplicate.
        val crossTable = SyncCodec.decode(
            envelope(
                bookshelf = """[{"comic":{"sourceId":"s","id":"m","title":"T","status":"ongoing","contentRating":"safe"},"addedAt":1,"updatedAt":2}]""",
                history = "[$first]",
            ),
        )
        assertEquals(SyncCounts(1, 1, 0), crossTable.counts)
    }

    @Test
    fun `writer sorts by primary key unicode code points and rejects duplicates`() {
        fun book(sourceId: String, id: String) = BookshelfRecord(
            comic = ComicRecord(sourceId, id, "T", "ongoing", "safe"),
            addedAt = 1,
            updatedAt = 2,
        )
        val records = listOf(
            book("s", "\uD83D\uDE00"), // U+1F600, UTF-16 order before U+E000 but codepoint order after
            book("s", "\uE000"),
            book("s", "A"),
            book("b", "a"),
            book("a", "z"),
        )
        val pkg = SyncPackage(exportedAt = 100L, bookshelf = records)
        val text = SyncCodec.encode(pkg, nowMillis = 9L)
        val decoded = SyncCodec.decode(text)
        assertEquals(
            listOf("a" to "z", "b" to "a", "s" to "A", "s" to "\uE000", "s" to "\uD83D\uDE00"),
            decoded.bookshelf.map { it.comic.sourceId to it.comic.id },
        )
        // Reversed input produces byte-identical output for the same exportedAt.
        val reversed = SyncCodec.encode(SyncPackage(exportedAt = 100L, bookshelf = records.reversed()), nowMillis = 1L)
        assertEquals(text, reversed)

        // History and progress tables use their own primary keys.
        val h1 = HistoryRecord("b", "m", "T", "c", "CT", 0, 1, 1)
        val h2 = HistoryRecord("a", "z", "T", "c", "CT", 0, 1, 1)
        val h3 = HistoryRecord("a", "a", "T", "c", "CT", 0, 1, 1)
        val historySorted = SyncCodec.decode(
            SyncCodec.encode(SyncPackage(exportedAt = 1L, history = listOf(h1, h2, h3))),
        ).history.map { it.sourceId to it.mangaId }
        assertEquals(listOf("a" to "a", "a" to "z", "b" to "m"), historySorted)

        val p1 = ChapterProgressRecord("s2", "c", "m", "T", "CT", 0, 1, false, 1)
        val p2 = ChapterProgressRecord("s1", "z", "m", "T", "CT", 0, 1, false, 1)
        val p3 = ChapterProgressRecord("s1", "a", "m", "T", "CT", 0, 1, false, 1)
        val progressSorted = SyncCodec.decode(
            SyncCodec.encode(SyncPackage(exportedAt = 1L, chapterProgress = listOf(p1, p2, p3))),
        ).chapterProgress.map { it.sourceId to it.chapterId }
        assertEquals(listOf("s1" to "a", "s1" to "z", "s2" to "c"), progressSorted)

        val duplicate = SyncPackage(bookshelf = listOf(book("s", "m"), book("s", "m").copy(updatedAt = 99)))
        val error = assertThrows(SyncException::class.java) {
            SyncCodec.encode(duplicate)
        }
        assertTrue(error.message.orEmpty().isNotBlank())
    }

    @Test
    fun `enforces 32 MiB raw byte limit and bounded maxBytes override`() {
        val defaultOver = ByteArray((32L * 1024L * 1024L).toInt() + 1)
        val error = assertThrows(SyncException::class.java) {
            SyncCodec.decode(defaultOver)
        }
        assertTrue(error.message.orEmpty().contains("过大"))

        val json = envelope(bookshelf = "[$minimalBookshelf]")
        val size = json.toByteArray(Charsets.UTF_8).size.toLong()
        assertEquals(1, SyncCodec.decode(json, maxBytes = size).bookshelf.size)
        val textOver = assertThrows(SyncException::class.java) {
            SyncCodec.decode(json, maxBytes = size - 1)
        }
        assertTrue(textOver.message.orEmpty().contains("过大"))
        val bytesOver = assertThrows(SyncException::class.java) {
            SyncCodec.decode(json.toByteArray(Charsets.UTF_8), maxBytes = size - 1)
        }
        assertTrue(bytesOver.message.orEmpty().contains("过大"))

        val pkg = SyncPackage(bookshelf = samplePackage().bookshelf)
        val encodeError = assertThrows(SyncException::class.java) {
            SyncCodec.encodeToBytes(pkg, maxBytes = 16)
        }
        assertTrue(encodeError.message.orEmpty().contains("过大"))
    }

    @Test
    fun `invalid UTF-8 bytes are rejected before parsing`() {
        val error = assertThrows(SyncException::class.java) {
            SyncCodec.decode(byteArrayOf(0xC3.toByte(), 0x28))
        }
        assertTrue(error.message.orEmpty().isNotBlank())
    }
}
