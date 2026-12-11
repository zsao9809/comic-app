package com.baimiao.reader.core.model

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val reader: ReaderSettings = ReaderSettings(),
    val downloads: DownloadPreferences = DownloadPreferences(),
    val onboardingComplete: Boolean = false,
    val activeSourceId: String = "dongman",
    val chapterPageSize: Int = 7,
    val lastUpdateCheck: Long = 0L,
)
