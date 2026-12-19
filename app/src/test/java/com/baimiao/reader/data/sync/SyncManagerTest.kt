package com.baimiao.reader.data.sync

import android.net.Uri
import com.baimiao.reader.core.TimeProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeLocalStore(
        initial: SyncPackage = SyncPackage(source = SOURCE_ANDROID, exportedAt = 0L),
    ) : SyncLocalStore {
        var current: SyncPackage = initial
        var exportFailure: Throwable? = null
        var mergeFailure: Throwable? = null
        var overwriteFailure: Throwable? = null
        var clearFailure: Throwable? = null
        val mergedPackages = mutableListOf<SyncPackage>()
        val overwrittenPackages = mutableListOf<SyncPackage>()
        var clearCalls = 0

        override suspend fun exportPackage(nowMillis: Long): SyncPackage {
            exportFailure?.let { throw it }
            return current.copy(exportedAt = nowMillis)
        }

        override suspend fun mergePackage(pkg: SyncPackage): MergeOutcome {
            mergeFailure?.let { throw it }
            mergedPackages += pkg
            val local = current
            var inserted = 0
            var replaced = 0
            var skipped = 0

            val shelf = local.bookshelf.associateBy { it.key }.toMutableMap()
            for (record in pkg.bookshelf) {
                val existing = shelf[record.key]
                when {
                    existing == null -> {
                        shelf[record.key] = record
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        shelf[record.key] = record
                        replaced++
                    }
                    else -> skipped++
                }
            }
            val history = local.history.associateBy { it.key }.toMutableMap()
            for (record in pkg.history) {
                val existing = history[record.key]
                when {
                    existing == null -> {
                        history[record.key] = record
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        history[record.key] = record
                        replaced++
                    }
                    else -> skipped++
                }
            }
            val progress = local.chapterProgress.associateBy { it.key }.toMutableMap()
            for (record in pkg.chapterProgress) {
                val existing = progress[record.key]
                when {
                    existing == null -> {
                        progress[record.key] = record
                        inserted++
                    }
                    record.updatedAt > existing.updatedAt -> {
                        progress[record.key] = record
                        replaced++
                    }
                    else -> skipped++
                }
            }
            current = local.copy(
                bookshelf = shelf.values.sortedWith { a, b ->
                    compareKeys(a.comic.sourceId, a.comic.id, b.comic.sourceId, b.comic.id)
                },
                history = history.values.sortedWith { a, b ->
                    compareKeys(a.sourceId, a.mangaId, b.sourceId, b.mangaId)
                },
                chapterProgress = progress.values.sortedWith { a, b ->
                    compareKeys(a.sourceId, a.chapterId, b.sourceId, b.chapterId)
                },
            )
            return MergeOutcome(
                sourceCounts = pkg.counts,
                localCounts = current.counts,
                inserted = inserted,
                replaced = replaced,
                skipped = skipped,
            )
        }

        override suspend fun overwritePackage(pkg: SyncPackage): SyncCounts {
            overwriteFailure?.let { throw it }
            overwrittenPackages += pkg
            current = pkg.copy()
            return pkg.counts
        }

        override suspend fun clearLocalSyncData() {
            clearFailure?.let { throw it }
            clearCalls++
            current = SyncPackage(exportedAt = 0L)
        }
    }

    private class FakeWebDav : WebDavTransport {
        var remote: ByteArray? = null
        var getFailure: Throwable? = null
        var putFailure: Throwable? = null
        var testFailure: Throwable? = null
        val getConfigs = mutableListOf<WebDavConfig>()
        val putRequests = mutableListOf<Pair<WebDavConfig, ByteArray>>()
        val testConfigs = mutableListOf<WebDavConfig>()

        override suspend fun testConnection(config: WebDavConfig) {
            testConfigs += config
            testFailure?.let { throw it }
        }

        override suspend fun get(config: WebDavConfig): ByteArray? {
            getConfigs += config
            getFailure?.let { throw it }
            return remote
        }

        override suspend fun put(config: WebDavConfig, bytes: ByteArray) {
            putRequests += config to bytes
            putFailure?.let { throw it }
        }
    }

    private class FakeConfigRepository : WebDavConfigRepository {
        var stored: WebDavConfig? = null
        var saveCalls = 0

        override suspend fun load(): WebDavConfig? = stored

        override suspend fun save(config: WebDavConfig): WebDavConfig {
            saveCalls++
            val candidate = if (config.password.isEmpty() && stored != null) {
                config.copy(password = stored!!.password)
            } else {
                config
            }
            val normalized = WebDavConfigValidator.validateAndNormalize(candidate)
            stored = normalized
            return normalized
        }
    }

    private class FakeDocumentIo : SyncDocumentIo {
        val files = mutableMapOf<String, ByteArray>()
        var readFailure: Throwable? = null
        var writeFailure: Throwable? = null
        val writes = mutableListOf<Pair<String, ByteArray>>()

        override suspend fun readBytes(uri: Uri): ByteArray {
            readFailure?.let { throw it }
            return files[uri.toString()] ?: throw SyncException("读取导入文件失败，请选择文件")
        }

        override suspend fun writeBytes(uri: Uri, bytes: ByteArray) {
            writeFailure?.let { throw it }
            writes += uri.toString() to bytes
            files[uri.toString()] = bytes
        }
    }

    private class TestRecoveryOps : RecoveryFileOps {
        private val delegate = LocalRecoveryFileOps()
        var failWritePrefix: String? = null
        var failCommitTarget: String? = null
        var failRestoreCommitTarget: String? = null
        private var latestCommitFailed = false

        override fun exists(file: File): Boolean = delegate.exists(file)
        override fun ensureDirectory(dir: File) = delegate.ensureDirectory(dir)
        override fun readBytes(file: File): ByteArray = delegate.readBytes(file)
        override fun writeTemp(dir: File, prefix: String, bytes: ByteArray): File {
            if (prefix == failWritePrefix) throw IOException("injected write failure")
            return delegate.writeTemp(dir, prefix, bytes)
        }

        override fun commit(temp: File, target: File) {
            if (target.name == failCommitTarget) {
                if (target.name == "latest.json") latestCommitFailed = true
                throw IOException("injected commit failure")
            }
            if (latestCommitFailed && target.name == failRestoreCommitTarget) {
                throw IOException("injected restore failure")
            }
            delegate.commit(temp, target)
        }

        override fun delete(file: File) = delegate.delete(file)
        override fun listFiles(dir: File): List<File> = delegate.listFiles(dir)
    }

    private inner class Harness(
        initial: SyncPackage = SyncPackage(source = SOURCE_ANDROID, exportedAt = 0L),
    ) {
        val local = FakeLocalStore(initial)
        val webDav = FakeWebDav()
        val configs = FakeConfigRepository()
        val documents = FakeDocumentIo()
        val recoveryOps = TestRecoveryOps()
        val recovery = SyncRecoveryStore(
            directory = File(tempFolder.root, "recovery-${System.nanoTime()}"),
            fileOps = recoveryOps,
        )
        var now = 5_000L
        val manager = SyncManager(
            localStore = local,
            webDav = webDav,
            configStore = configs,
            documents = documents,
            recoveryStore = recovery,
            time = TimeProvider { now },
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    private fun config(password: String = SECRET_PASSWORD) = WebDavConfig(
        serverUrl = "https://dav.example.com/dav/",
        username = SECRET_USERNAME,
        password = password,
        remoteDir = "Baimiao",
        fileName = "baimiao-sync.json",
    )

    private fun uri(name: String = "backup.json"): Uri = Uri.parse("content://baimiao.test/$name")

    private fun shelf(id: String, title: String = "T-$id", updatedAt: Long = 10L) = BookshelfRecord(
        comic = ComicRecord("dongman", id, title, "ongoing", "safe"),
        addedAt = 1L,
        updatedAt = updatedAt,
    )

    private fun history(mangaId: String, title: String = "H-$mangaId", updatedAt: Long = 10L) = HistoryRecord(
        sourceId = "dongman",
        mangaId = mangaId,
        comicTitle = title,
        chapterId = "c-$mangaId",
        chapterTitle = "CT",
        pageIndex = 0,
        pageCount = 10,
        updatedAt = updatedAt,
    )

    private fun progress(chapterId: String, title: String = "P-$chapterId", updatedAt: Long = 10L) =
        ChapterProgressRecord(
            sourceId = "dongman",
            chapterId = chapterId,
            mangaId = "m1",
            mangaTitle = "MT",
            chapterTitle = title,
            pageIndex = 0,
            pageCount = 10,
            completed = false,
            updatedAt = updatedAt,
        )

    private fun pkg(
        bookshelf: List<BookshelfRecord> = emptyList(),
        history: List<HistoryRecord> = emptyList(),
        progress: List<ChapterProgressRecord> = emptyList(),
        exportedAt: Long? = 100L,
    ) = SyncPackage(
        source = SOURCE_ANDROID,
        exportedAt = exportedAt,
        bookshelf = bookshelf,
        history = history,
        chapterProgress = progress,
    )

    private suspend fun expectFailure(block: suspend () -> Unit): SyncException {
        try {
            block()
        } catch (e: SyncException) {
            return e
        }
        throw AssertionError("Expected SyncException")
    }

    private fun assertNoCredentials(text: String) {
        assertFalse(text.contains(SECRET_PASSWORD))
        assertFalse(text.contains(SECRET_USERNAME))
        assertFalse(text.contains("Authorization"))
        assertFalse(text.contains("Basic "))
    }

    @Test
    fun `config save validates normalizes keeps password and loads`(): Unit = runBlocking {
        val harness = Harness()
        assertNull(harness.manager.loadSavedConfig())

        val saved = harness.manager.saveConfig(
            config().copy(serverUrl = " https://dav.example.com/dav ", remoteDir = " /Sync/ ", password = "pw-1"),
        )
        assertEquals("https://dav.example.com/dav/", saved.serverUrl)
        assertEquals("Sync", saved.remoteDir)
        assertEquals("pw-1", saved.password)
        assertEquals(saved, harness.configs.stored)
        assertEquals(saved, harness.manager.loadSavedConfig())

        val kept = harness.manager.saveConfig(saved.copy(password = "", remoteDir = "Other"))
        assertEquals("pw-1", kept.password)
        assertEquals("Other", kept.remoteDir)
        assertEquals(kept, harness.manager.loadSavedConfig())
        assertEquals(2, harness.configs.saveCalls)

        val invalid = expectFailure {
            harness.manager.saveConfig(config().copy(serverUrl = "http://dav.example.com/dav/"))
        }
        assertTrue(invalid.message.orEmpty().contains("HTTPS"))
        assertEquals(2, harness.configs.saveCalls)
    }

    @Test
    fun `save config with empty password requires a stored password or fresh input`(): Unit = runBlocking {
        val harness = Harness()
        val missing = expectFailure {
            harness.manager.saveConfig(config().copy(password = ""))
        }
        assertEquals("请填写 WebDAV 密码", missing.message)
        assertNull(harness.configs.stored)

        val blankUser = expectFailure {
            harness.manager.saveConfig(config().copy(username = "   "))
        }
        assertTrue(blankUser.message.orEmpty().contains("用户名"))

        val seeded = harness.manager.saveConfig(
            config().copy(
                serverUrl = "https://dav.example.com/dav",
                username = "  alice  ",
                password = "saved-pw",
            ),
        )
        assertEquals("https://dav.example.com/dav/", seeded.serverUrl)
        assertEquals("alice", seeded.username)

        val reused = harness.manager.saveConfig(
            seeded.copy(
                serverUrl = "https://dav.example.com/dav2",
                username = "  bob  ",
                password = "",
                remoteDir = " /Other/ ",
            ),
        )
        assertEquals("https://dav.example.com/dav2/", reused.serverUrl)
        assertEquals("bob", reused.username)
        assertEquals("Other", reused.remoteDir)
        assertEquals("saved-pw", reused.password)
        assertEquals(reused, harness.manager.loadSavedConfig())
    }

    @Test
    fun `test connection validates config before delegating`(): Unit = runBlocking {
        val harness = Harness()
        val cfg = config()
        harness.manager.testConnection(cfg)
        assertEquals(listOf(cfg), harness.webDav.testConfigs)

        val invalid = expectFailure {
            harness.manager.testConnection(cfg.copy(serverUrl = "http://dav.example.com/dav/"))
        }
        assertTrue(invalid.message.orEmpty().contains("HTTPS"))
        assertEquals(1, harness.webDav.testConfigs.size)

        val blankUsername = expectFailure {
            harness.manager.testConnection(cfg.copy(username = "   "))
        }
        assertTrue(blankUsername.message.orEmpty().contains("用户名"))
        val emptyPassword = expectFailure {
            harness.manager.testConnection(cfg.copy(password = ""))
        }
        assertEquals("请填写 WebDAV 密码", emptyPassword.message)
        assertEquals(1, harness.webDav.testConfigs.size)

        harness.webDav.testFailure = IllegalStateException("network down")
        val failure = expectFailure { harness.manager.testConnection(cfg) }
        assertTrue(failure.message.orEmpty().isNotBlank())
        assertNoCredentials(failure.message.orEmpty())
    }

    @Test
    fun `synchronize creates cloud file on 404 and uploads full local package`(): Unit = runBlocking {
        val localPackage = pkg(
            bookshelf = listOf(shelf("m1")),
            history = listOf(history("m1")),
            progress = listOf(progress("c1")),
        )
        val harness = Harness(localPackage)
        harness.now = 5_000L
        harness.webDav.remote = null

        val result = harness.manager.synchronize(config())

        assertEquals(SyncCounts(1, 1, 1), result.counts)
        assertEquals("同步完成，已创建云端文件：书架 1，历史 1，进度 1", result.message)
        assertEquals(listOf(config()), harness.webDav.getConfigs)
        assertEquals(1, harness.local.mergedPackages.size)
        assertEquals(SyncCounts(0, 0, 0), harness.local.mergedPackages.single().counts)
        assertEquals(1, harness.webDav.putRequests.size)
        assertEquals(config(), harness.webDav.putRequests.single().first)
        val uploadedBytes = harness.webDav.putRequests.single().second
        val uploaded = SyncCodec.decode(uploadedBytes)
        assertEquals(SOURCE_ANDROID, uploaded.source)
        assertEquals(5_000L, uploaded.exportedAt)
        assertEquals(SyncCounts(1, 1, 1), uploaded.counts)
        assertEquals("m1", uploaded.bookshelf.single().comic.id)
        assertNoCredentials(String(uploadedBytes, Charsets.UTF_8))
    }

    @Test
    fun `synchronize merges existing remote package then uploads union`(): Unit = runBlocking {
        val localPackage = pkg(bookshelf = listOf(shelf("local-only", "本地", 100L)))
        val remotePackage = pkg(
            bookshelf = listOf(shelf("m1", "云端", 200L)),
            history = listOf(history("m1")),
            exportedAt = 1_234L,
        )
        val harness = Harness(localPackage)
        harness.webDav.remote = SyncCodec.encodeToBytes(remotePackage)
        harness.now = 6_000L

        val result = harness.manager.synchronize(config())

        assertEquals(SyncCounts(2, 1, 0), result.counts)
        assertEquals("同步完成：书架 2，历史 1，进度 0", result.message)
        assertEquals(1, harness.local.mergedPackages.size)
        assertEquals(SyncCodec.decode(SyncCodec.encodeToBytes(remotePackage)), harness.local.mergedPackages.single())
        val uploaded = SyncCodec.decode(harness.webDav.putRequests.single().second)
        assertEquals(6_000L, uploaded.exportedAt)
        assertEquals(setOf("local-only", "m1"), uploaded.bookshelf.map { it.comic.id }.toSet())
        assertEquals(listOf("m1"), uploaded.history.map { it.mangaId })
        assertEquals(1, harness.webDav.putRequests.size)
    }

    @Test
    fun `synchronize get parse and version failures never merge or upload`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local")))
        val harness = Harness(initial)

        harness.webDav.getFailure = SyncException("网络请求超时，请检查网络连接或稍后重试")
        val getError = expectFailure { harness.manager.synchronize(config()) }
        assertTrue(getError.message.orEmpty().contains("超时"))
        assertTrue(harness.local.mergedPackages.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())
        assertEquals(initial, harness.local.current)

        harness.webDav.getFailure = IllegalStateException("boom")
        val unexpected = expectFailure { harness.manager.synchronize(config()) }
        assertTrue(unexpected.message.orEmpty().isNotBlank())

        harness.webDav.getFailure = null
        harness.webDav.remote = "not json".toByteArray()
        val parseError = expectFailure { harness.manager.synchronize(config()) }
        assertTrue(parseError.message.orEmpty().isNotBlank())
        assertTrue(harness.local.mergedPackages.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())

        harness.webDav.remote = """{"format":"baimiao-sync","formatVersion":2,"source":"windows","tables":{}}""".toByteArray()
        val versionError = expectFailure { harness.manager.synchronize(config()) }
        assertEquals("同步文件来自更新版本的应用，请先升级", versionError.message)
        assertTrue(harness.local.mergedPackages.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())

        harness.webDav.remote =
            """{"format":"baimiao-sync","formatVersion":1,"source":"windows","tables":{"bookshelf":[{"comic":{"sourceId":"s","id":"m","title":"T","status":"invalid","contentRating":"safe"},"addedAt":1,"updatedAt":2}]}}""".toByteArray()
        val enumError = expectFailure { harness.manager.synchronize(config()) }
        assertTrue(enumError.message.orEmpty().isNotBlank())
        assertTrue(harness.local.mergedPackages.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())
        assertEquals(initial, harness.local.current)
    }

    @Test
    fun `synchronize merge failure does not upload`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local")))
        val harness = Harness(initial)
        harness.webDav.remote = SyncCodec.encodeToBytes(pkg(bookshelf = listOf(shelf("remote"))))
        harness.local.mergeFailure = IllegalStateException("db failure")

        val error = expectFailure { harness.manager.synchronize(config()) }

        assertTrue(error.message.orEmpty().isNotBlank())
        assertEquals(initial, harness.local.current)
        assertTrue(harness.webDav.putRequests.isEmpty())
    }

    @Test
    fun `synchronize upload failure after merge keeps local data and explains retry`(): Unit = runBlocking {
        val harness = Harness(pkg(exportedAt = 0L))
        harness.webDav.remote = SyncCodec.encodeToBytes(
            pkg(bookshelf = listOf(shelf("merged", "已合并", 200L))),
        )
        harness.webDav.putFailure = SyncException("权限不足：当前 WebDAV 账号没有执行“上传同步文件”的权限")

        val error = expectFailure { harness.manager.synchronize(config()) }

        val message = error.message.orEmpty()
        assertTrue(message.contains("本地已合并，但上传云端失败"))
        assertTrue(message.contains("可重试“上传云端”或再次同步"))
        assertTrue(message.contains("权限不足"))
        assertNoCredentials(message)
        assertEquals(1, harness.local.mergedPackages.size)
        assertEquals(listOf("merged"), harness.local.current.bookshelf.map { it.comic.id })
        assertEquals(1, harness.webDav.putRequests.size)
        assertTrue(harness.local.overwrittenPackages.isEmpty())

        // Failure while exporting after a committed merge reports the same partial-failure semantics.
        val second = Harness(pkg(exportedAt = 0L))
        second.webDav.remote = SyncCodec.encodeToBytes(pkg(bookshelf = listOf(shelf("merged2"))))
        second.local.exportFailure = IllegalStateException("export failed after merge")
        val exportError = expectFailure { second.manager.synchronize(config()) }
        assertTrue(exportError.message.orEmpty().contains("本地已合并，但上传云端失败"))
        assertEquals(1, second.local.mergedPackages.size)
        assertTrue(second.webDav.putRequests.isEmpty())
    }

    @Test
    fun `upload exports local package and puts without GET`(): Unit = runBlocking {
        val localPackage = pkg(
            bookshelf = listOf(shelf("m1"), shelf("m2")),
            history = listOf(history("m1")),
            progress = listOf(progress("c1"), progress("c2"), progress("c3")),
        )
        val harness = Harness(localPackage)
        harness.now = 8_888L
        // Even if the cloud has extra records, upload overwrites it with the full local package
        // without performing a GET.
        harness.webDav.remote = SyncCodec.encodeToBytes(
            pkg(bookshelf = listOf(shelf("cloud-only", "云端独有"))),
        )

        val result = harness.manager.upload(config())

        assertEquals(SyncCounts(2, 1, 3), result.counts)
        assertEquals("上传完成：书架 2，历史 1，进度 3", result.message)
        assertTrue(harness.webDav.getConfigs.isEmpty())
        assertEquals(1, harness.webDav.putRequests.size)
        val uploaded = SyncCodec.decode(harness.webDav.putRequests.single().second)
        assertEquals(localPackage.copy(exportedAt = 8_888L).sortedForTest(), uploaded)
        assertTrue(uploaded.bookshelf.none { it.comic.id == "cloud-only" })

        harness.webDav.putFailure = SyncException("认证失败：WebDAV 用户名或密码（应用专用密码）错误，请检查配置后重试")
        val failure = expectFailure { harness.manager.upload(config()) }
        assertTrue(failure.message.orEmpty().contains("上传云端失败"))
        assertTrue(failure.message.orEmpty().contains("认证失败"))
        assertNoCredentials(failure.message.orEmpty())
        assertTrue(harness.webDav.getConfigs.isEmpty())
    }

    private fun SyncPackage.sortedForTest(): SyncPackage = SyncValidator.sorted(this)

    @Test
    fun `download merge merges remote package without uploading`(): Unit = runBlocking {
        val remotePackage = pkg(
            bookshelf = listOf(shelf("m1")),
            history = listOf(history("m1"), history("m2")),
            progress = listOf(progress("c1"), progress("c2"), progress("c3")),
            exportedAt = 321L,
        )
        val harness = Harness()
        harness.webDav.remote = SyncCodec.encodeToBytes(remotePackage)

        val result = harness.manager.downloadMerge(config())

        assertEquals(SyncCounts(1, 2, 3), result.counts)
        assertEquals("下载合并完成：书架 1，历史 2，进度 3", result.message)
        assertEquals(1, harness.local.mergedPackages.size)
        assertEquals(remotePackage.sortedForTest(), harness.local.mergedPackages.single())
        assertTrue(harness.webDav.putRequests.isEmpty())
        assertEquals(1, harness.webDav.getConfigs.size)

        // 404 -> readable hint, no local change and no PUT.
        val notFound = Harness(pkg(bookshelf = listOf(shelf("local"))))
        notFound.webDav.remote = null
        val notFoundError = expectFailure { notFound.manager.downloadMerge(config()) }
        assertEquals("云端尚无同步文件，未改动本地", notFoundError.message)
        assertTrue(notFound.local.mergedPackages.isEmpty())
        assertTrue(notFound.webDav.putRequests.isEmpty())
        assertEquals(listOf("local"), notFound.local.current.bookshelf.map { it.comic.id })

        // Invalid remote package -> no merge, no PUT.
        val invalidHarness = Harness()
        invalidHarness.webDav.remote = "{\"format\":\"baimiao-sync\"}".toByteArray()
        val invalidError = expectFailure { invalidHarness.manager.downloadMerge(config()) }
        assertTrue(invalidError.message.orEmpty().isNotBlank())
        assertTrue(invalidHarness.local.mergedPackages.isEmpty())
        assertTrue(invalidHarness.webDav.putRequests.isEmpty())

        val networkHarness = Harness()
        networkHarness.webDav.getFailure = SyncException("网络请求失败，请检查网络连接后重试")
        val networkError = expectFailure { networkHarness.manager.downloadMerge(config()) }
        assertTrue(networkError.message.orEmpty().contains("网络"))
        assertTrue(networkHarness.local.mergedPackages.isEmpty())
    }

    @Test
    fun `export backup writes package bytes and maps document failures`(): Unit = runBlocking {
        val localPackage = pkg(
            bookshelf = listOf(shelf("m1")),
            history = listOf(history("m1"), history("m2")),
        )
        val harness = Harness(localPackage)
        harness.now = 4_321L
        val target = uri("export.json")

        val result = harness.manager.exportBackup(target)

        assertEquals(SyncCounts(1, 2, 0), result.counts)
        assertEquals("导出完成：书架 1，历史 2，进度 0", result.message)
        assertEquals(1, harness.documents.writes.size)
        assertEquals(target.toString(), harness.documents.writes.single().first)
        val written = harness.documents.writes.single().second
        val decoded = SyncCodec.decode(written)
        assertEquals(localPackage.copy(exportedAt = 4_321L).sortedForTest(), decoded)
        assertTrue(harness.webDav.getConfigs.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())
        assertTrue(harness.local.mergedPackages.isEmpty())
        assertNoCredentials(String(written, Charsets.UTF_8))

        harness.documents.writeFailure = SyncException("写入导出文件失败，请检查存储空间或保存位置")
        val failure = expectFailure { harness.manager.exportBackup(target) }
        assertTrue(failure.message.orEmpty().contains("写入导出文件失败"))
    }

    @Test
    fun `import merge validates document then merges without network`(): Unit = runBlocking {
        val remotePackage = pkg(
            bookshelf = listOf(shelf("m1")),
            history = listOf(history("m1")),
            progress = listOf(progress("c1")),
            exportedAt = 999L,
        )
        val harness = Harness()
        val target = uri("import.json")
        harness.documents.files[target.toString()] = SyncCodec.encodeToBytes(remotePackage)

        val result = harness.manager.importMerge(target)

        assertEquals(SyncCounts(1, 1, 1), result.counts)
        assertEquals("导入完成：书架 1，历史 1，进度 1", result.message)
        assertEquals(1, harness.local.mergedPackages.size)
        assertEquals(remotePackage.sortedForTest(), harness.local.mergedPackages.single())
        assertTrue(harness.webDav.getConfigs.isEmpty())
        assertTrue(harness.webDav.putRequests.isEmpty())

        val invalid = Harness(pkg(bookshelf = listOf(shelf("local"))))
        invalid.documents.files[target.toString()] = "{broken".toByteArray()
        val invalidError = expectFailure { invalid.manager.importMerge(target) }
        assertTrue(invalidError.message.orEmpty().isNotBlank())
        assertTrue(invalid.local.mergedPackages.isEmpty())
        assertEquals(listOf("local"), invalid.local.current.bookshelf.map { it.comic.id })

        invalid.documents.files[target.toString()] =
            """{"format":"baimiao-sync","formatVersion":2,"source":"windows","tables":{}}""".toByteArray()
        val versionError = expectFailure { invalid.manager.importMerge(target) }
        assertEquals("同步文件来自更新版本的应用，请先升级", versionError.message)
        assertTrue(invalid.local.mergedPackages.isEmpty())

        val missing = Harness()
        val missingError = expectFailure { missing.manager.importMerge(target) }
        assertTrue(missingError.message.orEmpty().isNotBlank())
        assertTrue(missing.local.mergedPackages.isEmpty())

        val failureHarness = Harness()
        failureHarness.documents.readFailure = SyncException("无法读取所选文件，请重新选择")
        val readError = expectFailure { failureHarness.manager.importMerge(target) }
        assertTrue(readError.message.orEmpty().contains("无法读取"))
        assertTrue(failureHarness.local.mergedPackages.isEmpty())
    }

    @Test
    fun `overwrite import snapshots current local data before replacing and rotates recovery`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local-old", "本地旧")))
        val firstDoc = pkg(
            bookshelf = listOf(shelf("imported-new", "导入新", 200L)),
            history = listOf(history("m1")),
            progress = listOf(progress("c1")),
        )
        val secondDoc = pkg(bookshelf = listOf(shelf("second-import", "第二次", 300L)))
        val harness = Harness(initial)
        harness.now = 7_000L
        val firstUri = uri("first.json")
        val secondUri = uri("second.json")
        harness.documents.files[firstUri.toString()] = SyncCodec.encodeToBytes(firstDoc)
        harness.documents.files[secondUri.toString()] = SyncCodec.encodeToBytes(secondDoc)

        val result = harness.manager.overwriteImport(firstUri)

        assertEquals(SyncCounts(1, 1, 1), result.counts)
        assertEquals("覆盖导入完成：书架 1，历史 1，进度 1", result.message)
        assertEquals(listOf(firstDoc.sortedForTest()), harness.local.overwrittenPackages)
        assertEquals(listOf("imported-new"), harness.local.current.bookshelf.map { it.comic.id })
        assertTrue(harness.recovery.latestFile.exists())
        assertFalse(harness.recovery.previousFile.exists())
        val firstSnapshot = SyncCodec.decode(harness.recovery.latestFile.readBytes())
        assertEquals(initial.copy(exportedAt = 7_000L).sortedForTest(), firstSnapshot)
        assertEquals(SOURCE_ANDROID, firstSnapshot.source)

        harness.now = 8_000L
        harness.manager.overwriteImport(secondUri)

        val latest = SyncCodec.decode(harness.recovery.latestFile.readBytes())
        val previous = SyncCodec.decode(harness.recovery.previousFile.readBytes())
        assertEquals(firstDoc.copy(exportedAt = 8_000L).sortedForTest(), latest)
        assertEquals(firstSnapshot, previous)
        assertEquals(
            setOf("latest.json", "previous.json"),
            harness.recovery.directory.listFiles()!!.map { it.name }.toSet(),
        )
        assertTrue(harness.webDav.putRequests.isEmpty())
        assertTrue(harness.webDav.getConfigs.isEmpty())
    }

    @Test
    fun `overwrite import invalid file leaves recovery and local data untouched`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local")))
        val harness = Harness(initial)
        val validUri = uri("seed.json")
        harness.documents.files[validUri.toString()] = SyncCodec.encodeToBytes(
            pkg(bookshelf = listOf(shelf("seed"))),
        )
        harness.manager.overwriteImport(validUri)
        val localAfterSeed = harness.local.current
        val overwrittenCount = harness.local.overwrittenPackages.size
        val latestBefore = harness.recovery.latestFile.readBytes()
        val previousExists = harness.recovery.previousFile.exists()

        val badUri = uri("bad.json")
        harness.documents.files[badUri.toString()] = "{not valid".toByteArray()
        val badError = expectFailure { harness.manager.overwriteImport(badUri) }
        assertTrue(badError.message.orEmpty().isNotBlank())
        assertEquals(overwrittenCount, harness.local.overwrittenPackages.size)
        assertEquals(localAfterSeed, harness.local.current)
        assertTrue(latestBefore.contentEquals(harness.recovery.latestFile.readBytes()))
        assertEquals(previousExists, harness.recovery.previousFile.exists())

        harness.documents.files[badUri.toString()] =
            """{"format":"baimiao-sync","formatVersion":2,"source":"windows","tables":{}}""".toByteArray()
        val versionError = expectFailure { harness.manager.overwriteImport(badUri) }
        assertEquals("同步文件来自更新版本的应用，请先升级", versionError.message)
        assertEquals(overwrittenCount, harness.local.overwrittenPackages.size)
        assertEquals(localAfterSeed, harness.local.current)
        assertTrue(latestBefore.contentEquals(harness.recovery.latestFile.readBytes()))
    }

    @Test
    fun `overwrite import aborts before database clear on any recovery snapshot failure`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local", "本地")))
        val imported = pkg(bookshelf = listOf(shelf("imported", "导入")))
        val failures: List<Pair<String, (TestRecoveryOps) -> Unit>> = listOf(
            "latest temp write" to { ops -> ops.failWritePrefix = "latest" },
            "previous temp write" to { ops -> ops.failWritePrefix = "previous" },
            "previous backup write" to { ops -> ops.failWritePrefix = "previous-backup" },
            "previous commit" to { ops -> ops.failCommitTarget = "previous.json" },
            "latest commit" to { ops -> ops.failCommitTarget = "latest.json" },
        )
        for ((label, configureFailure) in failures) {
            val harness = Harness(initial)
            harness.recovery.writeSnapshot(pkg(bookshelf = listOf(shelf("snap1")), exportedAt = 1L))
            harness.recovery.writeSnapshot(pkg(bookshelf = listOf(shelf("snap2")), exportedAt = 2L))
            val latestBefore = harness.recovery.latestFile.readBytes()
            val previousBefore = harness.recovery.previousFile.readBytes()
            configureFailure(harness.recoveryOps)
            val target = uri("overwrite.json")
            harness.documents.files[target.toString()] = SyncCodec.encodeToBytes(imported)

            val error = expectFailure { harness.manager.overwriteImport(target) }

            assertTrue("$label: ${error.message}", error.message.orEmpty().contains("恢复快照"))
            assertTrue("$label should not overwrite", harness.local.overwrittenPackages.isEmpty())
            assertEquals("$label local unchanged", initial, harness.local.current)
            assertArrayEquals("$label latest unchanged", latestBefore, harness.recovery.latestFile.readBytes())
            assertArrayEquals("$label previous unchanged", previousBefore, harness.recovery.previousFile.readBytes())
            assertTrue(
                "$label temp cleanup",
                harness.recovery.directory.listFiles()!!.none { it.name.endsWith(".tmp") },
            )
        }
    }

    @Test
    fun `overwrite import reports rollback failure honestly and still leaves database untouched`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local", "本地")))
        val imported = pkg(bookshelf = listOf(shelf("imported", "导入")))
        val harness = Harness(initial)
        harness.recovery.writeSnapshot(pkg(bookshelf = listOf(shelf("snap1")), exportedAt = 1L))
        harness.recovery.writeSnapshot(pkg(bookshelf = listOf(shelf("snap2")), exportedAt = 2L))
        val latestBefore = harness.recovery.latestFile.readBytes()
        harness.recoveryOps.failCommitTarget = "latest.json"
        harness.recoveryOps.failRestoreCommitTarget = "previous.json"
        val target = uri("overwrite.json")
        harness.documents.files[target.toString()] = SyncCodec.encodeToBytes(imported)

        val error = expectFailure { harness.manager.overwriteImport(target) }

        assertTrue(error.message.orEmpty().contains("回滚失败"))
        assertTrue(error.message.orEmpty().contains("恢复快照"))
        assertTrue(harness.local.overwrittenPackages.isEmpty())
        assertEquals(initial, harness.local.current)
        assertArrayEquals(latestBefore, harness.recovery.latestFile.readBytes())
        assertTrue(harness.recovery.directory.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `overwrite import transaction failure reports rollback and keeps recovery snapshot`(): Unit = runBlocking {
        val initial = pkg(bookshelf = listOf(shelf("local", "本地")))
        val harness = Harness(initial)
        harness.now = 5_555L
        harness.local.overwriteFailure = IllegalStateException("transaction failed")
        val target = uri("overwrite.json")
        harness.documents.files[target.toString()] = SyncCodec.encodeToBytes(
            pkg(bookshelf = listOf(shelf("imported"))),
        )

        val error = expectFailure { harness.manager.overwriteImport(target) }

        assertTrue(error.message.orEmpty().contains("覆盖导入失败"))
        assertTrue(error.message.orEmpty().contains("保留原有本地数据"))
        assertTrue(harness.local.overwrittenPackages.isEmpty())
        assertEquals(initial, harness.local.current)
        assertTrue(harness.recovery.latestFile.exists())
        assertEquals(
            initial.copy(exportedAt = 5_555L).sortedForTest(),
            SyncCodec.decode(harness.recovery.latestFile.readBytes()),
        )
    }

    @Test
    fun `clear local sync data clears repository tables and reports zero counts`(): Unit = runBlocking {
        val harness = Harness(pkg(bookshelf = listOf(shelf("m1")), history = listOf(history("m1"))))
        harness.recovery.writeSnapshot(pkg(bookshelf = listOf(shelf("recovery-only")), exportedAt = 1L))
        val recoveryBytes = harness.recovery.latestFile.readBytes()

        val result = harness.manager.clearLocalSyncData()

        assertEquals(1, harness.local.clearCalls)
        assertEquals(SyncCounts(0, 0, 0), result.counts)
        assertTrue(result.message.contains("清空"))
        assertTrue(result.message.contains("本地同步数据"))
        assertEquals(SyncCounts(0, 0, 0), harness.local.current.counts)
        // Clearing local sync data does not touch recovery snapshots or WebDAV config storage.
        assertTrue(harness.recovery.latestFile.exists())
        assertArrayEquals(recoveryBytes, harness.recovery.latestFile.readBytes())
        assertNull(harness.configs.stored)

        harness.local.clearFailure = IllegalStateException("db failure")
        val failure = expectFailure { harness.manager.clearLocalSyncData() }
        assertTrue(failure.message.orEmpty().contains("清空本地同步数据失败"))
    }

    @Test
    fun `packages and messages never include WebDAV credentials`(): Unit = runBlocking {
        val harness = Harness(pkg(bookshelf = listOf(shelf("m1"))))
        harness.now = 10_000L
        val target = uri("backup.json")

        val exportResult = harness.manager.exportBackup(target)
        val exportText = String(harness.documents.writes.single().second, Charsets.UTF_8)

        harness.webDav.putFailure = SyncException("认证失败：WebDAV 用户名或密码错误，请检查配置后重试")
        val uploadError = expectFailure { harness.manager.upload(config()) }
        val uploadedText = String(harness.webDav.putRequests.single().second, Charsets.UTF_8)

        harness.webDav.putFailure = null
        harness.webDav.remote = null
        harness.manager.synchronize(config())
        val syncedText = String(harness.webDav.putRequests.last().second, Charsets.UTF_8)

        for (text in listOf(exportText, uploadedText, syncedText, exportResult.message, uploadError.message.orEmpty())) {
            assertNoCredentials(text)
            assertFalse(text.contains(SECRET_PASSWORD))
        }
    }

    companion object {
        private const val SECRET_PASSWORD = "P@ssw0rd-LEAK-CHECK"
        private const val SECRET_USERNAME = "webdav-user-secret"
    }
}
