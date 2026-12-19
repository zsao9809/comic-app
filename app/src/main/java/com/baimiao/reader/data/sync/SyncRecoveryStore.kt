package com.baimiao.reader.data.sync

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException

/** File primitives for [SyncRecoveryStore]; injectable so tests can simulate disk failures. */
interface RecoveryFileOps {
    fun exists(file: File): Boolean
    fun ensureDirectory(dir: File)
    fun readBytes(file: File): ByteArray
    fun writeTemp(dir: File, prefix: String, bytes: ByteArray): File
    fun commit(temp: File, target: File)
    fun delete(file: File)
    fun listFiles(dir: File): List<File>
}

class LocalRecoveryFileOps : RecoveryFileOps {
    override fun exists(file: File): Boolean = file.exists()

    override fun ensureDirectory(dir: File) {
        if (dir.isDirectory) return
        if (!dir.mkdirs() && !dir.isDirectory) {
            throw IOException("无法创建恢复快照目录")
        }
    }

    override fun readBytes(file: File): ByteArray = file.readBytes()

    override fun writeTemp(dir: File, prefix: String, bytes: ByteArray): File {
        val temp = File.createTempFile("$prefix-", ".tmp", dir)
        try {
            FileOutputStream(temp).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            return temp
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    override fun commit(temp: File, target: File) {
        try {
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun delete(file: File) {
        if (file.exists() && !file.delete()) {
            throw IOException("无法删除临时文件")
        }
    }

    override fun listFiles(dir: File): List<File> = dir.listFiles()?.toList().orEmpty()
}

/**
 * Local recovery snapshots for overwrite import (protocol §7.3/B8):
 * `filesDir/recovery/latest.json` and `previous.json`, both in `baimiao-sync` v1 format.
 *
 * All three files needed for a two-file commit are staged before anything is modified:
 * the new `latest.json`, the rotated copy of the old `latest.json`, and a backup of the old
 * `previous.json` (when it exists). `previous.json` is committed first and then `latest.json`.
 * If replacing `latest.json` fails after `previous.json` changed, the old `previous.json` is
 * restored from the staged backup (or deleted when it did not exist before). Any failure aborts
 * the overwrite import before the database is cleared.
 */
class SyncRecoveryStore(
    val directory: File,
    private val fileOps: RecoveryFileOps = LocalRecoveryFileOps(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    val latestFile: File get() = File(directory, LATEST_NAME)
    val previousFile: File get() = File(directory, PREVIOUS_NAME)

    suspend fun writeSnapshot(pkg: SyncPackage): File {
        val bytes = SyncCodec.encodeToBytes(pkg, nowMillis = clock())
        return writeSnapshotBytes(bytes)
    }

    internal fun writeSnapshotBytes(bytes: ByteArray): File {
        val latest = latestFile
        val previous = previousFile
        var newLatestTemp: File? = null
        var rotatedPreviousTemp: File? = null
        var previousBackupTemp: File? = null
        try {
            fileOps.ensureDirectory(directory)
            val hadLatest = fileOps.exists(latest)
            val hadPrevious = fileOps.exists(previous)
            val oldLatestBytes = if (hadLatest) fileOps.readBytes(latest) else null
            val oldPreviousBytes = if (hadPrevious) fileOps.readBytes(previous) else null

            // Stage every file before modifying latest.json or previous.json.
            val stagedLatest = fileOps.writeTemp(directory, "latest", bytes)
            newLatestTemp = stagedLatest
            if (oldLatestBytes != null) {
                rotatedPreviousTemp = fileOps.writeTemp(directory, "previous", oldLatestBytes)
            }
            if (oldPreviousBytes != null) {
                previousBackupTemp = fileOps.writeTemp(
                    directory,
                    "previous-backup",
                    oldPreviousBytes,
                )
            }

            var previousChanged = false
            try {
                val stagedPrevious = rotatedPreviousTemp
                if (stagedPrevious != null) {
                    fileOps.commit(stagedPrevious, previous)
                    rotatedPreviousTemp = null
                    previousChanged = true
                }
                fileOps.commit(stagedLatest, latest)
                newLatestTemp = null
            } catch (e: CancellationException) {
                val previousDiffers = oldLatestBytes != null &&
                    rotatedPreviousTemp != null &&
                    previousDiffersFromBefore(previous, oldPreviousBytes)
                if (previousChanged || previousDiffers) {
                    // Best-effort synchronous rollback so cancellation does not lose previous.json.
                    runCatching { restorePrevious(previous, oldPreviousBytes, previousBackupTemp) }
                }
                throw e
            } catch (e: Exception) {
                val previousDiffers = oldLatestBytes != null &&
                    rotatedPreviousTemp != null &&
                    previousDiffersFromBefore(previous, oldPreviousBytes)
                val previousTouched = previousChanged || previousDiffers
                var rollbackFailure: Throwable? = null
                if (previousTouched) {
                    rollbackFailure = restorePrevious(previous, oldPreviousBytes, previousBackupTemp)
                }
                if (rollbackFailure != null) {
                    val error = SyncException(
                        "写入本地恢复快照失败，且旧快照回滚失败，已中止覆盖导入，本地数据库未改动",
                        e,
                    )
                    error.addSuppressed(rollbackFailure)
                    throw error
                }
                throw e
            }
            return latest
        } catch (e: CancellationException) {
            throw e
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("写入本地恢复快照失败，已中止覆盖导入且未改动本地数据", e)
        } finally {
            cleanupTemp(newLatestTemp)
            cleanupTemp(rotatedPreviousTemp)
            cleanupTemp(previousBackupTemp)
            runCatching { cleanupStaleTemps() }
        }
    }

    /**
     * Restores `previous.json` to its exact pre-write state. Returns null on success or the
     * rollback failure. Cancellation is rethrown so coroutine cancellation semantics are kept.
     */
    private fun restorePrevious(
        previous: File,
        oldPreviousBytes: ByteArray?,
        backupTemp: File?,
    ): Throwable? {
        if (oldPreviousBytes == null) {
            // previous.json did not exist before this rotation; remove the newly created copy.
            return try {
                if (fileOps.exists(previous)) fileOps.delete(previous)
                if (fileOps.exists(previous)) IOException("无法删除新创建的 previous.json") else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!existsQuietly(previous)) null else e
            }
        }

        if (backupTemp != null && existsQuietly(backupTemp)) {
            try {
                fileOps.commit(backupTemp, previous)
                return null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (matchesBytes(previous, oldPreviousBytes)) return null
                // Fall through to a fresh staged restore attempt below.
            }
        } else if (matchesBytes(previous, oldPreviousBytes)) {
            return null
        }

        var retryTemp: File? = null
        return try {
            retryTemp = fileOps.writeTemp(directory, "previous-restore", oldPreviousBytes)
            fileOps.commit(retryTemp, previous)
            retryTemp = null
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (matchesBytes(previous, oldPreviousBytes)) null else e
        } finally {
            cleanupTemp(retryTemp)
        }
    }

    private fun previousDiffersFromBefore(previous: File, oldPreviousBytes: ByteArray?): Boolean =
        if (oldPreviousBytes == null) {
            existsQuietly(previous)
        } else {
            !matchesBytes(previous, oldPreviousBytes)
        }

    private fun matchesBytes(file: File, expected: ByteArray): Boolean = runCatching {
        fileOps.exists(file) && fileOps.readBytes(file).contentEquals(expected)
    }.getOrDefault(false)

    private fun existsQuietly(file: File): Boolean = runCatching { fileOps.exists(file) }.getOrDefault(true)

    private fun cleanupTemp(file: File?) {
        if (file == null) return
        runCatching {
            if (fileOps.exists(file)) fileOps.delete(file)
        }
    }

    private fun cleanupStaleTemps() {
        for (file in fileOps.listFiles(directory)) {
            val name = file.name
            if (file != latestFile && file != previousFile && name.endsWith(".tmp")) {
                runCatching { fileOps.delete(file) }
            }
        }
    }

    companion object {
        const val LATEST_NAME = "latest.json"
        const val PREVIOUS_NAME = "previous.json"
    }
}
