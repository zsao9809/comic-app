package com.baimiao.reader.data.sync

/** Wire format constants for the `baimiao-sync` v1 package. */
const val SYNC_FORMAT: String = "baimiao-sync"
const val SYNC_FORMAT_VERSION: Int = 1
const val SOURCE_ANDROID: String = "android"
const val MAX_SYNC_BYTES: Long = 32L * 1024L * 1024L

val PUBLICATION_STATUS_WIRE_VALUES: Set<String> = setOf(
    "ongoing",
    "completed",
    "hiatus",
    "cancelled",
    "unknown",
)

val CONTENT_RATING_WIRE_VALUES: Set<String> = setOf(
    "safe",
    "suggestive",
    "erotica",
    "pornographic",
)

/** `comic` payload of a `bookshelf` record (protocol §3.3). */
data class ComicRecord(
    val sourceId: String,
    val id: String,
    val title: String,
    val status: String,
    val contentRating: String,
    val altTitle: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val originalLanguage: String? = null,
    val availableLanguages: List<String> = emptyList(),
    val latestChapter: String? = null,
    val followedCount: Int? = null,
    val updatedAt: Long? = null,
)

/** `bookshelf` record. LWW timestamp is the outer [updatedAt]. */
data class BookshelfRecord(
    val comic: ComicRecord,
    val addedAt: Long,
    val updatedAt: Long,
) {
    val key: Pair<String, String> get() = comic.sourceId to comic.id
}

/** `history` record. LWW timestamp is [updatedAt]. */
data class HistoryRecord(
    val sourceId: String,
    val mangaId: String,
    val comicTitle: String,
    val chapterId: String,
    val chapterTitle: String,
    val pageIndex: Int,
    val pageCount: Int,
    val updatedAt: Long,
    val comicAuthor: String? = null,
    val comicCoverUrl: String? = null,
    val comicDescription: String? = null,
    val comicStatus: String = "unknown",
    val comicTags: List<String> = emptyList(),
    val chapterNumber: String? = null,
    val chapterIndex: Int = 0,
    val verticalOffset: Int = 0,
) {
    val key: Pair<String, String> get() = sourceId to mangaId
}

/** `chapterProgress` record. LWW timestamp is [updatedAt]. */
data class ChapterProgressRecord(
    val sourceId: String,
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val pageIndex: Int,
    val pageCount: Int,
    val completed: Boolean,
    val updatedAt: Long,
    val verticalOffset: Int = 0,
    val markedRead: Boolean = false,
) {
    val key: Pair<String, String> get() = sourceId to chapterId
}

/** Decoded/exported `baimiao-sync` v1 package (all validation happens in [SyncCodec]). */
data class SyncPackage(
    val source: String = SOURCE_ANDROID,
    val exportedAt: Long? = null,
    val bookshelf: List<BookshelfRecord> = emptyList(),
    val history: List<HistoryRecord> = emptyList(),
    val chapterProgress: List<ChapterProgressRecord> = emptyList(),
) {
    val counts: SyncCounts
        get() = SyncCounts(bookshelf.size, history.size, chapterProgress.size)
}

/** Result of an LWW merge into local storage. */
data class MergeOutcome(
    /** Counts of the effective (validated, last-wins de-duplicated) source package. */
    val sourceCounts: SyncCounts,
    /** Counts of all local rows after the merge transaction. */
    val localCounts: SyncCounts,
    val inserted: Int,
    val replaced: Int,
    val skipped: Int,
)
