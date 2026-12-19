package com.baimiao.reader.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.baimiao.reader.data.sync.SyncException
import com.baimiao.reader.testutil.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncViewModelUriTest {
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

    @Test
    fun `export backup passes SAF uri and reports completion without webdav config`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)
        val uri = Uri.parse("content://com.baimiao.reader.documents/document/export.json")

        viewModel.exportBackup(uri)

        assertEquals(listOf(uri), fake.exportedUris)
        assertTrue(fake.importedUris.isEmpty())
        assertTrue(fake.overwrittenUris.isEmpty())
        assertTrue(fake.savedConfigs.isEmpty())
        val state = viewModel.state.value
        assertEquals(fake.exportCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.isConfigured)
        assertFalse(state.isLoadingConfig)
    }

    @Test
    fun `import merge passes SAF uri and propagates readable error`() {
        val fake = FakeSyncCoordinator().apply {
            importFailure = SyncException("同步文件来自更新版本的应用，请先升级")
        }
        val viewModel = createViewModel(fake)
        val uri = Uri.parse("content://com.baimiao.reader.documents/document/import.json")

        viewModel.importMerge(uri)

        assertEquals(listOf(uri), fake.importedUris)
        assertTrue(fake.exportedUris.isEmpty())
        assertTrue(fake.overwrittenUris.isEmpty())
        val state = viewModel.state.value
        assertEquals("同步文件来自更新版本的应用，请先升级", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
    }

    @Test
    fun `overwrite import passes SAF uri only to overwrite operation and applies completion`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)
        val uri = Uri.parse("content://com.baimiao.reader.documents/document/overwrite.json")

        viewModel.overwriteImport(uri)

        assertEquals(listOf(uri), fake.overwrittenUris)
        assertTrue(fake.importedUris.isEmpty())
        assertTrue(fake.exportedUris.isEmpty())
        assertTrue(fake.synchronizedConfigs.isEmpty())
        assertTrue(fake.clearCalls == 0)
        val state = viewModel.state.value
        assertEquals(fake.overwriteCompletion.message, state.message)
        assertFalse(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.isConfigured)
    }

    @Test
    fun `import and overwrite operations expose active operation labels synchronously`() {
        val fake = FakeSyncCoordinator()
        val viewModel = createViewModel(fake)

        val importUri = Uri.parse("content://com.baimiao.reader.documents/document/import.json")
        val importGate = CompletableDeferred<Unit>()
        fake.importGate = importGate
        viewModel.importMerge(importUri)
        assertEquals(SyncOperation.IMPORT_MERGE, viewModel.state.value.activeOperation)
        assertEquals("正在导入合并…", viewModel.state.value.activeOperation?.progressText)
        assertTrue(viewModel.state.value.isBusy)
        importGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertFalse(viewModel.state.value.isBusy)
        assertEquals(fake.importCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)

        val overwriteUri = Uri.parse("content://com.baimiao.reader.documents/document/overwrite.json")
        val overwriteGate = CompletableDeferred<Unit>()
        fake.overwriteGate = overwriteGate
        viewModel.overwriteImport(overwriteUri)
        assertEquals(SyncOperation.OVERWRITE_IMPORT, viewModel.state.value.activeOperation)
        assertEquals("正在覆盖导入…", viewModel.state.value.activeOperation?.progressText)
        assertTrue(viewModel.state.value.isBusy)
        overwriteGate.complete(Unit)
        assertNull(viewModel.state.value.activeOperation)
        assertFalse(viewModel.state.value.isBusy)
        assertEquals(fake.overwriteCompletion.message, viewModel.state.value.message)
        assertFalse(viewModel.state.value.isError)
    }

    @Test
    fun `export error propagates and clears busy`() {
        val fake = FakeSyncCoordinator().apply {
            exportFailure = SyncException("导出失败：所选位置无法写入")
        }
        val viewModel = createViewModel(fake)

        viewModel.exportBackup(Uri.parse("content://com.baimiao.reader.documents/document/export.json"))

        val state = viewModel.state.value
        assertEquals("导出失败：所选位置无法写入", state.message)
        assertTrue(state.isError)
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
    }

    @Test
    fun `busy file operation blocks other file and cloud operations until completion`() {
        val fake = FakeSyncCoordinator()
        val gate = CompletableDeferred<Unit>()
        fake.exportGate = gate
        val viewModel = createViewModel(fake)
        val exportUri = Uri.parse("content://com.baimiao.reader.documents/document/export.json")
        val otherUri = Uri.parse("content://com.baimiao.reader.documents/document/other.json")

        viewModel.exportBackup(exportUri)
        assertTrue(viewModel.state.value.isBusy)
        assertEquals(SyncOperation.EXPORT_BACKUP, viewModel.state.value.activeOperation)
        assertEquals("正在导出备份…", viewModel.state.value.activeOperation?.progressText)

        viewModel.exportBackup(otherUri)
        viewModel.importMerge(otherUri)
        viewModel.overwriteImport(otherUri)
        viewModel.synchronize()
        viewModel.upload()
        viewModel.downloadMerge()
        viewModel.clearLocalSyncData()
        viewModel.dismissMessage()

        assertEquals(listOf(exportUri), fake.exportedUris)
        assertTrue(fake.importedUris.isEmpty())
        assertTrue(fake.overwrittenUris.isEmpty())
        assertTrue(fake.synchronizedConfigs.isEmpty())
        assertTrue(fake.uploadedConfigs.isEmpty())
        assertTrue(fake.downloadedConfigs.isEmpty())
        assertEquals(0, fake.clearCalls)
        assertTrue(viewModel.state.value.isBusy)
        assertEquals(SyncOperation.EXPORT_BACKUP, viewModel.state.value.activeOperation)

        gate.complete(Unit)

        val state = viewModel.state.value
        assertFalse(state.isBusy)
        assertNull(state.activeOperation)
        assertFalse(state.isError)
        assertEquals(fake.exportCompletion.message, state.message)
    }
}
