package com.baimiao.reader.data.download

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadStorageTest {
    @Test
    fun `enospc is classified as insufficient storage`() {
        val failure = DownloadStorage.storageFailureFor(
            IOException("write failed: ENOSPC (No space left on device)"),
        )

        assertEquals(DownloadStorageFailureKind.NO_SPACE, failure?.kind)
        assertTrue(failure!!.description.contains("存储空间不足"))
    }

    @Test
    fun `erofs is classified as read only storage`() {
        val failure = DownloadStorage.storageFailureFor(
            IOException("EROFS (Read-only file system)"),
        )

        assertEquals(DownloadStorageFailureKind.READ_ONLY, failure?.kind)
        assertTrue(failure!!.description.contains("存储不可写"))
    }

    @Test
    fun `plain network io error is not classified as storage`() {
        assertNull(DownloadStorage.storageFailureFor(IOException("connection reset by peer")))
    }

    @Test
    fun `write io error falls back to write failure`() {
        val failure = DownloadStorage.writeFailureFor(IOException("disk error"))

        assertEquals(DownloadStorageFailureKind.WRITE_FAILED, failure.kind)
        assertTrue(failure.description.contains("写入下载文件失败"))
    }

    @Test
    fun `preflight reports missing space with rounded megabytes`() {
        val required = 32L * 1024L * 1024L
        val available = required - 5L * 1024L * 1024L

        val failure = DownloadStorage.checkFreeSpace(available, required)

        assertEquals(DownloadStorageFailureKind.NO_SPACE, failure?.kind)
        assertTrue(failure!!.description.contains("5 MB"))
    }

    @Test
    fun `preflight passes when enough space is available`() {
        assertNull(
            DownloadStorage.checkFreeSpace(
                availableBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
                requiredBytes = DownloadStorage.MIN_ENQUEUE_FREE_BYTES,
            ),
        )
    }

    @Test
    fun `worker space estimate scales with pages and has a floor`() {
        assertEquals(DownloadStorage.MIN_WORKER_FREE_BYTES, DownloadStorage.requiredBytesForPages(1))
        assertEquals(
            100 * DownloadStorage.ESTIMATED_BYTES_PER_PAGE,
            DownloadStorage.requiredBytesForPages(100),
        )
    }
}
