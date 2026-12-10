package com.baimiao.reader.data.source

class SourceRegistry(sources: List<ComicSource>) {
    private val byId = sources.associateBy { it.id }
    val all: List<ComicSource> = sources.toList()

    val default: ComicSource =
        byId[DEFAULT_SOURCE_ID] ?: sources.firstOrNull()
            ?: error("At least one comic source must be registered")

    fun get(id: String): ComicSource = byId[id] ?: default

    fun contains(id: String): Boolean = byId.containsKey(id)

    companion object {
        const val DEFAULT_SOURCE_ID = "mangadex"
    }
}
