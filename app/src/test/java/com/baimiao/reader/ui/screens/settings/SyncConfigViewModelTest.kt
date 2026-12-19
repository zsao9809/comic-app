package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.viewModelScope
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

class SyncConfigViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    private val viewModels = mutableListOf<SyncConfigViewModel>()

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

    private fun createViewModel(coordinator: FakeSyncCoordinator): SyncConfigViewModel =
        SyncConfigViewModel(coordinator).also { viewModels += it }

    private fun configuredViewModel(
        coordinator: FakeSyncCoordinator = FakeSyncCoordinator(storedConfig = savedConfig),
    ): SyncConfigViewModel = createViewModel(coordinator)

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
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isSaving)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
        assertFalse(state.isError)
        assertNull(state.message)
        assertEquals(0, state.configSavedCounter)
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
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isSaving)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
        assertFalse(state.isError)
        assertNull(state.message)
        assertEquals(0, state.configSavedCounter)
    }

    @Test
    fun `corrupt saved config reports readable load error`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = SyncException("本机 WebDAV 配置已损坏，请重新填写并保存")
        }

        val state = createViewModel(fake).state.value

        assertEquals("本机 WebDAV 配置已损坏，请重新填写并保存", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
        assertEquals("", state.passwordInput)
        assertFalse(state.isBusy)
        assertEquals(0, state.configSavedCounter)
    }

    @Test
    fun `load failure with blank message falls back to readable text`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = IllegalStateException("")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
    }

    @Test
    fun `load failure with technical exception falls back instead of exposing its message`() {
        val fake = FakeSyncCoordinator().apply {
            loadFailure = IllegalStateException("SQLiteConstraintException: failed to read config")
        }

        val state = createViewModel(fake).state.value

        assertEquals("读取 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isLoadingConfig)
        assertFalse(state.message!!.contains("SQLite"))
    }

    @Test
    fun `slow saved config load preserves fields edited by user before completion`() {
        val gate = CompletableDeferred<Unit>()
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            loadGate = gate
        }
        val viewModel = createViewModel(fake)
        assertTrue(viewModel.state.value.isLoadingConfig)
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
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isError)
        assertNull(state.message)
    }

    @Test
    fun `save before slow load completes is not overwritten by stale saved config`() {
        val gate = CompletableDeferred<Unit>()
        val stale = savedConfig.copy(username = "stale-user", remoteDir = "Stale")
        val fake = FakeSyncCoordinator(storedConfig = stale).apply {
            loadGate = gate
        }
        val viewModel = createViewModel(fake)
        assertTrue(viewModel.state.value.isLoadingConfig)

        viewModel.updateServerUrl("https://new.example.com/")
        viewModel.updateUsername("new-user")
        viewModel.updatePasswordInput("new-secret")
        viewModel.updateRemoteDir("Fresh")
        viewModel.updateFileName("fresh.json")
        viewModel.saveConfig()

        assertFalse(viewModel.state.value.isSaving)
        assertEquals(1, viewModel.state.value.configSavedCounter)
        assertEquals("new-secret", fake.storedConfig?.password)
        gate.complete(Unit)

        val state = viewModel.state.value
        assertFalse(state.isLoadingConfig)
        assertEquals("https://new.example.com/", state.serverUrl)
        assertEquals("new-user", state.username)
        assertEquals("Fresh", state.remoteDir)
        assertEquals("fresh.json", state.fileName)
        assertEquals("", state.passwordInput)
        assertTrue(state.hasSavedConfig)
        assertTrue(state.hasSavedPassword)
        assertNull(state.message)
        assertFalse(state.isError)
        assertEquals(1, state.configSavedCounter)

        viewModel.testConnection()
        assertEquals("new-secret", fake.testedConfigs.single().password)
        assertEquals("Fresh", fake.testedConfigs.single().remoteDir)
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
        assertFalse(state.isLoadingConfig)
        assertFalse(state.isSaving)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
        assertFalse(state.isError)
        assertNull(state.message)
        assertEquals(1, state.configSavedCounter)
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
        assertTrue(state.hasSavedConfig)
        assertFalse(state.isSaving)
        assertFalse(state.isBusy)
        assertFalse(state.isError)
        assertNull(state.message)
        assertEquals(1, state.configSavedCounter)
        assertFalse(state.toString().contains("new-secret"))
        assertFalse(state.toString().contains("saved-secret"))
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
        assertFalse(state.isSaving)
        assertFalse(state.isError)
        assertNull(state.message)
        assertEquals(1, state.configSavedCounter)
    }

    @Test
    fun `test connection preserves typed password spaces and blank input reuses saved password without saving`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val viewModel = configuredViewModel(fake)
        viewModel.updatePasswordInput("  typed-secret  ")

        viewModel.testConnection()

        assertEquals("  typed-secret  ", fake.testedConfigs.single().password)
        assertEquals("  typed-secret  ", viewModel.state.value.passwordInput)
        assertEquals(0, viewModel.state.value.configSavedCounter)
        assertFalse(viewModel.state.value.isTesting)
        assertFalse(viewModel.state.value.isError)

        viewModel.updatePasswordInput("")
        viewModel.testConnection()

        assertEquals("saved-secret", fake.testedConfigs.last().password)
        assertEquals("", viewModel.state.value.passwordInput)
        assertTrue(viewModel.state.value.hasSavedPassword)
        assertFalse(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isTesting)
        assertTrue(fake.savedConfigs.isEmpty())
        assertEquals(1, fake.loadCalls)
        assertEquals(0, viewModel.state.value.configSavedCounter)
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
        assertTrue(fake.testedConfigs.isEmpty())
        val state = viewModel.state.value
        assertTrue(state.isError)
        assertNotNull(state.message)
        assertTrue(state.message!!.contains("密码"))
        assertFalse(state.isSaving)
        assertFalse(state.isBusy)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
        assertEquals(0, state.configSavedCounter)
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
        viewModel.saveConfig()
        assertTrue(viewModel.state.value.message!!.contains("文件名"))
        assertTrue(fake.testedConfigs.isEmpty())
        assertTrue(fake.savedConfigs.isEmpty())
        assertTrue(viewModel.state.value.isError)
        assertFalse(viewModel.state.value.isBusy)
        assertEquals(0, viewModel.state.value.configSavedCounter)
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
        assertEquals(savedConfig, fake.storedConfig)
        val state = viewModel.state.value
        assertEquals("连接成功，WebDAV 地址与认证可用", state.message)
        assertFalse(state.isError)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
        assertTrue(state.hasSavedPassword)
        assertEquals("", state.passwordInput)
        assertEquals(savedConfig.serverUrl, state.serverUrl)
        assertEquals(0, state.configSavedCounter)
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
        assertEquals(0, state.configSavedCounter)
        assertFalse(state.toString().contains("saved-secret"))
    }

    @Test
    fun `test connection with unsaved typed config validates and does not mark config saved`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)
        viewModel.updateServerUrl(" https://dav.example.com/dav ")
        viewModel.updateUsername(" alice ")
        viewModel.updatePasswordInput(" typed-secret ")
        viewModel.updateRemoteDir("  ")
        viewModel.updateFileName("  sync.json  ")

        viewModel.testConnection()

        val tested = fake.testedConfigs.single()
        assertEquals("https://dav.example.com/dav", tested.serverUrl)
        assertEquals("alice", tested.username)
        assertEquals(" typed-secret ", tested.password)
        assertEquals("", tested.remoteDir)
        assertEquals("sync.json", tested.fileName)
        assertTrue(fake.savedConfigs.isEmpty())
        val state = viewModel.state.value
        assertEquals("连接成功，WebDAV 地址与认证可用", state.message)
        assertFalse(state.isError)
        assertFalse(state.hasSavedConfig)
        assertFalse(state.hasSavedPassword)
        assertEquals(" typed-secret ", state.passwordInput)
        assertEquals(0, state.configSavedCounter)
        assertFalse(state.isTesting)
        assertFalse(state.isBusy)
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
        assertFalse(state.isLoadingConfig)
        assertEquals(0, state.configSavedCounter)
    }

    @Test
    fun `testing state blocks concurrent config and test operations and field edits`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val gate = CompletableDeferred<Unit>()
        fake.testGate = gate
        val viewModel = configuredViewModel(fake)

        viewModel.testConnection()
        assertEquals(listOf(savedConfig), fake.testedConfigs)
        assertTrue(viewModel.state.value.isTesting)
        assertTrue(viewModel.state.value.isBusy)
        assertFalse(viewModel.state.value.isSaving)

        viewModel.testConnection()
        viewModel.saveConfig()
        viewModel.updateServerUrl("https://other.example.com/")
        viewModel.updateUsername("other")
        viewModel.updatePasswordInput("other-secret")
        viewModel.updateRemoteDir("Other")
        viewModel.updateFileName("other.json")

        assertEquals(1, fake.testedConfigs.size)
        assertTrue(fake.savedConfigs.isEmpty())
        val state = viewModel.state.value
        assertEquals(savedConfig.serverUrl, state.serverUrl)
        assertEquals(savedConfig.username, state.username)
        assertEquals(savedConfig.remoteDir, state.remoteDir)
        assertEquals(savedConfig.fileName, state.fileName)
        assertEquals("", state.passwordInput)
        assertTrue(state.isTesting)
        assertTrue(state.isBusy)
        assertFalse(state.isSaving)
        assertEquals(0, state.configSavedCounter)

        gate.complete(Unit)

        val done = viewModel.state.value
        assertFalse(done.isTesting)
        assertFalse(done.isBusy)
        assertFalse(done.isError)
        assertEquals("连接成功，WebDAV 地址与认证可用", done.message)
    }

    @Test
    fun `saving state blocks concurrent config and test operations and field edits`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig)
        val gate = CompletableDeferred<Unit>()
        fake.saveGate = gate
        val viewModel = configuredViewModel(fake)
        viewModel.updateUsername("alice-new")

        viewModel.saveConfig()
        assertEquals(1, fake.savedConfigs.size)
        assertEquals("alice-new", fake.savedConfigs.single().username)
        assertTrue(viewModel.state.value.isSaving)
        assertTrue(viewModel.state.value.isBusy)
        assertFalse(viewModel.state.value.isTesting)
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)

        viewModel.saveConfig()
        viewModel.testConnection()
        viewModel.updateServerUrl("https://other.example.com/")
        viewModel.updateUsername("other")
        viewModel.updatePasswordInput("other-secret")
        viewModel.updateRemoteDir("Other")
        viewModel.updateFileName("other.json")

        assertEquals(1, fake.savedConfigs.size)
        assertTrue(fake.testedConfigs.isEmpty())
        val state = viewModel.state.value
        assertEquals(savedConfig.serverUrl, state.serverUrl)
        assertEquals("alice-new", state.username)
        assertEquals(savedConfig.remoteDir, state.remoteDir)
        assertEquals(savedConfig.fileName, state.fileName)
        assertEquals("", state.passwordInput)
        assertTrue(state.isSaving)
        assertTrue(state.isBusy)
        assertEquals(0, state.configSavedCounter)

        gate.complete(Unit)

        val done = viewModel.state.value
        assertFalse(done.isSaving)
        assertFalse(done.isBusy)
        assertFalse(done.isError)
        assertNull(done.message)
        assertEquals(1, done.configSavedCounter)
        assertEquals(savedConfig.copy(username = "alice-new"), fake.storedConfig)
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
        assertFalse(state.isSaving)
        assertFalse(state.isBusy)
        assertFalse(state.isLoadingConfig)
        assertTrue(state.hasSavedConfig)
        assertTrue(state.hasSavedPassword)
        assertEquals("new-secret", state.passwordInput)
        assertEquals("saved-secret", fake.storedConfig?.password)
        assertEquals(0, state.configSavedCounter)
    }

    @Test
    fun `save failure with non SyncException falls back and resets saving state`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            saveFailure = IllegalStateException("SQLiteConstraintException: disk I/O error")
        }
        val viewModel = configuredViewModel(fake)

        viewModel.saveConfig()

        val state = viewModel.state.value
        assertEquals("保存 WebDAV 配置失败，请稍后重试", state.message)
        assertTrue(state.isError)
        assertFalse(state.isSaving)
        assertFalse(state.isBusy)
        assertFalse(state.message!!.contains("SQLite"))
        assertEquals(0, state.configSavedCounter)
    }

    @Test
    fun `errors never expose saved or typed passwords or authorization headers`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            testFailure = SyncException(
                "测试失败：Authorization: Basic dXNlcjpwYXNz，password=saved-secret",
            )
        }
        val viewModel = configuredViewModel(fake)

        viewModel.testConnection()

        val savedSecretFailure = viewModel.state.value
        assertTrue(savedSecretFailure.isError)
        assertEquals("测试连接失败，请稍后重试", savedSecretFailure.message)
        assertFalse(savedSecretFailure.message!!.contains("saved-secret"))
        assertFalse(savedSecretFailure.message!!.contains("Authorization", ignoreCase = true))
        assertFalse(savedSecretFailure.message!!.contains("Basic", ignoreCase = true))
        assertFalse(savedSecretFailure.message!!.contains("dXNlcjpwYXNz"))
        assertFalse(savedSecretFailure.isTesting)
        assertFalse(savedSecretFailure.isBusy)
        assertFalse(savedSecretFailure.toString().contains("saved-secret"))

        fake.testFailure = SyncException("测试失败：typed-secret Authorization top-secret-token")
        viewModel.updatePasswordInput("typed-secret")
        viewModel.testConnection()

        val typedFailure = viewModel.state.value
        assertTrue(typedFailure.isError)
        assertEquals("测试连接失败，请稍后重试", typedFailure.message)
        assertFalse(typedFailure.message!!.contains("typed-secret"))
        assertFalse(typedFailure.message!!.contains("Authorization", ignoreCase = true))
        assertFalse(typedFailure.isTesting)
        assertFalse(typedFailure.isBusy)
        assertEquals("typed-secret", typedFailure.passwordInput)
        assertFalse(typedFailure.toString().contains("saved-secret"))

        fake.testFailure = null
        fake.saveFailure = SyncException("保存失败：saved-secret")
        viewModel.updatePasswordInput("")
        viewModel.saveConfig()

        val saveFailure = viewModel.state.value
        assertTrue(saveFailure.isError)
        assertEquals("保存 WebDAV 配置失败，请稍后重试", saveFailure.message)
        assertEquals(1, fake.savedConfigs.size)
        assertEquals("saved-secret", fake.storedConfig?.password)
        assertFalse(saveFailure.isSaving)
        assertFalse(saveFailure.toString().contains("saved-secret"))
    }

    @Test
    fun `dismiss message only clears matching message and resets error flag`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            testFailure = SyncException("测试失败：网络超时")
        }
        val viewModel = configuredViewModel(fake)
        viewModel.testConnection()
        assertEquals("测试失败：网络超时", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        viewModel.dismissMessage("不同的消息")
        assertEquals("测试失败：网络超时", viewModel.state.value.message)
        assertTrue(viewModel.state.value.isError)

        viewModel.dismissMessage("测试失败：网络超时")
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
        assertEquals(savedConfig.serverUrl, viewModel.state.value.serverUrl)
        assertTrue(viewModel.state.value.hasSavedConfig)
        assertFalse(viewModel.state.value.isBusy)

        viewModel.testConnection()
        assertNotNull(viewModel.state.value.message)
        viewModel.dismissMessage()
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `configSavedCounter increments exactly on save success`() {
        val fake = FakeSyncCoordinator(storedConfig = savedConfig).apply {
            saveFailure = SyncException("保存失败：磁盘已满")
        }
        val viewModel = configuredViewModel(fake)
        assertEquals(0, viewModel.state.value.configSavedCounter)

        viewModel.testConnection()
        assertFalse(viewModel.state.value.isError)
        assertEquals(0, viewModel.state.value.configSavedCounter)

        viewModel.saveConfig()
        assertTrue(viewModel.state.value.isError)
        assertEquals(0, viewModel.state.value.configSavedCounter)
        assertFalse(viewModel.state.value.isSaving)

        fake.saveFailure = null
        viewModel.updateUsername("alice-2")
        viewModel.saveConfig()
        assertFalse(viewModel.state.value.isError)
        assertEquals(1, viewModel.state.value.configSavedCounter)
        assertEquals("alice-2", fake.storedConfig?.username)

        viewModel.updateUsername("alice-3")
        viewModel.saveConfig()
        assertEquals(2, viewModel.state.value.configSavedCounter)
        assertEquals("alice-3", fake.storedConfig?.username)

        viewModel.updateFileName("  ")
        viewModel.saveConfig()
        assertTrue(viewModel.state.value.isError)
        assertEquals(2, viewModel.state.value.configSavedCounter)

        viewModel.dismissMessage()
        assertEquals(2, viewModel.state.value.configSavedCounter)
    }
}
