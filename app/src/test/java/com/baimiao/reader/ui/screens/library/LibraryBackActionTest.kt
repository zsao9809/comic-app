package com.baimiao.reader.ui.screens.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryBackActionTest {
    @Test
    fun `removal dialog takes priority over menus and selection`() {
        assertEquals(
            LibraryBackAction.DismissRemovalDialog,
            libraryBackAction(
                hasPendingRemoval = true,
                itemMenuOpen = true,
                sortMenuOpen = true,
                selectionActive = true,
            ),
        )
    }

    @Test
    fun `open item menu closes before sort menu and selection`() {
        assertEquals(
            LibraryBackAction.DismissItemMenu,
            libraryBackAction(
                hasPendingRemoval = false,
                itemMenuOpen = true,
                sortMenuOpen = true,
                selectionActive = true,
            ),
        )
    }

    @Test
    fun `open sort menu closes before exiting selection mode`() {
        assertEquals(
            LibraryBackAction.DismissSortMenu,
            libraryBackAction(
                hasPendingRemoval = false,
                itemMenuOpen = false,
                sortMenuOpen = true,
                selectionActive = true,
            ),
        )
    }

    @Test
    fun `selection mode exits when no overlay is open`() {
        assertEquals(
            LibraryBackAction.ExitSelection,
            libraryBackAction(
                hasPendingRemoval = false,
                itemMenuOpen = false,
                sortMenuOpen = false,
                selectionActive = true,
            ),
        )
    }

    @Test
    fun `nothing is intercepted when idle so system back keeps default behavior`() {
        assertEquals(
            LibraryBackAction.None,
            libraryBackAction(
                hasPendingRemoval = false,
                itemMenuOpen = false,
                sortMenuOpen = false,
                selectionActive = false,
            ),
        )
    }
}
