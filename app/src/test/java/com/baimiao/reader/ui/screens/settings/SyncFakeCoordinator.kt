package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import com.baimiao.reader.data.sync.SyncCompletion
import com.baimiao.reader.data.sync.SyncCoordinator
import com.baimiao.reader.data.sync.SyncCounts
import com.baimiao.reader.data.sync.WebDavConfig
import kotlinx.coroutines.CompletableDeferred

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
        // Snapshot before waiting so a slow load returns what was stored when it started.
        val snapshot = storedConfig
        loadGate?.await()
        loadFailure?.let { throw it }
        return snapshot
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

internal val savedConfig = WebDavConfig(
    serverUrl = "https://dav.example.com/dav/",
    username = "alice",
    password = "saved-secret",
    remoteDir = "Baimiao",
    fileName = "baimiao-sync.json",
)
