package com.baimiao.reader.ui.screens.explore

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreScreenOverlayTest {
    private val root = Rect(left = 0f, top = 0f, right = 400f, bottom = 800f)
    private val viewport = Rect(left = 0f, top = 60f, right = 400f, bottom = 800f)
    private val visibleField = Rect(left = 20f, top = 70f, right = 340f, bottom = 120f)

    @Test
    fun overlayVisibleWhenFocusedWithHistoryAndFieldInsideViewport() {
        assertTrue(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = visibleField,
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
    }

    @Test
    fun overlayHiddenWhenUnfocusedOrHistoryEmpty() {
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = false,
                searchHistory = listOf("山月"),
                searchFieldBounds = visibleField,
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = emptyList(),
                searchFieldBounds = visibleField,
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
    }

    @Test
    fun overlayHiddenWhenSearchBarScrolledOutOrDisposed() {
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = visibleField,
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 1,
            ),
        )
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = Rect(left = 20f, top = 59f, right = 340f, bottom = 109f),
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
    }

    @Test
    fun overlayHiddenWhenBoundsAreStaleOrInvalid() {
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = Rect.Zero,
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = visibleField,
                gridViewportBounds = Rect.Zero,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = Rect(left = 20f, top = -10f, right = 340f, bottom = 40f),
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
        assertFalse(
            shouldShowSearchHistoryOverlay(
                isFocused = true,
                searchHistory = listOf("山月"),
                searchFieldBounds = Rect(left = 20f, top = 760f, right = 340f, bottom = 810f),
                gridViewportBounds = viewport,
                rootBounds = root,
                firstVisibleItemIndex = 0,
            ),
        )
    }
}
