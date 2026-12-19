package com.baimiao.reader.data.sync

import android.net.Uri
import com.baimiao.reader.core.TimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates the three-table sync workflow (protocol §6/§7).
 *
 * Count conventions used in completion messages:
 * - `upload` / `synchronize` report counts of the final exported (uploaded) local package.
 * - `downloadMerge` / `importMerge` / `overwriteImport` report counts of the validated package
 *   being applied (after last-wins duplicate resolution).
 * - `exportBackup` reports counts of the exported local package; `clearLocalSyncData` reports
 *   `0/0/0`.
 */
class SyncManager(
    private val localStore: SyncLocalStore,
    private val webDav: WebDavTransport,
    private val configStore: WebDavConfigRepository,
    private val documents: SyncDocumentIo,
    private val recoveryStore: SyncRecoveryStore,
    private val time: TimeProvider = TimeProvider.System,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SyncCoordinator {

    override suspend fun loadSavedConfig(): WebDavConfig? = withContext(ioDispatcher) {
        try {
            configStore.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取已保存的 WebDAV 配置失败，请重新填写并保存", e)
        }
    }

    override suspend fun saveConfig(config: WebDavConfig): WebDavConfig = withContext(ioDispatcher) {
        try {
            if (config.password.isNotEmpty()) {
                val normalized = WebDavConfigValidator.validateAndNormalize(config)
                WebDavConfigValidator.validateAndNormalize(configStore.save(normalized))
            } else {
                // Validate URL, username, remote dir and file name first, while letting the
                // config store resolve/reuse a previously saved password before requiring one.
                WebDavConfigValidator.validateAndNormalize(config.copy(password = PASSWORD_PROBE))
                val saved = configStore.save(config)
                WebDavConfigValidator.validateAndNormalize(saved)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("保存 WebDAV 配置失败，请重试", e)
        }
    }

    override suspend fun testConnection(config: WebDavConfig): Unit = withContext(ioDispatcher) {
        val normalized = WebDavConfigValidator.validateAndNormalize(config)
        try {
            webDav.testConnection(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("测试连接失败：网络请求失败，请检查网络后重试", e)
        }
    }

    override suspend fun synchronize(config: WebDavConfig): SyncCompletion = withContext(ioDispatcher) {
        val normalized = WebDavConfigValidator.validateAndNormalize(config)

        // Phase 1: download + validate. Any failure here leaves local data untouched and never PUTs.
        val remoteBytes = try {
            webDav.get(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("下载云端同步文件失败，请检查网络后重试", e)
        }
        val created = remoteBytes == null
        // 404 is treated as an empty remote package; otherwise decode/validate fully first.
        val remotePackage = if (remoteBytes == null) {
            SyncPackage(source = SOURCE_ANDROID, exportedAt = null)
        } else {
            SyncCodec.decode(remoteBytes)
        }
        try {
            localStore.mergePackage(remotePackage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("合并云端数据到本地失败，本地数据未改动，请重试", e)
        }

        // Phase 2: local merge has committed. From here on, failures keep merged local data and
        // report a partial failure so the user can retry upload/sync.
        val now = time.nowMillis()
        val finalPackage: SyncPackage
        val finalBytes: ByteArray
        try {
            finalPackage = localStore.exportPackage(now)
            finalBytes = SyncCodec.encodeToBytes(finalPackage, nowMillis = now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "读取本地数据失败"
            throw SyncException(partialFailureMessage(reason), e)
        }
        try {
            webDav.put(normalized, finalBytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "网络或服务器错误"
            throw SyncException(partialFailureMessage(reason), e)
        }

        val counts = finalPackage.counts
        val message = if (created) {
            "同步完成，已创建云端文件：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}"
        } else {
            "同步完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}"
        }
        SyncCompletion(counts, message)
    }

    override suspend fun upload(config: WebDavConfig): SyncCompletion = withContext(ioDispatcher) {
        val normalized = WebDavConfigValidator.validateAndNormalize(config)
        val now = time.nowMillis()
        val pkg: SyncPackage
        val bytes: ByteArray
        try {
            pkg = localStore.exportPackage(now)
            bytes = SyncCodec.encodeToBytes(pkg, nowMillis = now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "读取本地数据失败"
            throw SyncException("导出本地同步数据失败：$reason", e)
        }
        try {
            webDav.put(normalized, bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "网络或服务器错误"
            throw SyncException("上传云端失败：$reason", e)
        }
        val counts = pkg.counts
        SyncCompletion(
            counts = counts,
            message = "上传完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}",
        )
    }

    override suspend fun downloadMerge(config: WebDavConfig): SyncCompletion = withContext(ioDispatcher) {
        val normalized = WebDavConfigValidator.validateAndNormalize(config)
        val remoteBytes = try {
            webDav.get(normalized)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("下载云端同步文件失败，请检查网络后重试", e)
        }
        if (remoteBytes == null) {
            throw SyncException("云端尚无同步文件，未改动本地")
        }
        val remotePackage = SyncCodec.decode(remoteBytes)
        try {
            localStore.mergePackage(remotePackage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("合并云端数据到本地失败，本地数据未改动，请重试", e)
        }
        val counts = remotePackage.counts
        SyncCompletion(
            counts = counts,
            message = "下载合并完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}",
        )
    }

    override suspend fun exportBackup(uri: Uri): SyncCompletion = withContext(ioDispatcher) {
        val now = time.nowMillis()
        val pkg: SyncPackage
        val bytes: ByteArray
        try {
            pkg = localStore.exportPackage(now)
            bytes = SyncCodec.encodeToBytes(pkg, nowMillis = now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "读取本地数据失败"
            throw SyncException("导出备份失败：$reason", e)
        }
        try {
            documents.writeBytes(uri, bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("导出备份失败：写入文件失败，请检查存储空间或保存位置", e)
        }
        val counts = pkg.counts
        SyncCompletion(
            counts = counts,
            message = "导出完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}",
        )
    }

    override suspend fun importMerge(uri: Uri): SyncCompletion = withContext(ioDispatcher) {
        val bytes = try {
            documents.readBytes(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取导入文件失败，请重新选择文件", e)
        }
        val pkg = SyncCodec.decode(bytes)
        try {
            localStore.mergePackage(pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("合并导入数据失败，本地数据未改动，请重试", e)
        }
        val counts = pkg.counts
        SyncCompletion(
            counts = counts,
            message = "导入完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}",
        )
    }

    override suspend fun overwriteImport(uri: Uri): SyncCompletion = withContext(ioDispatcher) {
        // 1. Read + fully validate first; nothing (not even recovery/) is touched on bad input.
        val bytes = try {
            documents.readBytes(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("读取导入文件失败，请重新选择文件", e)
        }
        val pkg = SyncCodec.decode(bytes)

        // 2. Snapshot current local data and rotate previous.json; any failure aborts here.
        val now = time.nowMillis()
        val snapshot = try {
            localStore.exportPackage(now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = (e as? SyncException)?.message ?: "读取本地数据失败"
            throw SyncException("生成恢复快照失败，已中止覆盖导入且未改动本地数据：$reason", e)
        }
        try {
            recoveryStore.writeSnapshot(snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("写入本地恢复快照失败，已中止覆盖导入且未改动本地数据", e)
        }

        // 3. Single transaction clear + insert. Room rolls back on any failure.
        try {
            localStore.overwritePackage(pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("覆盖导入失败，事务已回滚并保留原有本地数据，请重试", e)
        }
        val counts = pkg.counts
        SyncCompletion(
            counts = counts,
            message = "覆盖导入完成：书架 ${counts.bookshelf}，历史 ${counts.history}，进度 ${counts.chapterProgress}",
        )
    }

    override suspend fun clearLocalSyncData(): SyncCompletion = withContext(ioDispatcher) {
        try {
            localStore.clearLocalSyncData()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("清空本地同步数据失败，本地数据未改动，请重试", e)
        }
        SyncCompletion(
            counts = SyncCounts(0, 0, 0),
            message = "已清空本地同步数据：书架、历史和阅读进度已清除",
        )
    }

    private fun partialFailureMessage(reason: String): String =
        "本地已合并，但上传云端失败：$reason。可重试“上传云端”或再次同步。"

    private companion object {
        const val PASSWORD_PROBE = "password-validation-probe"
    }
}
