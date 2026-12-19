package com.baimiao.reader.data.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri

/** Storage Access Framework document gateway used by [SyncManager]. */
interface SyncDocumentIo {
    suspend fun readBytes(uri: Uri): ByteArray
    suspend fun writeBytes(uri: Uri, bytes: ByteArray)
}

/**
 * Reads/writes exported sync packages through [ContentResolver] streams with a strict 32 MiB
 * bounded read. The package never contains credentials or non-sync tables.
 */
class SyncDocumentStore(
    context: Context,
    private val maxBytes: Long = MAX_SYNC_BYTES,
) : SyncDocumentIo {
    private val resolver: ContentResolver =
        (context.applicationContext ?: context).contentResolver

    override suspend fun readBytes(uri: Uri): ByteArray =
        SyncDocumentStreams.read({ resolver.openInputStream(uri) }, maxBytes)

    override suspend fun writeBytes(uri: Uri, bytes: ByteArray) {
        SyncDocumentStreams.write({ resolver.openOutputStream(uri) }, bytes, maxBytes)
    }
}
