package com.baimiao.reader.ui.screens.reader

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.baimiao.reader.core.model.ReaderBackground

@Immutable
data class ReaderPalette(
    val canvas: Color,
    val ink: Color,
    val sheet: Color,
    val accent: Color,
)

/** Reader surfaces are absolute, not derived from the app chrome theme. */
fun readerPalette(background: ReaderBackground): ReaderPalette = when (background) {
    ReaderBackground.PAPER -> ReaderPalette(
        canvas = Color(0xFFF2F1EA),
        ink = Color(0xFF171816),
        sheet = Color(0xFFFBFAF5),
        accent = Color(0xFFA8342A),
    )
    ReaderBackground.NIGHT -> ReaderPalette(
        canvas = Color(0xFF0D0E0D),
        ink = Color(0xFFEDE9DF),
        sheet = Color(0xFF161816),
        accent = Color(0xFFEF775F),
    )
    ReaderBackground.BLACK -> ReaderPalette(
        canvas = Color(0xFF000000),
        ink = Color(0xFFEDE9DF),
        sheet = Color(0xFF121311),
        accent = Color(0xFFEF775F),
    )
}

@Stable
class ReaderControls {
    var currentPage by mutableIntStateOf(0)
    var totalPages by mutableIntStateOf(0)
    var activeSeekTarget by mutableStateOf<Int?>(null)
    var canGoPrevious by mutableStateOf(false)
    var canGoNext by mutableStateOf(false)
    var onPrevious: () -> Unit = {}
    var onNext: () -> Unit = {}
    var onSeek: (Int) -> Unit = {}
}
