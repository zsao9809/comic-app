package com.baimiao.reader.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.data.sync.SyncCoordinator
import com.baimiao.reader.data.sync.SyncException
import com.baimiao.reader.data.sync.WebDavConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SyncConfigUiState(
    val serverUrl: String = "",
    val username: String = "",
    val passwordInput: String = "",
    val remoteDir: String = "Baimiao",
    val fileName: String = "baimiao-sync.json",
    val hasSavedPassword: Boolean = false,
    val hasSavedConfig: Boolean = false,
    val isLoadingConfig: Boolean = true,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val configSavedCounter: Int = 0,
) {
    val isBusy: Boolean get() = isSaving || isTesting
}

class SyncConfigViewModel(
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {
    private val _state = MutableStateFlow(SyncConfigUiState())
    val state: StateFlow<SyncConfigUiState> = _state.asStateFlow()

    /** Full saved configuration, including the password, never copied into [SyncConfigUiState]. */
    private var savedConfig: WebDavConfig? = null

    // Per-field edit markers keep a slow initial load from overwriting any field edited
    // programmatically (the config screen only composes inputs after loading finishes).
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
                            isLoadingConfig = false,
                        )
                    }
                } else {
                    // A null result or a config saved while the load was in flight is complete;
                    // never overwrite newer form/saved state with the stale load result.
                    _state.update { it.copy(isLoadingConfig = false) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (savedConfig == null) {
                    _state.update { current ->
                        current.copy(
                            message = errorMessage(error, "读取 WebDAV 配置失败，请稍后重试"),
                            isError = true,
                            isLoadingConfig = false,
                        )
                    }
                } else {
                    _state.update { it.copy(isLoadingConfig = false) }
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
        if (_state.value.isBusy) return
        val config = resolveConfig() ?: return
        _state.update { it.copy(isSaving = true, message = null, isError = false) }
        viewModelScope.launch {
            var normalized: WebDavConfig? = null
            var failure: String? = null
            try {
                normalized = syncCoordinator.saveConfig(config)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failure = errorMessage(error, "保存 WebDAV 配置失败，请稍后重试")
            } finally {
                val saved = normalized
                if (saved != null && failure == null) {
                    savedConfig = saved
                    _state.update { current ->
                        current.copy(
                            serverUrl = saved.serverUrl,
                            username = saved.username,
                            passwordInput = "",
                            remoteDir = saved.remoteDir,
                            fileName = saved.fileName,
                            hasSavedPassword = true,
                            hasSavedConfig = true,
                            isLoadingConfig = false,
                            isSaving = false,
                            message = null,
                            isError = false,
                            configSavedCounter = current.configSavedCounter + 1,
                        )
                    }
                } else {
                    _state.update { current ->
                        current.copy(
                            isSaving = false,
                            message = failure,
                            isError = failure != null,
                        )
                    }
                }
            }
        }
    }

    fun testConnection() {
        if (_state.value.isBusy) return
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

    private inline fun updateIfIdle(transform: (SyncConfigUiState) -> SyncConfigUiState) {
        _state.update { current ->
            if (current.isBusy) current else transform(current)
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
