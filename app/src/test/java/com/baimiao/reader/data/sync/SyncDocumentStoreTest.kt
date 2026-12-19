package com.baimiao.reader.data.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncDocumentStoreTest {
    private class TrackingInputStream(
        data: ByteArray,
        private val failOnRead: Boolean = false,
    ) : ByteArrayInputStream(data) {
        var closed = false
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (failOnRead) throw IOException("read failed")
            return super.read(b, off, len)
        }

        override fun close() {
            closed = true
            super.close()
        }
    }

    private class TrackingOutputStream(
        private val failOnWrite: Boolean = false,
        private val failOnFlush: Boolean = false,
    ) : OutputStream() {
        val written = ByteArrayOutputStream()
        var flushed = false
        var closed = false

        override fun write(b: Int) {
            if (failOnWrite) throw IOException("write failed")
            written.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (failOnWrite) throw IOException("write failed")
            written.write(b, off, len)
        }

        override fun flush() {
            if (failOnFlush) throw IOException("flush failed")
            flushed = true
        }

        override fun close() {
            closed = true
        }
    }

    private suspend fun expectFailure(block: suspend () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            return e
        }
        throw AssertionError("Expected SyncException")
    }

    @Test
    fun `readBounded accepts exact limit and rejects one byte over`() {
        val data = "12345".toByteArray()
        assertArrayEquals(data, SyncDocumentStreams.readBounded(ByteArrayInputStream(data), 5))
        try {
            SyncDocumentStreams.readBounded(ByteArrayInputStream("123456".toByteArray()), 5)
            fail("expected oversize failure")
        } catch (e: SyncException) {
            assertTrue(e.message.orEmpty().contains("过大"))
        }
    }

    @Test
    fun `read helper reads and closes stream`(): Unit = runBlocking {
        val stream = TrackingInputStream("payload".toByteArray())
        val bytes = SyncDocumentStreams.read({ stream }, maxBytes = 100)
        assertArrayEquals("payload".toByteArray(), bytes)
        assertTrue(stream.closed)
    }

    @Test
    fun `read helper maps open, security, IO and oversize failures`(): Unit = runBlocking {
        val nullError = expectFailure { SyncDocumentStreams.read({ null }, 100) }
        assertTrue(nullError.message.orEmpty().contains("无法读取"))

        val openError = expectFailure {
            SyncDocumentStreams.read({ throw SecurityException("denied") }, 100)
        }
        assertTrue(openError.message.orEmpty().contains("无法读取"))

        val failing = TrackingInputStream("data".toByteArray(), failOnRead = true)
        val ioError = expectFailure { SyncDocumentStreams.read({ failing }, 100) }
        assertTrue(ioError.message.orEmpty().contains("读取同步文件失败"))
        assertTrue(failing.closed)

        val oversize = TrackingInputStream("123456".toByteArray())
        val largeError = expectFailure { SyncDocumentStreams.read({ oversize }, 5) }
        assertTrue(largeError.message.orEmpty().contains("过大"))
        assertTrue(oversize.closed)
    }

    @Test
    fun `write helper writes flushes and closes stream`(): Unit = runBlocking {
        val output = TrackingOutputStream()
        SyncDocumentStreams.write({ output }, "backup".toByteArray(), maxBytes = 100)
        assertArrayEquals("backup".toByteArray(), output.written.toByteArray())
        assertTrue(output.flushed)
        assertTrue(output.closed)
    }

    @Test
    fun `write helper rejects oversize before opening target`(): Unit = runBlocking {
        var opened = false
        val error = expectFailure {
            SyncDocumentStreams.write(
                open = {
                    opened = true
                    TrackingOutputStream()
                },
                bytes = ByteArray(6),
                maxBytes = 5,
            )
        }
        assertTrue(error.message.orEmpty().contains("过大"))
        assertFalse(opened)
    }

    @Test
    fun `write helper maps open and IO failures and closes streams`(): Unit = runBlocking {
        val nullError = expectFailure { SyncDocumentStreams.write({ null }, "x".toByteArray(), 100) }
        assertTrue(nullError.message.orEmpty().contains("无法写入"))

        val openError = expectFailure {
            SyncDocumentStreams.write({ throw IllegalStateException("no provider") }, "x".toByteArray(), 100)
        }
        assertTrue(openError.message.orEmpty().contains("无法写入"))

        val failingWrite = TrackingOutputStream(failOnWrite = true)
        val writeError = expectFailure {
            SyncDocumentStreams.write({ failingWrite }, "x".toByteArray(), 100)
        }
        assertTrue(writeError.message.orEmpty().contains("写入导出文件失败"))
        assertTrue(failingWrite.closed)

        val failingFlush = TrackingOutputStream(failOnFlush = true)
        val flushError = expectFailure {
            SyncDocumentStreams.write({ failingFlush }, "x".toByteArray(), 100)
        }
        assertTrue(flushError.message.orEmpty().contains("写入导出文件失败"))
        assertTrue(failingFlush.closed)
    }

    @Test
    fun `readBounded handles empty stream`() {
        assertEquals(0, SyncDocumentStreams.readBounded(ByteArrayInputStream(ByteArray(0)), 5).size)
    }
}
