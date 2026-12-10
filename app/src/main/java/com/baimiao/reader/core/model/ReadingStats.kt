package com.baimiao.reader.core.model

data class ReadingStats(
    val libraryCount: Int = 0,
    val completedChapters: Int = 0,
    val chaptersThisWeek: Int = 0,
    val activeDaysThisWeek: Int = 0,
)
