package com.baimiao.reader.data.sync

import android.net.Uri

data class WebDavConfig(
    val serverUrl: String,
    val username: String,
    val password: String,
    val remoteDir: String = "Baimiao",
    val fileName: String = "baimiao-sync.json",
)

data class SyncCounts(val bookshelf: Int, val history: Int, val chapterProgress: Int)

data class SyncCompletion(val counts: SyncCounts, val message: String)

open class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface SyncCoordinator {
    suspend fun loadSavedConfig(): WebDavConfig?
    suspend fun saveConfig(config: WebDavConfig): WebDavConfig
    suspend fun testConnection(config: WebDavConfig)
    suspend fun synchronize(config: WebDavConfig): SyncCompletion
    suspend fun upload(config: WebDavConfig): SyncCompletion
    suspend fun downloadMerge(config: WebDavConfig): SyncCompletion
    suspend fun exportBackup(uri: Uri): SyncCompletion
    suspend fun importMerge(uri: Uri): SyncCompletion
    suspend fun overwriteImport(uri: Uri): SyncCompletion
    suspend fun clearLocalSyncData(): SyncCompletion
}
