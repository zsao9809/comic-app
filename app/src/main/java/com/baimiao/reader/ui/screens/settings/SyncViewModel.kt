package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.data.sync.SyncCompletion
import com.baimiao.reader.data.sync.SyncCoordinator
import com.baimiao.reader.data.sync.SyncCounts
import com.baimiao.reader.data.sync.SyncException
import com.baimiao.reader.data.sync.WebDavConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncUiState(
    val serverUrl: String = "",
    val username: String = "",
    val passwordInput: String = "",
    val remoteDir: String = "Baimiao",
    val fileName: String = "baimiao-sync.json",
    val hasSavedPassword: Boolean = false,
    val hasSavedConfig: Boolean = false,
    val isBusy: Boolean = false,
    val isTesting: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

class SyncViewModel(
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {
    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    /** Full saved configuration, including the password, never copied into [SyncUiState]. */
    private var savedConfig: WebDavConfig? = null

    // Per-field edit markers let a slow initial load fill untouched fields without discarding
    // anything the user already typed while the load was in flight.
    private var serverUrlEdited = false
    private var usernameEdited = false
    private var passwordEdited = false
    private var remoteDirEdited = false
    private var fileNameEdited = false

    init {
        viewModelScope.launch {
            try {
                val saved = syncCoordinator.loadSavedConfig()
                if (saved != null && savedConfig == null) {
                    savedConfig = saved
                    _state.update { current ->
                        current.copy(
                            serverUrl = if (serverUrlEdited) current.serverUrl else saved.serverUrl,
                            username = if (usernameEdited) current.username else saved.username,
                            passwordInput = if (passwordEdited) current.passwordInput else "",
                            remoteDir = if (remoteDirEdited) current.remoteDir else saved.remoteDir,
                            fileName = if (fileNameEdited) current.fileName else saved.fileName,
                            hasSavedPassword = true,
                            hasSavedConfig = true,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { current ->
                    current.copy(
                        message = errorMessage(error, "读取 WebDAV 配置失败，请稍后重试"),
                        isError = true,
                    )
                }
            }
        }
    }

    fun updateServerUrl(value: String) = updateIfIdle {
        serverUrlEdited = true
        it.copy(serverUrl = value)
    }

    fun updateUsername(value: String) = updateIfIdle {
        usernameEdited = true
        it.copy(username = value)
    }

    fun updatePasswordInput(value: String) = updateIfIdle {
        passwordEdited = true
        it.copy(passwordInput = value)
    }

    fun updateRemoteDir(value: String) = updateIfIdle {
        remoteDirEdited = true
        it.copy(remoteDir = value)
    }

    fun updateFileName(value: String) = updateIfIdle {
        fileNameEdited = true
        it.copy(fileName = value)
    }

    fun saveConfig() {
        if (isLocked()) return
        val config = resolveConfig() ?: return
        runBusy("保存 WebDAV 配置失败，请稍后重试") {
            val normalized = syncCoordinator.saveConfig(config)
            savedConfig = normalized
            _state.update { current ->
                current.copy(
                    serverUrl = normalized.serverUrl,
                    username = normalized.username,
                    passwordInput = "",
                    remoteDir = normalized.remoteDir,
                    fileName = normalized.fileName,
                    hasSavedPassword = true,
                    hasSavedConfig = true,
                )
            }
            "WebDAV 配置已保存"
        }
    }

    fun testConnection() {
        if (isLocked()) return
        val config = resolveConfig() ?: return
        _state.update { it.copy(isTesting = true, message = null, isError = false) }
        viewModelScope.launch {
            var resultMessage: String? = null
            var isError = false
            try {
                syncCoordinator.testConnection(config)
                resultMessage = "连接成功，WebDAV 地址与认证可用"
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                resultMessage = errorMessage(error, "测试连接失败，请稍后重试")
                isError = true
            } finally {
                _state.update { current ->
                    current.copy(
                        isTesting = false,
                        message = resultMessage,
                        isError = isError,
                    )
                }
            }
        }
    }

    fun synchronize() {
        if (isLocked()) return
        val config = resolveConfig() ?: return
        runBusy("同步失败，请稍后重试") {
            completionMessage(syncCoordinator.synchronize(config), "同步完成")
        }
    }

    fun upload() {
        if (isLocked()) return
        val config = resolveConfig() ?: return
        runBusy("上传云端失败，请稍后重试") {
            completionMessage(syncCoordinator.upload(config), "上传完成")
        }
    }

    fun downloadMerge() {
        if (isLocked()) return
        val config = resolveConfig() ?: return
        runBusy("下载合并失败，请稍后重试") {
            completionMessage(syncCoordinator.downloadMerge(config), "下载合并完成")
        }
    }

    fun exportBackup(uri: Uri) {
        if (isLocked()) return
        runBusy("导出失败，请稍后重试") {
            completionMessage(syncCoordinator.exportBackup(uri), "导出完成")
        }
    }

    fun importMerge(uri: Uri) {
        if (isLocked()) return
        runBusy("导入失败，请稍后重试") {
            completionMessage(syncCoordinator.importMerge(uri), "导入完成")
        }
    }

    fun overwriteImport(uri: Uri) {
        if (isLocked()) return
        runBusy("覆盖导入失败，请稍后重试") {
            completionMessage(syncCoordinator.overwriteImport(uri), "覆盖导入完成")
        }
    }

    fun clearLocalSyncData() {
        if (isLocked()) return
        runBusy("清空本地同步数据失败，请稍后重试") {
            completionMessage(syncCoordinator.clearLocalSyncData(), "本地同步数据已清空")
        }
    }

    /**
     * Clears the one-shot message. When [expected] is supplied, the message is only cleared if it
     * still matches, so a finishing snackbar cannot dismiss a newer operation result.
     */
    fun dismissMessage(expected: String? = null) {
        _state.update { current ->
            if (expected != null && current.message != expected) {
                current
            } else {
                current.copy(message = null, isError = false)
            }
        }
    }

    private fun isLocked(): Boolean = _state.value.let { it.isBusy || it.isTesting }

    private inline fun updateIfIdle(transform: (SyncUiState) -> SyncUiState) {
        _state.update { current ->
            if (current.isBusy || current.isTesting) current else transform(current)
        }
    }

    private fun resolveConfig(): WebDavConfig? {
        val current = _state.value
        val serverUrl = current.serverUrl.trim()
        val username = current.username.trim()
        val remoteDir = current.remoteDir.trim()
        val fileName = current.fileName.trim()
        val password = current.passwordInput.ifEmpty {
            savedConfig?.password.orEmpty()
        }
        val validation = when {
            serverUrl.isEmpty() -> "请填写 WebDAV 地址（以 https:// 开头）"
            !serverUrl.startsWith("https://", ignoreCase = true) ->
                "WebDAV 地址必须以 https:// 开头，不支持明文 HTTP"
            username.isEmpty() -> "请填写 WebDAV 用户名"
            password.isEmpty() -> "请填写 WebDAV 密码；已保存凭据时可留空保持不变"
            fileName.isEmpty() -> "请填写同步文件名"
            else -> null
        }
        if (validation != null) {
            _state.update { it.copy(message = validation, isError = true) }
            return null
        }
        return WebDavConfig(
            serverUrl = serverUrl,
            username = username,
            password = password,
            remoteDir = remoteDir,
            fileName = fileName,
        )
    }

    private fun runBusy(fallbackError: String, block: suspend () -> String) {
        if (isLocked()) return
        _state.update { it.copy(isBusy = true, message = null, isError = false) }
        viewModelScope.launch {
            var completion: String? = null
            var failure: String? = null
            try {
                completion = block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = errorMessage(error, fallbackError)
            } finally {
                _state.update { current ->
                    current.copy(
                        isBusy = false,
                        message = failure ?: completion,
                        isError = failure != null,
                    )
                }
            }
        }
    }

    private fun completionMessage(completion: SyncCompletion, successPrefix: String): String {
        val message = completion.message
        if (message.isNotBlank() && !containsSensitiveData(message)) return message
        return "$successPrefix：${countsText(completion.counts)}"
    }

    private fun countsText(counts: SyncCounts): String =
        "书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}"

    private fun errorMessage(error: Throwable, fallback: String): String {
        if (error !is SyncException) return fallback
        val raw = error.message?.trim().orEmpty()
        return if (raw.isEmpty() || containsSensitiveData(raw)) fallback else raw
    }

    private fun containsSensitiveData(text: String): Boolean {
        if (text.contains("authorization", ignoreCase = true)) return true
        if (basicAuthTokenRegex.containsMatchIn(text)) return true
        val secrets = buildList {
            val savedPassword = savedConfig?.password.orEmpty()
            if (savedPassword.isNotEmpty()) add(savedPassword)
            val trimmedSaved = savedPassword.trim()
            if (trimmedSaved.isNotEmpty() && trimmedSaved != savedPassword) add(trimmedSaved)
            val typed = _state.value.passwordInput
            if (typed.isNotEmpty()) add(typed)
            val trimmed = typed.trim()
            if (trimmed.isNotEmpty() && trimmed != typed) add(trimmed)
        }
        return secrets.any(text::contains)
    }

    private companion object {
        val basicAuthTokenRegex = Regex("(?i)\\bbasic\\s+[a-z0-9+/=]{4,}")
    }
}
