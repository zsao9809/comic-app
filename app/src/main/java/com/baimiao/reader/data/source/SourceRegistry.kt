package com.baimiao.reader.data.source

import com.baimiao.reader.core.model.SourceException

class SourceRegistry(sources: List<ComicSource>) {
    private val byId = sources.associateBy { it.id }

    /**
     * Official sources always come first (Dongman default, then MangaDex), followed by debug-only
     * personal/aggregator sources in registration order, with the debug-only adult sources
     * (JMComic, E站/E-Hentai) and demo catalog last. Keeping the ordering here guarantees an adult
     * source can never surface as the first source.
     */
    val all: List<ComicSource> = sources.sortedBy { sourceRank(it) }

    val official: List<ComicSource> = all.filter { it.isOfficial }

    val personal: List<ComicSource> = all.filterNot { it.isOfficial }

    val default: ComicSource =
        byId[DEFAULT_SOURCE_ID] ?: all.firstOrNull()
            ?: error("At least one comic source must be registered")

    /**
     * Resolves [id] strictly. A source that is missing from this build (for example a debug-only
     * source in release, or a source removed after history/library entries were saved) must never
     * silently resolve to Dongman: callers either catch [SourceException.NotFound] (UI displays
     * unavailable/empty state) or propagate it as a normal source failure.
     */
    fun get(id: String): ComicSource =
        byId[id] ?: throw SourceException.NotFound()

    fun contains(id: String): Boolean = byId.containsKey(id)

    companion object {
        const val DEFAULT_SOURCE_ID = ComicSource.SOURCE_ID_DONGMAN
    }
}

private fun sourceRank(source: ComicSource): Int = when {
    source.id == SourceRegistry.DEFAULT_SOURCE_ID -> 0
    source.isOfficial -> 1
    source.id == ComicSource.SOURCE_ID_JMCOMIC ||
        source.id == ComicSource.SOURCE_ID_EHENTAI -> 3
    source.id == "demo" -> 4
    else -> 2
}
