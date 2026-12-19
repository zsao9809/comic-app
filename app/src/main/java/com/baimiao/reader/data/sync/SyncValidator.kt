package com.baimiao.reader.data.sync

/**
 * Model-level validation and canonical ordering shared by the codec and the repository.
 *
 * All failures are reported as [SyncException] with a readable Chinese message; records are fully
 * validated before any merge or write happens.
 */
internal object SyncValidator {
    fun validateForWrite(pkg: SyncPackage) {
        validateRecords(pkg)
        rejectDuplicateKeys(pkg)
    }

    /** Validates every record in the package; duplicate primary keys are allowed here. */
    fun validateRecords(pkg: SyncPackage) {
        if (pkg.source.isBlank()) fail("source 不能为空")
        pkg.exportedAt?.let { if (it < 0) fail("exportedAt 不能为负数") }
        pkg.bookshelf.forEachIndexed { index, record -> validateBookshelf(record, "tables.bookshelf[$index]") }
        pkg.history.forEachIndexed { index, record -> validateHistory(record, "tables.history[$index]") }
        pkg.chapterProgress.forEachIndexed { index, record ->
            validateChapterProgress(record, "tables.chapterProgress[$index]")
        }
    }

    /** Same-table duplicate primary keys collapse to the last occurrence (protocol §3.1/A8). */
    fun dedupe(pkg: SyncPackage): SyncPackage {
        fun <T, K> dedupeLastWins(items: List<T>, key: (T) -> K): List<T> {
            val map = LinkedHashMap<K, T>()
            for (item in items) map[key(item)] = item
            return map.values.toList()
        }
        return pkg.copy(
            bookshelf = dedupeLastWins(pkg.bookshelf) { it.key },
            history = dedupeLastWins(pkg.history) { it.key },
            chapterProgress = dedupeLastWins(pkg.chapterProgress) { it.key },
        )
    }

    /** Canonical writer order: primary key ascending by Unicode code point (protocol §3.1). */
    fun sorted(pkg: SyncPackage): SyncPackage = pkg.copy(
        bookshelf = pkg.bookshelf.sortedWith { a, b ->
            compareKeys(a.comic.sourceId, a.comic.id, b.comic.sourceId, b.comic.id)
        },
        history = pkg.history.sortedWith { a, b ->
            compareKeys(a.sourceId, a.mangaId, b.sourceId, b.mangaId)
        },
        chapterProgress = pkg.chapterProgress.sortedWith { a, b ->
            compareKeys(a.sourceId, a.chapterId, b.sourceId, b.chapterId)
        },
    )

    private fun rejectDuplicateKeys(pkg: SyncPackage) {
        fun <K> check(table: String, keys: List<K>) {
            val seen = HashSet<K>()
            for (key in keys) {
                if (!seen.add(key)) fail("$table 包含重复主键")
            }
        }
        check("bookshelf", pkg.bookshelf.map { it.key })
        check("history", pkg.history.map { it.key })
        check("chapterProgress", pkg.chapterProgress.map { it.key })
    }

    private fun validateBookshelf(record: BookshelfRecord, path: String) {
        val comic = record.comic
        if (comic.sourceId.isBlank()) fail("$path.comic.sourceId 不能为空")
        if (comic.id.isBlank()) fail("$path.comic.id 不能为空")
        if (comic.status !in PUBLICATION_STATUS_WIRE_VALUES) {
            fail("$path.comic.status 取值非法")
        }
        if (comic.contentRating !in CONTENT_RATING_WIRE_VALUES) {
            fail("$path.comic.contentRating 取值非法")
        }
        if (record.addedAt < 0) fail("$path.addedAt 不能为负数")
        if (record.updatedAt < 0) fail("$path.updatedAt 不能为负数")
        comic.updatedAt?.let { if (it < 0) fail("$path.comic.updatedAt 不能为负数") }
    }

    private fun validateHistory(record: HistoryRecord, path: String) {
        if (record.sourceId.isBlank()) fail("$path.sourceId 不能为空")
        if (record.mangaId.isBlank()) fail("$path.mangaId 不能为空")
        if (record.chapterId.isBlank()) fail("$path.chapterId 不能为空")
        if (record.comicStatus !in PUBLICATION_STATUS_WIRE_VALUES) {
            fail("$path.comicStatus 取值非法")
        }
        if (record.chapterIndex < 0) fail("$path.chapterIndex 不能为负数")
        if (record.verticalOffset < 0) fail("$path.verticalOffset 不能为负数")
        if (record.updatedAt < 0) fail("$path.updatedAt 不能为负数")
        validatePageState(record.pageIndex, record.pageCount, path)
    }

    private fun validateChapterProgress(record: ChapterProgressRecord, path: String) {
        if (record.sourceId.isBlank()) fail("$path.sourceId 不能为空")
        if (record.chapterId.isBlank()) fail("$path.chapterId 不能为空")
        if (record.mangaId.isBlank()) fail("$path.mangaId 不能为空")
        if (record.verticalOffset < 0) fail("$path.verticalOffset 不能为负数")
        if (record.updatedAt < 0) fail("$path.updatedAt 不能为负数")
        validatePageState(record.pageIndex, record.pageCount, path)
    }

    private fun validatePageState(pageIndex: Int, pageCount: Int, path: String) {
        if (pageIndex < 0) fail("$path.pageIndex 不能为负数")
        if (pageCount < 0) fail("$path.pageCount 不能为负数")
        if (pageCount > 0) {
            if (pageIndex >= pageCount) fail("$path.pageIndex 必须小于 pageCount")
        } else if (pageIndex != 0) {
            fail("$path.pageCount 为 0 时 pageIndex 必须为 0")
        }
    }

    private fun fail(detail: String): Nothing = throw SyncException("同步包无效：$detail")
}

/** Unicode code point order (not UTF-16 code unit order). */
internal fun compareCodePoints(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val cpA = a.codePointAt(i)
        val cpB = b.codePointAt(j)
        if (cpA != cpB) return cpA.compareTo(cpB)
        i += Character.charCount(cpA)
        j += Character.charCount(cpB)
    }
    return when {
        i < a.length -> 1
        j < b.length -> -1
        else -> 0
    }
}

internal fun compareKeys(a1: String, a2: String, b1: String, b2: String): Int {
    val first = compareCodePoints(a1, b1)
    return if (first != 0) first else compareCodePoints(a2, b2)
}
