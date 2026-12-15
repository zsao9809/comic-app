package com.baimiao.reader.ui.screens.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLoadingSkeletonTest {
    @Test
    fun `loading skeleton is visible only during initial load without catalog content`() {
        assertTrue(
            homeLoadingSkeletonVisible(
                isInitialLoading = true,
                hasSections = false,
                hasFeatured = false,
            ),
        )
    }

    @Test
    fun `loading skeleton is hidden when not initial or when catalog content exists`() {
        assertFalse(
            homeLoadingSkeletonVisible(
                isInitialLoading = false,
                hasSections = false,
                hasFeatured = false,
            ),
        )
        assertFalse(
            homeLoadingSkeletonVisible(
                isInitialLoading = true,
                hasSections = true,
                hasFeatured = false,
            ),
        )
        assertFalse(
            homeLoadingSkeletonVisible(
                isInitialLoading = true,
                hasSections = false,
                hasFeatured = true,
            ),
        )
    }
}
