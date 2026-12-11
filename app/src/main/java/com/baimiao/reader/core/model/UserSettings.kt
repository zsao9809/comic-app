package com.baimiao.reader.core.model

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class ReaderMode {
    VERTICAL,
    PAGED,
}

enum class ReadingDirection {
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
}

enum class ReaderBackground {
    NIGHT,
    PAPER,
    BLACK,
}

enum class ImageFit {
    WIDTH,
    HEIGHT,
    ORIGINAL,
}

data class ReaderSettings(
    val mode: ReaderMode = ReaderMode.VERTICAL,
    val direction: ReadingDirection = ReadingDirection.LEFT_TO_RIGHT,
    val background: ReaderBackground = ReaderBackground.NIGHT,
    val imageFit: ImageFit = ImageFit.WIDTH,
    val pageGap: Int = 0,
    val keepScreenOn: Boolean = true,
    val dataSaver: Boolean = false,
    val showPageNumber: Boolean = true,
    val preloadPages: Int = 2,
)

data class DownloadPreferences(
    val wifiOnly: Boolean = true,
    val maxConcurrentChapters: Int = 2,
)
