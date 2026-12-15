package com.baimiao.reader.data.source

class SourceRegistry(sources: List<ComicSource>) {
    private val byId = sources.associateBy { it.id }

    /**
     * Official sources always come first (Dongman default, then MangaDex), followed by debug-only
     * personal/aggregator sources in registration order, with the adult source and demo catalog
     * last. Keeping the ordering here guarantees JMComic can never surface as the first source.
     */
    val all: List<ComicSource> = sources.sortedBy { sourceRank(it) }

    val official: List<ComicSource> = all.filter { it.isOfficial }

    val personal: List<ComicSource> = all.filterNot { it.isOfficial }

    val default: ComicSource =
        byId[DEFAULT_SOURCE_ID] ?: all.firstOrNull()
            ?: error("At least one comic source must be registered")

    fun get(id: String): ComicSource = byId[id] ?: default

    fun contains(id: String): Boolean = byId.containsKey(id)

    companion object {
        const val DEFAULT_SOURCE_ID = ComicSource.SOURCE_ID_DONGMAN
    }
}

private fun sourceRank(source: ComicSource): Int = when {
    source.id == SourceRegistry.DEFAULT_SOURCE_ID -> 0
    source.isOfficial -> 1
    source.id == ComicSource.SOURCE_ID_JMCOMIC -> 3
    source.id == "demo" -> 4
    else -> 2
}
