package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.viewModelScope
import com.baimiao.reader.data.sync.SyncCompletion
import com.baimiao.reader.data.sync.SyncCounts
import com.baimiao.reader.data.sync.SyncException
import com.baimiao.reader.data.sync.WebDavConfig
import com.baimiao.reader.testutil.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class SyncViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val viewModels = mutableListOf<SyncViewModel>()

    @After
    fun tearDown() = runBlocking {
        viewModels.forEach { viewModel ->
            val scope = viewModel.viewModelScope
            val job = scope.coroutineContext[Job]
            scope.cancel()
            job?.join()
        }
        viewModels.clear()
    }

    private fun createViewModel(coordinator: FakeSyncCoordinator): SyncViewModel =
        SyncViewModel(coordinator).also { viewModels += it }

    private fun configuredViewModel(
        coordinator: FakeSyncCoordinator = FakeSyncCoordinator(storedConfig = savedConfig),
    ): SyncViewModel = createViewModel(coordinator)

    @Test
    fun `init loads configured summary host and path without exposing password`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)

        val state = createViewModel(fake).state.value

        assertEquals(1, fake.loadCalls)
        assertFalse(state.isLoadingConfig)
        assertTrue(state.isConfigured)
        assertEquals("dav.example.com", state.serverHost)
        assertEquals("Baimiao/baimiao-sync.json", state.syncFilePath)
        assertNull(state.activeOperation)
        assertFalse(state.isBusy)
        assertNull(state.message)
        assertFalse(state.isError)
        assertFalse(state.toString().contains("saved-secret"))
    }

    @Test
    fun `init summary includes non default port and omits explicit 443 port`() {
        val portConfig = savedConfig.copy(
            serverUrl = "https://dav.example.com:8443/remote.php/dav/",
            password = "port-secret",
            remoteDir = "Sync/Books",
            fileName = "sync.json",
        )
        val portState = createViewModel(
            FakeSyncCoordinator(storedConfig = portConfig),
        ).state.value

        assertTrue(portState.isConfigured)
        assertFalse(portState.isLoadingConfig)
        assertEquals("dav.example.com:8443", portState.serverHost)
        assertEquals("Sync/Books/sync.json", portState.syncFilePath)
        assertFalse(portState.toString().contains("port-secret"))

        val defaultPortConfig = savedConfig.copy(
            serverUrl = "https://dav.example.com:443/dav/",
            password = "default-port-secret",
        )
        val defaultPortState = createViewModel(
            FakeSyncCoordinator(storedConfig = defaultPortConfig),
        ).state.value

        assertTrue(defaultPortState.isConfigured)
        assertEquals("dav.example.com", defaultPortState.serverHost)
        assertFalse(defaultPortState.toString().contains("default-port-secret"))
    }

    @Test
    fun `init summary uses just file name when remote dir is blank`() {
        val rootConfig = savedConfig.copy(remoteDir = "", fileName = "root-sync.json")

        val state = createViewModel(
            FakeSyncCoordinator(storedConfig = rootConfig),
        ).state.value

        assertTrue(state.isConfigured)
        assertEquals("dav.example.com", state.serverHost)
        assertEquals("root-sync.json", state.syncFilePath)
    }

    @Test
    fun `unconfigured summary reports not configured`() {
        val fake = FakeSyncCoordinator()

        val state = createViewModel(fake).state.value

        assertEquals(1, fake.loadCalls)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isConfigured)
        assertEquals("", state.serverHost)
        assertEquals("", state.syncFilePath)
        assertNull(state.activeOperation)
        assertFalse(state.isBusy)
        assertNull(state.message)
        assertFalse(state.isError)
    }

    @Test
    fun `load failure reports readable error and clears configured summary`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = SyncException("本机 WebDAV 配置已损坏，请重新填写并保存")
        }

        val state = createViewModel(fake).state.value

        assertEquals("本机 WebDAV 配置已损坏，请重新填写并保存", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isConfigured)
        assertEquals("", state.serverHost)
        assertEquals("", state.syncFilePath)
        assertFalse(state.isBusy)
    }

    @Test
    fun `load failure with non SyncException falls back instead of exposing technical message`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = IllegalStateException("SQLiteConstraintException: failed to read config")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isConfigured)
        assertFalse(state.message!!.contains("SQLite"))
    }

    @Test
    fun `load failure with blank SyncException message falls back to readable text`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = SyncException("   ")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
    }

    @Test
    fun `refresh failure redacts previously saved password before clearing config`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        assertTrue(viewModel.state.value.isConfigured)

        fake.loadFailure = SyncException("读取配置失败：saved-secret")
        viewModel.refreshConfig()

        val state = viewModel.state.value
        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isConfigured)
        assertEquals("", state.serverHost)
        assertEquals("", state.syncFilePath)
        assertFalse(state.toString().contains("saved-secret"))

        viewModel.upload()
        assertEquals("请先配置 WebDAV", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertTrue(fake.uploadedConfigs.isEmpty())
    }

    @Test
    fun `refreshConfig loads updated summary and saved message after config save`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        fake.uploadFailure = SyncException("上传失败：网络超时")
        viewModel.upload()
        assertTrue(viewModel.state.value.isError)
        assertEquals("上传失败：网络超时", viewModel.state.value.message)
        assertFalse(viewModel.state.value.isBusy)

        val updated = WebDavConfig(
            serverUrl = "https://dav.example.com:8443/remote.php/dav/",
            username = "alice-new",
            password = "new-secret",
            remoteDir = "Sync/Books",
            fileName = "new-sync.json",
        )
        fake.storedConfig = updated
        fake.uploadFailure = null
        viewModel.refreshConfig(showSavedMessage = true)

        assertEquals(2, fake.loadCalls)
        val state = viewModel.state.value
        assertTrue(state.isConfigured)
        assertFalse(state.isLoadingConfig)
        assertEquals("dav.example.com:8443", state.serverHost)
        assertEquals("Sync/Books/new-sync.json", state.syncFilePath)
        assertEquals("WebDAV 配置已保存", state.message)
        assertFalse(state.isError)
        assertNull(state.activeOperation)
        assertFalse(state.isBusy)
        assertFalse(state.toString().contains("saved-secret"))
        assertFalse(state.toString().contains("new-secret"))

        viewModel.synchronize()
        assertEquals(updated, fake.synchronizedConfigs.single())
        assertEquals(fake.synchronizeCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `refreshConfig with saved message does not claim saved when no config exists`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        viewModel.refreshConfig(showSavedMessage = true)

        val state = viewModel.state.value
        assertEquals(2, fake.loadCalls)
        assertFalse(state.isConfigured)
        assertFalse(state.isLoadingConfig)
        assertNull(state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
    }

    @Test
    fun `refreshConfig cancels previous in flight refresh instead of applying stale summary`() {
        val gate = CompletableDeferred<Unit>()
        val stale = savedConfig.copy(remoteDir = "Stale")
        val fake = FakeSyncCoordinator(storedConfig = stale).apply {
            loadGate = gate
        }
        val viewModel = configuredViewModel(fake)
        assertTrue(viewModel.state.value.isLoadingConfig)
        assertFalse(viewModel.state.value.isConfigured)

        val fresh = savedConfig.copy(
            serverUrl = "https://fresh.example.com/dav/",
            password = "fresh-secret",
            remoteDir = "Fresh",
        )
        fake.storedConfig = fresh
        fake.loadGate = null
        viewModel.refreshConfig(showSavedMessage = true)
        gate.complete(Unit)

        assertEquals(2, fake.loadCalls)
        val state = viewModel.state.value
        assertFalse(state.isLoadingConfig)
        assertTrue(state.isConfigured)
        assertEquals("fresh.example.com", state.serverHost)
        assertEquals("Fresh/baimiao-sync.json", state.syncFilePath)
        assertEquals("WebDAV 配置已保存", state.message)
        assertFalse(state.isError)
        assertFalse(state.toString().contains("fresh-secret"))
    }

    @Test
    fun `synchronize uses saved config and propagates completion message`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)

        viewModel.synchronize()

        assertEquals(savedConfig, fake.synchronizedConfigs.single())
        val state = viewModel.state.value
        assertEquals(fake.synchronizeCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(state.isConfigured)
    }

    @Test
    fun `completion message falls back to counts when blank or sensitive`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadCompletion = SyncCompletion(
                counts = SyncCounts(bookshelf = 4, history = 5, chapterProgress = 6),
                message = "   ",
            )
            downloadCompletion = SyncCompletion(
                counts = SyncCounts(bookshelf = 7, history = 8, chapterProgress = 9),
                message = "下载完成：saved-secret",
            )
            synchronizeCompletion = SyncCompletion(
                counts = SyncCounts(bookshelf = 1, history = 2, chapterProgress = 3),
                message = "同步完成：Authorization: Basic dXNlcjpwYXNz",
            )
        }
        val viewModel = configuredViewModel(fake)

        viewModel.upload()
        assertEquals("上传完成：书架 4，历史 5，进度 6", viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)

        viewModel.downloadMerge()
        assertEquals("下载合并完成：书架 7，历史 8，进度 9", viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)

        viewModel.synchronize()
        assertEquals("同步完成：书架 1，历史 2，进度 3", viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `upload and download merge propagate their completion messages`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)

        viewModel.upload()
        assertEquals(savedConfig, fake.uploadedConfigs.single())
        assertEquals(fake.uploadCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        assertNull(viewModel.state.value.activeOperation)

        viewModel.downloadMerge()
        assertEquals(savedConfig, fake.downloadedConfigs.single())
        assertEquals(fake.downloadCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
    }

    @Test
    fun `synchronize partial failure keeps readable coordinator message and clears active operation`() {
        val failureText = "本地已合并，但上传云端失败，可重试“上传云端”或再次同步"
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            synchronizeFailure = SyncException(failureText)
        }
        val viewModel = configuredViewModel(fake)

        viewModel.synchronize()

        val state = viewModel.state.value
        assertEquals(failureText, state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)

        fake.synchronizeFailure = null
        viewModel.upload()
        assertEquals(fake.uploadCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `download merge failure reports error and blank generic exceptions fallback`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            downloadFailure = SyncException("云端尚无同步文件，未改动本地")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.downloadMerge()
        assertEquals("云端尚无同步文件，未改动本地", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.activeOperation)

        fake.uploadFailure = IllegalStateException("")
        viewModel.upload()
        assertEquals("上传云端失败，请稍后重试", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.activeOperation)
    }

    @Test
    fun `non SyncException upload errors use readable fallback and set error flag`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = IllegalStateException("socket closed: internal transport detail")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.upload()

        val state = viewModel.state.value
        assertEquals("上传云端失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.message!!.contains("socket"))
        assertFalse(state.message!!.contains("transport"))
    }

    @Test
    fun `blank SyncException download message uses readable fallback`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            downloadFailure = SyncException("   ")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.downloadMerge()

        val state = viewModel.state.value
        assertEquals("下载合并失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
    }

    @Test
    fun `cloud operations without saved config fail with configure first error`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        viewModel.synchronize()
        assertEquals("请先配置 WebDAV", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.activeOperation)

        viewModel.dismissMessage()
        viewModel.upload()
        assertEquals("请先配置 WebDAV", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        viewModel.dismissMessage()
        viewModel.downloadMerge()
        assertEquals("请先配置 WebDAV", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        assertTrue(fake.synchronizedConfigs.isEmpty())
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(fake.downloadedConfigs.isEmpty())
        assertFalse(viewModel.state.value.isConfigured)
        assertFalse(viewModel.state.value.isBusy)
    }

    @Test
    fun `activeOperation is set synchronously and exposes progress text`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)

        assertEquals("正在双向同步…", SyncOperation.SYNCHRONIZE.progressText)
        assertEquals("正在上传云端…", SyncOperation.UPLOAD.progressText)
        assertEquals("正在下载合并…", SyncOperation.DOWNLOAD_MERGE.progressText)
        assertEquals("正在导出备份…", SyncOperation.EXPORT_BACKUP.progressText)
        assertEquals("正在导入合并…", SyncOperation.IMPORT_MERGE.progressText)
        assertEquals("正在覆盖导入…", SyncOperation.OVERWRITE_IMPORT.progressText)
        assertEquals("正在清空本地同步数据…", SyncOperation.CLEAR_LOCAL.progressText)

        val synchronizeGate = CompletableDeferred<Unit>()
        fake.synchronizeGate = synchronizeGate
        viewModel.synchronize()
        assertEquals(SyncOperation.SYNCHRONIZE, viewModel.state.value.activeOperation)
        assertEquals("正在双向同步…", viewModel.state.value.activeOperation?.progressText)
        assertTrue(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        synchronizeGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertFalse(viewModel.state.value.isBusy)
        assertEquals(fake.synchronizeCompletion.message, viewModel.state.value.message)

        val uploadGate = CompletableDeferred<Unit>()
        fake.uploadGate = uploadGate
        viewModel.upload()
        assertEquals(SyncOperation.UPLOAD, viewModel.state.value.activeOperation)
        assertEquals("正在上传云端…", viewModel.state.value.activeOperation?.progressText)
        uploadGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertEquals(fake.uploadCompletion.message, viewModel.state.value.message)

        val downloadGate = CompletableDeferred<Unit>()
        fake.downloadGate = downloadGate
        viewModel.downloadMerge()
        assertEquals(SyncOperation.DOWNLOAD_MERGE, viewModel.state.value.activeOperation)
        assertEquals("正在下载合并…", viewModel.state.value.activeOperation?.progressText)
        downloadGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertEquals(fake.downloadCompletion.message, viewModel.state.value.message)

        val clearGate = CompletableDeferred<Unit>()
        fake.clearGate = clearGate
        viewModel.clearLocalSyncData()
        assertEquals(SyncOperation.CLEAR_LOCAL, viewModel.state.value.activeOperation)
        assertEquals("正在清空本地同步数据…", viewModel.state.value.activeOperation?.progressText)
        clearGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertEquals(fake.clearCompletion.message, viewModel.state.value.message)
    }

    @Test
    fun `busy state blocks concurrent operations while allowing summary refresh`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val gate = CompletableDeferred<Unit>()
        fake.synchronizeGate = gate
        val viewModel = configuredViewModel(fake)
        val initialLoadCalls = fake.loadCalls

        viewModel.synchronize()
        assertTrue(viewModel.state.value.isBusy)
        assertEquals(SyncOperation.SYNCHRONIZE, viewModel.state.value.activeOperation)
        assertEquals(1, fake.synchronizedConfigs.size)

        viewModel.synchronize()
        viewModel.upload()
        viewModel.downloadMerge()
        viewModel.clearLocalSyncData()
        viewModel.dismissMessage()
        viewModel.refreshConfig()

        val busyState = viewModel.state.value
        assertTrue(busyState.isBusy)
        assertEquals(SyncOperation.SYNCHRONIZE, busyState.activeOperation)
        assertEquals("正在双向同步…", busyState.activeOperation?.progressText)
        assertEquals(1, fake.synchronizedConfigs.size)
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(fake.downloadedConfigs.isEmpty())
        assertEquals(0, fake.clearCalls)
        assertFalse(busyState.isLoadingConfig)
        assertTrue(busyState.isConfigured)
        assertEquals(initialLoadCalls + 1, fake.loadCalls)

        gate.complete(Unit)

        val state = viewModel.state.value
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.isError)
        assertEquals(fake.synchronizeCompletion.message, state.message)
        assertEquals(1, fake.synchronizedConfigs.size)
    }

    @Test
    fun `operation error clears activeOperation`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = SyncException("上传失败：网络超时")
        }
        val gate = CompletableDeferred<Unit>()
        fake.uploadGate = gate
        val viewModel = configuredViewModel(fake)

        viewModel.upload()
        assertEquals(SyncOperation.UPLOAD, viewModel.state.value.activeOperation)
        assertTrue(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.message)

        gate.complete(Unit)

        val state = viewModel.state.value
        assertNull(state.activeOperation)
        assertFalse(state.isBusy)
        assertTrue(state.isError)
        assertEquals("上传失败：网络超时", state.message)
    }

    @Test
    fun `clear local sync data works without webdav config and propagates completion and failure`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        viewModel.clearLocalSyncData()

        assertEquals(1, fake.clearCalls)
        val state = viewModel.state.value
        assertEquals(fake.clearCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertTrue(fake.savedConfigs.isEmpty())
        assertTrue(fake.testedConfigs.isEmpty())
        assertTrue(fake.synchronizedConfigs.isEmpty())

        fake.clearFailure = SyncException("清空失败：数据库暂时不可用")
        viewModel.dismissMessage()
        viewModel.clearLocalSyncData()
        assertEquals("清空失败：数据库暂时不可用", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.activeOperation)
    }

    @Test
    fun `errors never expose saved password or authorization headers`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = SyncException(
                "上传失败：Authorization: Basic dXNlcjpwYXNz，password=saved-secret",
            )
        }
        val viewModel = configuredViewModel(fake)

        viewModel.upload()

        val state = viewModel.state.value
        assertTrue(state.isError)
        assertEquals("上传云端失败，请稍后重试", state.message)
        assertFalse(state.message!!.contains("saved-secret"))
        assertFalse(state.message!!.contains("Authorization", ignoreCase = true))
        assertFalse(state.message!!.contains("Basic", ignoreCase = true))
        assertFalse(state.message!!.contains("dXNlcjpwYXNz"))
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.toString().contains("saved-secret"))
    }

    @Test
    fun `dismiss message only clears matching message and resets error flag`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = SyncException("上传失败：网络超时")
        }
        val viewModel = configuredViewModel(fake)
        viewModel.upload()
        assertEquals("上传失败：网络超时", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        viewModel.dismissMessage("不同的消息")
        assertEquals("上传失败：网络超时", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        viewModel.dismissMessage("上传失败：网络超时")
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        assertTrue(viewModel.state.value.isConfigured)
        assertEquals("dav.example.com", viewModel.state.value.serverHost)
        assertEquals("Baimiao/baimiao-sync.json", viewModel.state.value.syncFilePath)
    }
}
