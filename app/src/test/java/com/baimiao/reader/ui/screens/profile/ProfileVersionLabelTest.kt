package com.baimiao.reader.ui.screens.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileVersionLabelTest {
    @Test
    fun `profile version label strips debug suffix`() {
        assertEquals("1.0.0-preview.80", profileVersionLabel("1.0.0-preview.80-debug"))
    }

    @Test
    fun `profile version label leaves release version unchanged`() {
        assertEquals("1.0.0-preview.80", profileVersionLabel("1.0.0-preview.80"))
    }
}
