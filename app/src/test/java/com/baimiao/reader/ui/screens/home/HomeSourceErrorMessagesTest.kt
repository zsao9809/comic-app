package com.baimiao.reader.ui.screens.home

import com.baimiao.reader.core.model.SourceException
import com.baimiao.reader.core.model.toUserMessage as resolveUserMessage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSourceErrorMessagesTest {
    @Test
    fun `all source failures map to context-free user text without raw codes or jargon`() {
        val errors = listOf(
            SourceException.Network(),
            SourceException.Timeout(),
            SourceException.RateLimited(),
            SourceException.Http(404),
            SourceException.Http(418),
            SourceException.Http(500),
            SourceException.NotFound(),
            SourceException.Parse(),
            SourceException.Cancelled(),
            SourceException.Unknown(),
        )
        errors.forEach { error ->
            val message = error.resolveUserMessage()
            assertTrue(message.isNotBlank())
            assertFalse(message.contains("418"))
            assertFalse(message.contains("500"))
            assertFalse(message.contains("HTTP", ignoreCase = true))
            assertFalse(message.contains("错误码"))
            assertFalse(message.contains("数据格式"))
            assertFalse(message.contains("parse", ignoreCase = true))
        }
    }
}
