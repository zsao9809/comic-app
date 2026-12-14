package com.baimiao.reader.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorSearchTest {
    @Test
    fun `null and empty authors return null`() {
        assertNull(AuthorSearch.query(null))
        assertNull(AuthorSearch.query(""))
    }

    @Test
    fun `whitespace-only authors return null`() {
        assertNull(AuthorSearch.query("   "))
        assertNull(AuthorSearch.query("\t\n"))
        assertNull(AuthorSearch.query("　　"))
    }

    @Test
    fun `single author is trimmed`() {
        assertEquals("夜行星", AuthorSearch.query("  夜行星  "))
        assertEquals("CTY", AuthorSearch.query("\tCTY\n"))
    }

    @Test
    fun `multiple authors keep the full string with slash separator`() {
        assertEquals("A / B", AuthorSearch.query("A / B"))
        assertEquals("夜行星 / 柚子", AuthorSearch.query(" 夜行星 / 柚子 "))
    }

    @Test
    fun `multiple authors keep the full string with comma separator`() {
        assertEquals("A, B", AuthorSearch.query("A, B"))
        assertEquals("ちび丸, 笹本祐一", AuthorSearch.query("ちび丸, 笹本祐一"))
    }

    @Test
    fun `multiple authors keep the full string with ideographic separators`() {
        assertEquals("A、B", AuthorSearch.query("A、B"))
        assertEquals("A；B", AuthorSearch.query("A；B"))
        assertEquals("A;B", AuthorSearch.query("A;B"))
    }

    @Test
    fun `full-width spaces and separators are preserved inside the query`() {
        assertEquals("A　/　B", AuthorSearch.query("　A　/　B　"))
        assertEquals("A　／　B", AuthorSearch.query("A　／　B"))
    }
}
