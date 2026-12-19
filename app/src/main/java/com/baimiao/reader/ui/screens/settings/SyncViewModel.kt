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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class SyncOperation(val progressText: String) {
    SYNCHRONIZE("正在双向同步…"),
    UPLOAD("正在上传云端…"),
    DOWNLOAD_MERGE("正在下载合并…"),
    EXPORT_BACKUP("正在导出备份…"),
    IMPORT_MERGE("正在导入合并…"),
    OVERWRITE_IMPORT("正在覆盖导入…"),
    CLEAR_LOCAL("正在清空本地同步数据…"),
}

data class SyncUiState(
    val isLoadingConfig: Boolean = true,
    val isConfigured: Boolean = false,
    val serverHost: String = "",
    val syncFilePath: String = "",
    val activeOperation: SyncOperation? = null,
    val message: String? = null,
    val isError: Boolean = false,
) {
    val isBusy: Boolean get() = activeOperation != null
}

class SyncViewModel(
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {
    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    /** Full saved configuration, including the password, never copied into [SyncUiState]. */
    private var savedConfig: WebDavConfig? = null

    private var refreshJob: Job? = null

    init {
        refreshConfig(showSavedMessage = false)
    }

    fun refreshConfig(showSavedMessage: Boolean = false) {
        refreshJob?.cancel()
        _state.update { it.copy(isLoadingConfig = true) }
        refreshJob = viewModelScope.launch {
            try {
                val saved = syncCoordinator.loadSavedConfig()
                if (saved == null) {
                    savedConfig = null
                    _state.update { current ->
                        current.copy(
                            isLoadingConfig = false,
                            isConfigured = false,
                            serverHost = "",
                            syncFilePath = "",
                            message = null,
                            isError = false,
                        )
                    }
                } else {
                    savedConfig = saved
                    val host = hostSummary(saved.serverUrl)
                    val path = syncFilePath(saved)
                    _state.update { current ->
                        current.copy(
                            isLoadingConfig = false,
                            isConfigured = true,
                            serverHost = host,
                            syncFilePath = path,
                        ).let { updated ->
                            if (showSavedMessage) {
                                updated.copy(message = SAVED_MESSAGE, isError = false)
                            } else {
                                updated
                            }
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Compute before clearing savedConfig so redaction still covers the old password.
                val failureMessage = errorMessage(error, LOAD_CONFIG_ERROR)
                savedConfig = null
                _state.update { current ->
                    current.copy(
                        isLoadingConfig = false,
                        isConfigured = false,
                        serverHost = "",
                        syncFilePath = "",
                        message = failureMessage,
                        isError = true,
                    )
                }
            }
        }
    }

    fun synchronize() {
        runOperation(SyncOperation.SYNCHRONIZE, "同步失败，请稍后重试") {
            val config = savedConfig ?: throw SyncException(CONFIGURE_FIRST)
            completionMessage(syncCoordinator.synchronize(config), "同步完成")
        }
    }

    fun upload() {
        runOperation(SyncOperation.UPLOAD, "上传云端失败，请稍后重试") {
            val config = savedConfig ?: throw SyncException(CONFIGURE_FIRST)
            completionMessage(syncCoordinator.upload(config), "上传完成")
        }
    }

    fun downloadMerge() {
        runOperation(SyncOperation.DOWNLOAD_MERGE, "下载合并失败，请稍后重试") {
            val config = savedConfig ?: throw SyncException(CONFIGURE_FIRST)
            completionMessage(syncCoordinator.downloadMerge(config), "下载合并完成")
        }
    }

    fun exportBackup(uri: Uri) {
        runOperation(SyncOperation.EXPORT_BACKUP, "导出失败，请稍后重试") {
            completionMessage(syncCoordinator.exportBackup(uri), "导出完成")
        }
    }

    fun importMerge(uri: Uri) {
        runOperation(SyncOperation.IMPORT_MERGE, "导入失败，请稍后重试") {
            completionMessage(syncCoordinator.importMerge(uri), "导入完成")
        }
    }

    fun overwriteImport(uri: Uri) {
        runOperation(SyncOperation.OVERWRITE_IMPORT, "覆盖导入失败，请稍后重试") {
            completionMessage(syncCoordinator.overwriteImport(uri), "覆盖导入完成")
        }
    }

    fun clearLocalSyncData() {
        runOperation(SyncOperation.CLEAR_LOCAL, "清空本地同步数据失败，请稍后重试") {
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

    private fun runOperation(
        operation: SyncOperation,
        fallbackError: String,
        block: suspend () -> String,
    ) {
        if (_state.value.isBusy) return
        _state.update { it.copy(activeOperation = operation, message = null, isError = false) }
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
                        activeOperation = null,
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
        val savedPassword = savedConfig?.password.orEmpty()
        if (savedPassword.isNotEmpty() && text.contains(savedPassword)) return true
        val trimmedSaved = savedPassword.trim()
        return trimmedSaved.isNotEmpty() && text.contains(trimmedSaved)
    }

    private fun hostSummary(serverUrl: String): String {
        val url = serverUrl.trim().toHttpUrlOrNull() ?: return ""
        val host = if (':' in url.host) "[${url.host}]" else url.host
        return if (url.port == 443) host else "$host:${url.port}"
    }

    private fun syncFilePath(config: WebDavConfig): String =
        listOf(config.remoteDir, config.fileName)
            .filter { it.isNotEmpty() }
            .joinToString("/")

    private companion object {
        const val SAVED_MESSAGE = "WebDAV 配置已保存"
        const val LOAD_CONFIG_ERROR = "读取 WebDAV 配置失败，请稍后重试"
        const val CONFIGURE_FIRST = "请先配置 WebDAV"
        val basicAuthTokenRegex = Regex("(?i)\\bbasic\\s+[a-z0-9+/=]{4,}")
    }
}
