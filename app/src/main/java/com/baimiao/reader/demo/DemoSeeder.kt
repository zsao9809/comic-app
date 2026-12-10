package com.baimiao.reader.demo

import com.baimiao.reader.AppContainer
/**
 * Seeds a deterministic, idempotent demo state for screenshots and local QA. Called only when the
 * debug activity is launched with the demo intent extra; never on a normal launch.
 */
class DemoSeeder(private val container: AppContainer) {

    suspend fun seed() {
        val source = container.sourceRegistry.get(DemoSource.SOURCE_ID)
        container.settingsRepository.setActiveSource(DemoSource.SOURCE_ID)
        container.settingsRepository.setOnboardingComplete(true)

        val seedIds = listOf(
            "demo-yamatsuki",
            "demo-night-flight",
            "demo-silent-rain",
            "demo-lychee-lane",
        )
        val titles = seedIds.mapNotNull { id ->
            runCatching { source.manga(id) }.getOrNull()
        }
        titles.forEach { manga ->
            container.libraryRepository.add(manga)
        }

        val primary = titles.firstOrNull { it.id == "demo-yamatsuki" } ?: titles.firstOrNull()
        if (primary != null) {
            val chapters = source.chapters(primary.id, offset = 0, limit = 20).items
            val chapter = chapters.getOrNull(1) ?: chapters.firstOrNull()
            if (chapter != null) {
                container.readingRepository.saveProgress(
                    manga = primary,
                    chapter = chapter,
                    pageIndex = 1,
                    pageCount = chapter.pageCount,
                )
            }
        }
    }

}
