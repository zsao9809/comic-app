package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.data.sync.SyncCompletion
import com.baimiao.reader.data.sync.SyncCoordinator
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
import org.junit.Assert.assertNotNull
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
    fun `loads saved config into fields without exposing saved password`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)

        val viewModel = createViewModel(fake)
        val state = viewModel.state.value

        assertEquals(1, fake.loadCalls)
        assertEquals(savedConfig.serverUrl, state.serverUrl)
        assertEquals(savedConfig.username, state.username)
        assertEquals(savedConfig.remoteDir, state.remoteDir)
        assertEquals(savedConfig.fileName, state.fileName)
        assertEquals("", state.passwordInput)
        assertTrue(state.hasSavedConfig)
        assertTrue(state.hasSavedPassword)
        assertFalse(state.isBusy)
        assertFalse(state.isTesting)
        assertFalse(state.isError)
        assertNull(state.message)
        assertFalse(state.toString().contains("saved-secret"))
    }

    @Test
    fun `no saved config keeps defaults and reports nothing saved`() {
        val fake = FakeSyncCoordinator()

        val state = createViewModel(fake).state.value

        assertEquals("", state.serverUrl)
        assertEquals("", state.username)
        assertEquals("", state.passwordInput)
        assertEquals("Baimiao", state.remoteDir)
        assertEquals("baimiao-sync.json", state.fileName)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
        assertFalse(state.isBusy)
        assertFalse(state.isTesting)
        assertNull(state.message)
    }

    @Test
    fun `corrupt saved config reports readable load error`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = SyncException("本机 WebDAV 配置已损坏，请重新填写并保存")
        }

        val state = createViewModel(fake).state.value

        assertEquals("本机 WebDAV 配置已损坏，请重新填写并保存", state.message)
        assertTrue(state.isError)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
        assertEquals("", state.passwordInput)
        assertFalse(state.isBusy)
    }

    @Test
    fun `load failure with blank message falls back to readable text`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = IllegalStateException("")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
    }

    @Test
    fun `load failure with technical exception falls back instead of exposing its message`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = IllegalStateException("SQLiteConstraintException: failed to read config")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.message!!.contains("SQLite"))
    }

    @Test
    fun `slow saved config load preserves fields edited by user before completion`() {
        val gate = CompletableDeferred<Unit>()
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            loadGate = gate
        }
        val viewModel = createViewModel(fake)
        assertFalse(viewModel.state.value.hasSavedConfig)

        viewModel.updateServerUrl("https://edited.example.com/")
        viewModel.updatePasswordInput("typed-before-load")
        gate.complete(Unit)

        val state = viewModel.state.value
        assertEquals("https://edited.example.com/", state.serverUrl)
        assertEquals("typed-before-load", state.passwordInput)
        assertEquals(savedConfig.username, state.username)
        assertEquals(savedConfig.remoteDir, state.remoteDir)
        assertEquals(savedConfig.fileName, state.fileName)
        assertTrue(state.hasSavedConfig)
        assertTrue(state.hasSavedPassword)
        assertFalse(state.isError)
    }

    @Test
    fun `save resolves blank password from saved config and applies normalized config`() {
        val normalized = WebDavConfig(
            serverUrl = "https://dav.example.com/remote.php/dav/",
            username = "Alice",
            password = "saved-secret",
            remoteDir = "Sync/Books",
            fileName = "baimiao-sync.json",
        )
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            saveNormalizer = { normalized }
        }
        val viewModel = configuredViewModel(fake)
        viewModel.updateServerUrl("  https://dav.example.com/remote.php/dav  ")
        viewModel.updateUsername("  alice  ")
        viewModel.updatePasswordInput("")
        viewModel.updateRemoteDir("  /Sync/Books/  ")
        viewModel.updateFileName("  baimiao-sync.json  ")

        viewModel.saveConfig()

        val sent = fake.savedConfigs.single()
        assertEquals("https://dav.example.com/remote.php/dav", sent.serverUrl)
        assertEquals("alice", sent.username)
        assertEquals("saved-secret", sent.password)
        assertEquals("/Sync/Books/", sent.remoteDir)
        assertEquals("baimiao-sync.json", sent.fileName)
        assertEquals(normalized, fake.storedConfig)

        val state = viewModel.state.value
        assertEquals(normalized.serverUrl, state.serverUrl)
        assertEquals(normalized.username, state.username)
        assertEquals(normalized.remoteDir, state.remoteDir)
        assertEquals(normalized.fileName, state.fileName)
        assertEquals("", state.passwordInput)
        assertTrue(state.hasSavedConfig)
        assertTrue(state.hasSavedPassword)
        assertFalse(state.isBusy)
        assertFalse(state.isTesting)
        assertFalse(state.isError)
        assertEquals("WebDAV 配置已保存", state.message)
    }

    @Test
    fun `save preserves leading and trailing spaces in typed password and clears input`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("  new-secret  ")

        viewModel.saveConfig()

        assertEquals("  new-secret  ", fake.savedConfigs.single().password)
        assertEquals("  new-secret  ", fake.storedConfig?.password)
        val state = viewModel.state.value
        assertEquals("", state.passwordInput)
        assertTrue(state.hasSavedPassword)
        assertFalse(state.toString().contains("new-secret"))
        assertFalse(state.isError)
        assertEquals("WebDAV 配置已保存", state.message)
    }

    @Test
    fun `save preserves spaces only password instead of rejecting or reusing saved password`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("   ")

        viewModel.saveConfig()

        assertEquals("   ", fake.savedConfigs.single().password)
        assertEquals("   ", fake.storedConfig?.password)
        val state = viewModel.state.value
        assertEquals("", state.passwordInput)
        assertTrue(state.hasSavedPassword)
        assertTrue(state.hasSavedConfig)
        assertFalse(state.isError)
        assertEquals("WebDAV 配置已保存", state.message)
    }

    @Test
    fun `operations preserve typed password spaces and blank input reuses saved password`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("  typed-secret  ")

        viewModel.testConnection()
        viewModel.synchronize()

        assertEquals("  typed-secret  ", fake.testedConfigs.single().password)
        assertEquals("  typed-secret  ", fake.synchronizedConfigs.single().password)
        assertEquals("  typed-secret  ", viewModel.state.value.passwordInput)

        viewModel.updatePasswordInput("")
        viewModel.upload()

        assertEquals("saved-secret", fake.uploadedConfigs.single().password)
        assertEquals("", viewModel.state.value.passwordInput)
        assertTrue(viewModel.state.value.hasSavedPassword)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `save with empty password and no saved credentials shows validation and skips coordinator`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)
        viewModel.updateServerUrl("https://dav.example.com/")
        viewModel.updateUsername("alice")
        viewModel.updatePasswordInput("")

        viewModel.saveConfig()

        assertTrue(fake.savedConfigs.isEmpty())
        val state = viewModel.state.value
        assertTrue(state.isError)
        assertNotNull(state.message)
        assertTrue(state.message!!.contains("密码"))
        assertFalse(state.isBusy)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
    }

    @Test
    fun `validation rejects missing fields and non https addresses before coordinator calls`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        viewModel.testConnection()
        assertTrue(viewModel.state.value.message!!.contains("地址"))

        viewModel.updateServerUrl("http://dav.example.com/")
        viewModel.updateUsername("alice")
        viewModel.updatePasswordInput("secret")
        viewModel.testConnection()
        assertTrue(viewModel.state.value.message!!.contains("https://"))
        assertTrue(fake.testedConfigs.isEmpty())

        viewModel.updateServerUrl("https://dav.example.com/")
        viewModel.updateUsername("  ")
        viewModel.testConnection()
        assertTrue(viewModel.state.value.message!!.contains("用户名"))
        assertTrue(fake.testedConfigs.isEmpty())

        viewModel.updateUsername("alice")
        viewModel.updateFileName("  ")
        viewModel.synchronize()
        assertTrue(viewModel.state.value.message!!.contains("文件名"))
        assertTrue(fake.testedConfigs.isEmpty())
        assertTrue(fake.synchronizedConfigs.isEmpty())
        assertTrue(viewModel.state.value.isError)
    }

    @Test
    fun `test connection resolves saved password without saving or clearing it`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updateRemoteDir("  Baimiao  ")

        viewModel.testConnection()

        assertEquals(
            savedConfig.copy(remoteDir = "Baimiao"),
            fake.testedConfigs.single(),
        )
        assertTrue(fake.savedConfigs.isEmpty())
        assertEquals(1, fake.loadCalls)
        val state = viewModel.state.value
        assertEquals("连接成功，WebDAV 地址与认证可用", state.message)
        assertFalse(state.isError)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
        assertTrue(state.hasSavedPassword)
        assertEquals("", state.passwordInput)
        assertEquals(savedConfig.serverUrl, state.serverUrl)
        assertFalse(state.toString().contains("saved-secret"))
    }

    @Test
    fun `test connection with typed password keeps it masked in state and unsaved`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("typed-secret")

        viewModel.testConnection()

        assertEquals("typed-secret", fake.testedConfigs.single().password)
        assertTrue(fake.savedConfigs.isEmpty())
        assertEquals("saved-secret", fake.storedConfig?.password)
        val state = viewModel.state.value
        assertEquals("typed-secret", state.passwordInput)
        assertTrue(state.hasSavedPassword)
        assertEquals("连接成功，WebDAV 地址与认证可用", state.message)
    }

    @Test
    fun `empty remote dir is allowed and resolved as webdav root`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig.copy(remoteDir = ""))
        val viewModel = configuredViewModel(fake)
        viewModel.updateRemoteDir("   ")

        viewModel.testConnection()

        assertEquals("", fake.testedConfigs.single().remoteDir)
        assertEquals("连接成功，WebDAV 地址与认证可用", viewModel.state.value.message)
    }

    @Test
    fun `test connection error is propagated and resets testing state`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            testFailure = SyncException("认证失败（401），请检查用户名或应用专用密码")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.testConnection()

        assertTrue(fake.savedConfigs.isEmpty())
        val state = viewModel.state.value
        assertEquals("认证失败（401），请检查用户名或应用专用密码", state.message)
        assertTrue(state.isError)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
    }

    @Test
    fun `testing state blocks concurrent cloud and config operations`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val gate = CompletableDeferred<Unit>()
        fake.testGate = gate
        val viewModel = configuredViewModel(fake)

        viewModel.testConnection()
        assertEquals(listOf(savedConfig), fake.testedConfigs)
        assertTrue(viewModel.state.value.isTesting)
        assertFalse(viewModel.state.value.isBusy)

        viewModel.testConnection()
        viewModel.synchronize()
        viewModel.upload()
        viewModel.downloadMerge()
        viewModel.saveConfig()
        viewModel.clearLocalSyncData()
        viewModel.updateServerUrl("https://other.example.com/")
        viewModel.updatePasswordInput("other-secret")

        assertEquals(1, fake.testedConfigs.size)
        assertTrue(fake.synchronizedConfigs.isEmpty())
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(fake.downloadedConfigs.isEmpty())
        assertTrue(fake.savedConfigs.isEmpty())
        assertEquals(0, fake.clearCalls)
        assertEquals(savedConfig.serverUrl, viewModel.state.value.serverUrl)
        assertEquals("", viewModel.state.value.passwordInput)
        assertTrue(viewModel.state.value.isTesting)

        gate.complete(Unit)

        val state = viewModel.state.value
        assertFalse(state.isTesting)
        assertFalse(state.isError)
        assertEquals("连接成功，WebDAV 地址与认证可用", state.message)
    }

    @Test
    fun `synchronize uses resolved config and propagates completion message`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)

        viewModel.synchronize()

        assertEquals(savedConfig, fake.synchronizedConfigs.single())
        val state = viewModel.state.value
        assertEquals(fake.synchronizeCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertFalse(state.isTesting)
        assertTrue(fake.uploadedConfigs.isEmpty())
    }

    @Test
    fun `upload and download merge propagate their completion messages`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)

        viewModel.upload()
        assertEquals(savedConfig, fake.uploadedConfigs.single())
        assertEquals(fake.uploadCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)

        viewModel.downloadMerge()
        assertEquals(savedConfig, fake.downloadedConfigs.single())
        assertEquals(fake.downloadCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
    }

    @Test
    fun `synchronize partial failure keeps readable coordinator message and clears busy`() {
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
        assertFalse(state.isTesting)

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

        fake.uploadFailure = IllegalStateException("")
        viewModel.upload()
        assertEquals("上传云端失败，请稍后重试", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
    }

    @Test
    fun `non SyncException operation errors use readable fallback and set error flag`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = IllegalStateException("socket closed: internal transport detail")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.upload()

        val state = viewModel.state.value
        assertEquals("上传云端失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertFalse(state.isTesting)
        assertFalse(state.message!!.contains("socket"))
        assertFalse(state.message!!.contains("transport"))
    }

    @Test
    fun `blank SyncException message uses readable fallback and sets error flag`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            downloadFailure = SyncException("   ")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.downloadMerge()

        val state = viewModel.state.value
        assertEquals("下载合并失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
    }

    @Test
    fun `busy state blocks concurrent operations until synchronize finishes`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val gate = CompletableDeferred<Unit>()
        fake.synchronizeGate = gate
        val viewModel = configuredViewModel(fake)

        viewModel.synchronize()
        assertTrue(viewModel.state.value.isBusy)
        assertEquals(1, fake.synchronizedConfigs.size)

        viewModel.synchronize()
        viewModel.upload()
        viewModel.downloadMerge()
        viewModel.saveConfig()
        viewModel.clearLocalSyncData()
        viewModel.testConnection()
        viewModel.updateUsername("mallory")
        viewModel.updatePasswordInput("other-secret")

        assertTrue(viewModel.state.value.isBusy)
        assertEquals(1, fake.synchronizedConfigs.size)
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(fake.downloadedConfigs.isEmpty())
        assertTrue(fake.savedConfigs.isEmpty())
        assertTrue(fake.testedConfigs.isEmpty())
        assertEquals(0, fake.clearCalls)
        assertEquals(savedConfig.username, viewModel.state.value.username)
        assertEquals("", viewModel.state.value.passwordInput)

        gate.complete(Unit)

        val state = viewModel.state.value
        assertFalse(state.isBusy)
        assertFalse(state.isError)
        assertEquals(fake.synchronizeCompletion.message, state.message)
        assertEquals(1, fake.synchronizedConfigs.size)
    }

    @Test
    fun `save failure preserves typed password for retry and clears busy`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            saveFailure = SyncException("保存失败：本机凭据存储不可用")
        }
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("new-secret")

        viewModel.saveConfig()

        val state = viewModel.state.value
        assertEquals("保存失败：本机凭据存储不可用", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertTrue(state.hasSavedConfig)
        assertEquals("new-secret", state.passwordInput)
        assertEquals("saved-secret", fake.storedConfig?.password)
    }

    @Test
    fun `errors never expose saved or typed passwords or authorization headers`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            uploadFailure = SyncException(
                "上传失败：Authorization: Basic dXNlcjpwYXNz，password=saved-secret",
            )
        }
        val viewModel = configuredViewModel(fake)

        viewModel.upload()

        val savedSecretFailure = viewModel.state.value
        assertTrue(savedSecretFailure.isError)
        assertEquals("上传云端失败，请稍后重试", savedSecretFailure.message)
        assertFalse(savedSecretFailure.message!!.contains("saved-secret"))
        assertFalse(savedSecretFailure.message!!.contains("Authorization", ignoreCase = true))
        assertFalse(savedSecretFailure.message!!.contains("Basic", ignoreCase = true))
        assertFalse(savedSecretFailure.message!!.contains("dXNlcjpwYXNz"))
        assertFalse(savedSecretFailure.isBusy)

        fake.uploadFailure = SyncException("上传失败：typed-secret Authorization top-secret-token")
        viewModel.updatePasswordInput("typed-secret")
        viewModel.upload()

        val typedFailure = viewModel.state.value
        assertTrue(typedFailure.isError)
        assertEquals("上传云端失败，请稍后重试", typedFailure.message)
        assertFalse(typedFailure.message!!.contains("typed-secret"))
        assertFalse(typedFailure.message!!.contains("Authorization", ignoreCase = true))
        assertFalse(typedFailure.isBusy)
    }

    @Test
    fun `clear local sync data works without webdav config and propagates completion`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        viewModel.clearLocalSyncData()

        assertEquals(1, fake.clearCalls)
        val state = viewModel.state.value
        assertEquals(fake.clearCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertTrue(fake.savedConfigs.isEmpty())
        assertTrue(fake.testedConfigs.isEmpty())
        assertTrue(fake.synchronizedConfigs.isEmpty())

        fake.clearFailure = SyncException("清空失败：数据库暂时不可用")
        viewModel.dismissMessage()
        viewModel.clearLocalSyncData()
        assertEquals("清空失败：数据库暂时不可用", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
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
        assertEquals(savedConfig.serverUrl, viewModel.state.value.serverUrl)
        assertTrue(viewModel.state.value.hasSavedConfig)
    }
}

internal class FakeSyncCoordinator(
    var storedConfig: WebDavConfig? = null,
) : SyncCoordinator {
    var loadCalls = 0
    var loadFailure: Exception? = null
    var saveFailure: Exception? = null
    var testFailure: Exception? = null
    var synchronizeFailure: Exception? = null
    var uploadFailure: Exception? = null
    var downloadFailure: Exception? = null
    var exportFailure: Exception? = null
    var importFailure: Exception? = null
    var overwriteFailure: Exception? = null
    var clearFailure: Exception? = null

    var saveNormalizer: (WebDavConfig) -> WebDavConfig = { it }

    var synchronizeCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 1, history = 2, chapterProgress = 3),
        message = "同步完成：书架 1，历史 2，进度 3",
    )
    var uploadCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 4, history = 5, chapterProgress = 6),
        message = "上传完成：书架 4，历史 5，进度 6",
    )
    var downloadCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 7, history = 8, chapterProgress = 9),
        message = "下载合并完成：书架 7，历史 8，进度 9",
    )
    var exportCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 1, history = 0, chapterProgress = 2),
        message = "导出完成：书架 1，历史 0，进度 2",
    )
    var importCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 3, history = 0, chapterProgress = 1),
        message = "导入完成：书架 3，历史 0，进度 1",
    )
    var overwriteCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 0, history = 2, chapterProgress = 0),
        message = "覆盖导入完成：书架 0，历史 2，进度 0",
    )
    var clearCompletion = SyncCompletion(
        counts = SyncCounts(bookshelf = 0, history = 0, chapterProgress = 0),
        message = "本地同步数据已清空：书架 0，历史 0，进度 0",
    )

    val savedConfigs = mutableListOf<WebDavConfig>()
    val testedConfigs = mutableListOf<WebDavConfig>()
    val synchronizedConfigs = mutableListOf<WebDavConfig>()
    val uploadedConfigs = mutableListOf<WebDavConfig>()
    val downloadedConfigs = mutableListOf<WebDavConfig>()
    val exportedUris = mutableListOf<Uri>()
    val importedUris = mutableListOf<Uri>()
    val overwrittenUris = mutableListOf<Uri>()
    var clearCalls = 0

    var saveGate: CompletableDeferred<Unit>? = null
    var loadGate: CompletableDeferred<Unit>? = null
    var testGate: CompletableDeferred<Unit>? = null
    var synchronizeGate: CompletableDeferred<Unit>? = null
    var uploadGate: CompletableDeferred<Unit>? = null
    var downloadGate: CompletableDeferred<Unit>? = null
    var exportGate: CompletableDeferred<Unit>? = null
    var importGate: CompletableDeferred<Unit>? = null
    var overwriteGate: CompletableDeferred<Unit>? = null
    var clearGate: CompletableDeferred<Unit>? = null

    override suspend fun loadSavedConfig(): WebDavConfig? {
        loadCalls++
        loadGate?.await()
        loadFailure?.let { throw it }
        return storedConfig
    }

    override suspend fun saveConfig(config: WebDavConfig): WebDavConfig {
        savedConfigs += config
        saveGate?.await()
        saveFailure?.let { throw it }
        return saveNormalizer(config).also { storedConfig = it }
    }

    override suspend fun testConnection(config: WebDavConfig) {
        testedConfigs += config
        testGate?.await()
        testFailure?.let { throw it }
    }

    override suspend fun synchronize(config: WebDavConfig): SyncCompletion {
        synchronizedConfigs += config
        synchronizeGate?.await()
        synchronizeFailure?.let { throw it }
        return synchronizeCompletion
    }

    override suspend fun upload(config: WebDavConfig): SyncCompletion {
        uploadedConfigs += config
        uploadGate?.await()
        uploadFailure?.let { throw it }
        return uploadCompletion
    }

    override suspend fun downloadMerge(config: WebDavConfig): SyncCompletion {
        downloadedConfigs += config
        downloadGate?.await()
        downloadFailure?.let { throw it }
        return downloadCompletion
    }

    override suspend fun exportBackup(uri: Uri): SyncCompletion {
        exportedUris += uri
        exportGate?.await()
        exportFailure?.let { throw it }
        return exportCompletion
    }

    override suspend fun importMerge(uri: Uri): SyncCompletion {
        importedUris += uri
        importGate?.await()
        importFailure?.let { throw it }
        return importCompletion
    }

    override suspend fun overwriteImport(uri: Uri): SyncCompletion {
        overwrittenUris += uri
        overwriteGate?.await()
        overwriteFailure?.let { throw it }
        return overwriteCompletion
    }

    override suspend fun clearLocalSyncData(): SyncCompletion {
        clearCalls++
        clearGate?.await()
        clearFailure?.let { throw it }
        return clearCompletion
    }
}

private val savedConfig = WebDavConfig(
    serverUrl = "https://dav.example.com/dav/",
    username = "alice",
    password = "saved-secret",
    remoteDir = "Baimiao",
    fileName = "baimiao-sync.json",
)
