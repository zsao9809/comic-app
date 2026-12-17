package com.baimiao.reader.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectedTextSearchQueryTest {
    @Test
    fun `short text is unchanged`() {
        assertEquals("夜行星", normalizeSelectedSearchQuery("夜行星"))
        assertEquals("hello world", normalizeSelectedSearchQuery("hello world"))
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        assertEquals("夜行星", normalizeSelectedSearchQuery("  夜行星  "))
        assertEquals("CTY", normalizeSelectedSearchQuery("\tCTY\n"))
    }

    @Test
    fun `whitespace runs including newlines and tabs collapse to single ASCII space`() {
        assertEquals("hello world", normalizeSelectedSearchQuery("  hello \n\t world  "))
        assertEquals("a b c", normalizeSelectedSearchQuery("a\r\n\r\n  b\t\tc"))
        assertEquals("A B", normalizeSelectedSearchQuery("A\u3000\u3000B"))
    }

    @Test
    fun `blank and whitespace-only selections return empty`() {
        assertEquals("", normalizeSelectedSearchQuery(""))
        assertEquals("", normalizeSelectedSearchQuery("   "))
        assertEquals("", normalizeSelectedSearchQuery("\n\t\r\n"))
        assertEquals("", normalizeSelectedSearchQuery("\u3000"))
    }

    @Test
    fun `chinese text is capped at 60 characters`() {
        val text = "漫".repeat(70)
        val result = normalizeSelectedSearchQuery(text)
        assertEquals(60, result.length)
        assertEquals("漫".repeat(60), result)
    }

    @Test
    fun `long text is capped at 60 by default`() {
        val result = normalizeSelectedSearchQuery("a".repeat(70))
        assertEquals(60, result.length)
        assertEquals("a".repeat(60), result)
    }

    @Test
    fun `custom max length is respected and zero returns empty`() {
        assertEquals("abc", normalizeSelectedSearchQuery("abcdef", maxLength = 3))
        assertEquals("", normalizeSelectedSearchQuery("abc", maxLength = 0))
        assertEquals("", normalizeSelectedSearchQuery("abc", maxLength = -5))
    }

    @Test
    fun `surrogate pair is not split at the cap boundary`() {
        // "a" + emoji (2 UTF-16 units) + "b": units are [a, high, low, b].
        val text = "a\uD83D\uDE00b"
        assertEquals("a", normalizeSelectedSearchQuery(text, maxLength = 2))
        assertEquals("a\uD83D\uDE00", normalizeSelectedSearchQuery(text, maxLength = 3))
        assertEquals(text, normalizeSelectedSearchQuery(text, maxLength = 4))
    }

    @Test
    fun `cap counts normalized whitespace`() {
        val raw = "  " + "a".repeat(30) + "\n\n" + "b".repeat(30) + "  "
        val result = normalizeSelectedSearchQuery(raw)
        assertEquals(60, result.length)
        assertEquals("a".repeat(30) + " " + "b".repeat(29), result)
    }
}
