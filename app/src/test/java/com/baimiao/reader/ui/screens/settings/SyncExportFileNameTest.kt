package com.baimiao.reader.ui.screens.settings

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncExportFileNameTest {
    @Test
    fun `default export file name uses local date and time pattern`() {
        val time = LocalDateTime.of(2026, 12, 19, 8, 5, 42)

        assertEquals(
            "baimiao-sync-20261219-0805.json",
            defaultSyncExportFileName(time),
        )
    }

    @Test
    fun `default export file name pads month day hour and minute`() {
        val time = LocalDateTime.of(2026, 1, 2, 23, 59, 59)

        assertEquals(
            "baimiao-sync-20260102-2359.json",
            defaultSyncExportFileName(time),
        )
    }
}
