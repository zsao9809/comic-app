package com.baimiao.reader.ui.screens.home

import com.baimiao.reader.core.model.SourceException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeErrorPresentationTest {
    @Test
    fun `local content with error shows compact inline error instead of full page error`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = true,
            error = SourceException.Network(),
            hasCatalogSections = false,
            hasLocalContent = true,
        )

        assertTrue(presentation.showInlineError)
        assertFalse(presentation.showFullPageError)
        assertFalse(presentation.showEmptyCatalog)
    }

    @Test
    fun `catalog content with error keeps content and shows inline error`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = true,
            error = SourceException.Timeout(),
            hasCatalogSections = true,
            hasLocalContent = false,
        )

        assertTrue(presentation.showInlineError)
        assertFalse(presentation.showFullPageError)
        assertFalse(presentation.showEmptyCatalog)
    }

    @Test
    fun `error without any content shows full page error`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = true,
            error = SourceException.Network(),
            hasCatalogSections = false,
            hasLocalContent = false,
        )

        assertFalse(presentation.showInlineError)
        assertTrue(presentation.showFullPageError)
        assertFalse(presentation.showEmptyCatalog)
    }

    @Test
    fun `empty response without error shows empty catalog state`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = true,
            error = null,
            hasCatalogSections = false,
            hasLocalContent = false,
        )

        assertFalse(presentation.showInlineError)
        assertFalse(presentation.showFullPageError)
        assertTrue(presentation.showEmptyCatalog)
    }

    @Test
    fun `offline state shows offline banner`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = false,
            error = null,
            hasCatalogSections = true,
            hasLocalContent = true,
        )

        assertTrue(presentation.showOfflineBanner)
    }

    @Test
    fun `featured-only catalogue does not show empty state`() {
        val presentation = homeErrorPresentation(
            isLoading = false,
            isOnline = true,
            error = null,
            hasCatalogSections = true,
            hasLocalContent = false,
        )

        assertFalse(presentation.showEmptyCatalog)
        assertFalse(presentation.showFullPageError)
    }
}
