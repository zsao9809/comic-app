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
    /** Negative follows the system window brightness; 0..1 overrides it. */
    val brightness: Float = -1f,
)

fun normalizeReaderBrightness(value: Float): Float =
    if (value.isNaN() || value < 0f) -1f else value.coerceIn(0f, 1f)

data class DownloadPreferences(
    val wifiOnly: Boolean = true,
    val maxConcurrentChapters: Int = 2,
)
