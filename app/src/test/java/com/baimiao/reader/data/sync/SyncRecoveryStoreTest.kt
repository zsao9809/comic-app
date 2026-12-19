package com.baimiao.reader.data.sync

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncRecoveryStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestRecoveryOps(
        private val delegate: RecoveryFileOps = LocalRecoveryFileOps(),
    ) : RecoveryFileOps {
        var failEnsureDirectory = false
        var failWritePrefix: String? = null
        var failCommitTarget: String? = null
        var failRestoreCommitTarget: String? = null
        private var latestCommitFailed = false

        override fun exists(file: File): Boolean = delegate.exists(file)

        override fun ensureDirectory(dir: File) {
            if (failEnsureDirectory) throw IOException("cannot create dir")
            delegate.ensureDirectory(dir)
        }

        override fun readBytes(file: File): ByteArray = delegate.readBytes(file)

        override fun writeTemp(dir: File, prefix: String, bytes: ByteArray): File {
            if (prefix == failWritePrefix) throw IOException("cannot write $prefix temp")
            return delegate.writeTemp(dir, prefix, bytes)
        }

        override fun commit(temp: File, target: File) {
            if (target.name == failCommitTarget) {
                if (target.name == "latest.json") latestCommitFailed = true
                throw IOException("cannot commit ${target.name}")
            }
            if (latestCommitFailed && target.name == failRestoreCommitTarget) {
                throw IOException("cannot restore ${target.name}")
            }
            delegate.commit(temp, target)
        }

        override fun delete(file: File) {
            delegate.delete(file)
        }

        override fun listFiles(dir: File): List<File> = delegate.listFiles(dir)
    }

    private fun snapshot(name: String, exportedAt: Long = 1000L): SyncPackage = SyncPackage(
        source = SOURCE_ANDROID,
        exportedAt = exportedAt,
        bookshelf = listOf(
            BookshelfRecord(
                comic = ComicRecord("s", "m-$name", name, "ongoing", "safe"),
                addedAt = 1L,
                updatedAt = 2L,
            ),
        ),
    )

    private fun readPackage(file: File): SyncPackage = SyncCodec.decode(file.readBytes())

    @Test
    fun `first snapshot creates latest only in baimiao-sync format`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops, clock = { 555L })
        val pkg = snapshot("one", exportedAt = 777L)

        val file = store.writeSnapshot(pkg)

        assertEquals(store.latestFile, file)
        assertTrue(store.latestFile.exists())
        assertFalse(store.previousFile.exists())
        assertEquals(pkg, readPackage(store.latestFile))
        val text = store.latestFile.readText(Charsets.UTF_8)
        assertTrue(text.contains("\"format\":\"baimiao-sync\""))
        assertTrue(text.contains("\"formatVersion\":1"))
        assertEquals(setOf("latest.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `snapshot without exportedAt uses store clock`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val store = SyncRecoveryStore(dir, TestRecoveryOps(), clock = { 4321L })
        store.writeSnapshot(snapshot("one").copy(exportedAt = null))
        assertEquals(4321L, readPackage(store.latestFile).exportedAt)
    }

    @Test
    fun `rotation keeps latest and previous only`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val store = SyncRecoveryStore(dir, TestRecoveryOps())
        val one = snapshot("one", 1L)
        val two = snapshot("two", 2L)
        val three = snapshot("three", 3L)

        store.writeSnapshot(one)
        store.writeSnapshot(two)
        assertEquals(two, readPackage(store.latestFile))
        assertEquals(one, readPackage(store.previousFile))

        store.writeSnapshot(three)
        assertEquals(three, readPackage(store.latestFile))
        assertEquals(two, readPackage(store.previousFile))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `stale temporary files are cleaned on successful write`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        dir.mkdirs()
        val stale = File(dir, "latest-stale.tmp")
        stale.writeText("old")
        val store = SyncRecoveryStore(dir, TestRecoveryOps())

        store.writeSnapshot(snapshot("one"))

        assertEquals(setOf("latest.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure staging new latest aborts and leaves snapshots untouched`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()
        val previousBefore = store.previousFile.readBytes()

        ops.failWritePrefix = "latest"
        val error = assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(error.message.orEmpty().contains("恢复快照"))
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(previousBefore.contentEquals(store.previousFile.readBytes()))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure staging previous snapshot aborts without modifying either file`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()
        val previousBefore = store.previousFile.readBytes()

        ops.failWritePrefix = "previous"
        assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(previousBefore.contentEquals(store.previousFile.readBytes()))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure staging previous backup aborts before modifying either file`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()
        val previousBefore = store.previousFile.readBytes()

        ops.failWritePrefix = "previous-backup"
        assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(previousBefore.contentEquals(store.previousFile.readBytes()))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure committing previous snapshot aborts without modifying either file`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()
        val previousBefore = store.previousFile.readBytes()

        ops.failCommitTarget = "previous.json"
        assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(previousBefore.contentEquals(store.previousFile.readBytes()))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure committing latest restores existing previous snapshot exactly`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()
        val previousBefore = store.previousFile.readBytes()

        ops.failCommitTarget = "latest.json"
        val error = assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(error.message.orEmpty().contains("恢复快照"))
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(previousBefore.contentEquals(store.previousFile.readBytes()))
        assertEquals(snapshot("two", 2L), readPackage(store.latestFile))
        assertEquals(snapshot("one", 1L), readPackage(store.previousFile))
        assertEquals(setOf("latest.json", "previous.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure committing latest when previous did not exist removes new previous`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        val latestBefore = store.latestFile.readBytes()
        assertFalse(store.previousFile.exists())

        ops.failCommitTarget = "latest.json"
        val error = assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("two", 2L)) }
        }
        assertTrue(error.message.orEmpty().contains("恢复快照"))
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertFalse(store.previousFile.exists())
        assertEquals(setOf("latest.json"), dir.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun `failure committing previous backup restore reports honest rollback failure and cleans temps`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "recovery")
        val ops = TestRecoveryOps()
        val store = SyncRecoveryStore(dir, ops)
        store.writeSnapshot(snapshot("one", 1L))
        store.writeSnapshot(snapshot("two", 2L))
        val latestBefore = store.latestFile.readBytes()

        ops.failCommitTarget = "latest.json"
        ops.failRestoreCommitTarget = "previous.json"
        val error = assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("three", 3L)) }
        }
        assertTrue(error.message.orEmpty().contains("回滚失败"))
        assertTrue(error.message.orEmpty().contains("恢复快照"))
        assertTrue(latestBefore.contentEquals(store.latestFile.readBytes()))
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `directory creation failure and invalid package fail before writing`(): Unit = runBlocking {
        val dir = File(tempFolder.root, "missing/recovery")
        val ops = TestRecoveryOps().apply { failEnsureDirectory = true }
        val store = SyncRecoveryStore(dir, ops)
        val dirError = assertThrows(SyncException::class.java) {
            runBlocking { store.writeSnapshot(snapshot("one")) }
        }
        assertTrue(dirError.message.orEmpty().contains("恢复快照"))
        assertFalse(dir.exists())

        val validDir = File(tempFolder.root, "valid-recovery")
        val validStore = SyncRecoveryStore(validDir, TestRecoveryOps())
        val invalid = SyncPackage(
            bookshelf = listOf(
                BookshelfRecord(
                    comic = ComicRecord("s", "m", "T", "not-a-status", "safe"),
                    addedAt = 1,
                    updatedAt = 2,
                ),
            ),
        )
        assertThrows(SyncException::class.java) {
            runBlocking { validStore.writeSnapshot(invalid) }
        }
        assertFalse(validDir.exists())
    }
}
