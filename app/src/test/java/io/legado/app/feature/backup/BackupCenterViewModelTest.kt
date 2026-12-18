package io.legado.app.feature.backup

import io.legado.app.R
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.gateway.WebDavBackupGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.model.WebDavRestoreStage
import io.legado.app.domain.model.settings.BackupSettings
import io.legado.app.domain.usecase.WebDavBackupUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackupCenterViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun configuredSettings(limit: Int = 0) = BackupSettings(
        webDavUrl = "https://dav.example.com/dav",
        webDavDir = "legado",
        webDavDeviceName = "Pixel",
        webDavAccount = "alice",
        webDavPassword = "secret",
        webDavVersionLimit = limit,
    )

    private fun version(
        name: String = "backup2026-12-18-Pixel.zip",
        time: Long = 1_800_000_000_000L,
        size: Long = 2048L,
        device: String? = "Pixel",
        legacy: Boolean = false,
    ) = WebDavBackup(
        name = name,
        lastModify = time,
        size = size,
        deviceName = device,
        isLegacy = legacy,
    )

    // region Initial load

    @Test
    fun `initial load maps newest device and legacy versions`() = runTest(dispatcher) {
        val backups = listOf(
            version(),
            version(
                name = "backup.zip",
                time = 1_700_000_000_000L,
                size = 0L,
                device = null,
                legacy = true,
            ),
            version(
                name = "backup2026-12-01.zip",
                time = 1_600_000_000_000L,
                size = 1_048_576L,
                device = null,
            ),
        )
        val fixture = Fixture(configuredSettings(), backups)

        advanceUntilIdle()

        val state = fixture.viewModel.uiState.value
        assertEquals(
            listOf("backup2026-12-18-Pixel.zip", "backup.zip", "backup2026-12-01.zip"),
            state.versions.map { it.name },
        )
        assertEquals(listOf(true, false, false), state.versions.map { it.isLatest })
        assertEquals(listOf(false, true, false), state.versions.map { it.isLegacy })
        assertEquals("Pixel", state.versions[0].deviceName)
        assertEquals("2.0 KB", state.versions[0].displaySize)
        assertEquals("", state.versions[1].displaySize)
        assertEquals("1.0 MB", state.versions[2].displaySize)
        assertEquals(1, fixture.gateway.getBackupsCount)
        assertEquals(1, fixture.gateway.syncConfigCount)
        assertTrue(state.versionsLoaded)
        assertFalse(state.versionsLoading)
        assertNull(state.versionsError)
        assertEquals(WebDavConnectionState.Ready, state.connection)
        assertTrue(state.isConfigured)
        assertFalse(state.isBusy)
    }

    @Test
    fun `unconfigured state skips cloud work and asks for configuration`() = runTest(dispatcher) {
        val fixture = Fixture(BackupSettings(), listOf(version()))
        val effects = recordEffects(fixture.viewModel)

        advanceUntilIdle()
        var state = fixture.viewModel.uiState.value
        assertFalse(state.isConfigured)
        assertEquals(WebDavConnectionState.Unconfigured, state.connection)
        assertTrue(state.versionsLoaded)
        assertTrue(state.versions.isEmpty())
        assertEquals(0, fixture.gateway.getBackupsCount)
        assertEquals(0, fixture.gateway.syncConfigCount)

        fixture.viewModel.onIntent(BackupCenterIntent.UploadNow)
        fixture.viewModel.onIntent(BackupCenterIntent.TestConnection)
        fixture.viewModel.onIntent(BackupCenterIntent.Refresh)
        advanceUntilIdle()

        state = fixture.viewModel.uiState.value
        assertEquals(0, fixture.gateway.backupCount)
        assertEquals(0, fixture.gateway.testConnectionCount)
        assertEquals(0, fixture.gateway.getBackupsCount)
        assertEquals(BackupUploadStatus.IDLE, state.upload.status)
        assertEquals(
            2,
            effects.count {
                it == BackupCenterEffect.ShowMessage(R.string.backup_center_config_required_message)
            },
        )
    }

    // endregion

    // region Upload

    @Test
    fun `upload streams real progress refreshes versions and blocks duplicate actions`() =
        runTest(dispatcher) {
            val initial = listOf(
                version(name = "backup2026-12-17-Pixel.zip", time = 1_700_000_000_000L)
            )
            val fixture = Fixture(configuredSettings(), initial)
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()
            assertEquals(1, fixture.gateway.getBackupsCount)

            val gate = CompletableDeferred<Unit>()
            val started = CompletableDeferred<Unit>()
            var progress: ((WebDavBackupProgress) -> Unit)? = null
            fixture.gateway.backupImpl = { onProgress ->
                progress = onProgress
                started.complete(Unit)
                gate.await()
            }

            viewModel.onIntent(BackupCenterIntent.UploadNow)
            advanceUntilIdle()

            assertTrue(started.isCompleted)
            var state = viewModel.uiState.value
            assertEquals(BackupUploadStatus.RUNNING, state.upload.status)
            assertTrue(state.upload.isRunning)
            assertTrue(state.isBusy)
            assertEquals(1, fixture.gateway.backupCount)

            // Duplicate and conflicting intents are ignored while the upload runs.
            viewModel.onIntent(BackupCenterIntent.UploadNow)
            viewModel.onIntent(BackupCenterIntent.RetryUpload)
            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.RequestRestore("backup2026-12-17-Pixel.zip"))
            viewModel.onIntent(BackupCenterIntent.Refresh)
            viewModel.onIntent(BackupCenterIntent.TestConnection)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(1, fixture.gateway.backupCount)
            assertEquals(1, fixture.gateway.getBackupsCount)
            assertEquals(0, fixture.gateway.testConnectionCount)
            assertNull(state.configDraft)
            assertNull(state.dialog)
            assertTrue(state.upload.isRunning)

            assertNotNull(progress)
            val reporter = progress!!
            reporter(WebDavBackupProgress(stage = WebDavBackupStage.COMPRESSING))
            state = viewModel.uiState.value
            assertEquals(BackupUploadStatus.RUNNING, state.upload.status)
            assertEquals(WebDavBackupStage.COMPRESSING, state.upload.stage)
            assertEquals(0L, state.upload.bytesSent)
            assertEquals(0L, state.upload.totalBytes)
            assertNull(
                backupProgressPercent(state.upload.bytesSent, state.upload.totalBytes)
            )

            reporter(
                WebDavBackupProgress(
                    stage = WebDavBackupStage.UPLOADING,
                    bytesSent = 512L,
                    totalBytes = 2048L,
                )
            )
            state = viewModel.uiState.value
            assertEquals(WebDavBackupStage.UPLOADING, state.upload.stage)
            assertEquals(512L, state.upload.bytesSent)
            assertEquals(2048L, state.upload.totalBytes)
            assertEquals(
                25,
                backupProgressPercent(state.upload.bytesSent, state.upload.totalBytes),
            )
            assertEquals(1, state.upload.attempt)

            reporter(
                WebDavBackupProgress(
                    stage = WebDavBackupStage.RETRYING,
                    bytesSent = 512L,
                    totalBytes = 2048L,
                    attempt = 2,
                    maxAttempts = 3,
                )
            )
            state = viewModel.uiState.value
            assertEquals(WebDavBackupStage.RETRYING, state.upload.stage)
            assertEquals(2, state.upload.attempt)
            assertEquals(3, state.upload.maxAttempts)

            val uploaded = version(name = "backup2026-12-18-Pixel.zip")
            fixture.gateway.backups = mutableListOf(uploaded, *initial.toTypedArray())
            gate.complete(Unit)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(BackupUploadStatus.SUCCEEDED, state.upload.status)
            assertFalse(state.upload.isRunning)
            assertNull(state.upload.stage)
            assertNull(state.upload.errorMessage)
            assertFalse(state.isBusy)
            assertEquals(WebDavConnectionState.Ready, state.connection)
            assertEquals(2, fixture.gateway.getBackupsCount)
            assertEquals(
                listOf("backup2026-12-18-Pixel.zip", "backup2026-12-17-Pixel.zip"),
                state.versions.map { it.name },
            )
            assertEquals(listOf(true, false), state.versions.map { it.isLatest })
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_upload_success_message)
                )
            )
        }

    @Test
    fun `failed upload keeps the error and can be retried`() = runTest(dispatcher) {
        val fixture = Fixture(configuredSettings(), listOf(version()))
        val viewModel = fixture.viewModel
        advanceUntilIdle()
        assertEquals(1, fixture.gateway.getBackupsCount)

        fixture.gateway.backupImpl = { throw IllegalStateException("quota exceeded") }
        viewModel.onIntent(BackupCenterIntent.UploadNow)
        advanceUntilIdle()

        var state = viewModel.uiState.value
        assertEquals(BackupUploadStatus.FAILED, state.upload.status)
        assertEquals("quota exceeded", state.upload.errorMessage)
        assertFalse(state.upload.isRunning)
        assertFalse(state.isBusy)
        assertEquals(1, fixture.gateway.backupCount)
        assertEquals(1, fixture.gateway.getBackupsCount)

        // Retry directly from the failure card.
        fixture.gateway.backupImpl = { }
        viewModel.onIntent(BackupCenterIntent.RetryUpload)
        advanceUntilIdle()

        state = viewModel.uiState.value
        assertEquals(BackupUploadStatus.SUCCEEDED, state.upload.status)
        assertNull(state.upload.errorMessage)
        assertEquals(2, fixture.gateway.backupCount)
        assertEquals(2, fixture.gateway.getBackupsCount)

        // A later failure can be dismissed without touching the version list.
        fixture.gateway.backupImpl = { throw IllegalStateException("network lost") }
        viewModel.onIntent(BackupCenterIntent.UploadNow)
        advanceUntilIdle()
        assertEquals(BackupUploadStatus.FAILED, viewModel.uiState.value.upload.status)
        viewModel.onIntent(BackupCenterIntent.DismissUploadResult)
        assertEquals(BackupUploadStatus.IDLE, viewModel.uiState.value.upload.status)
        assertEquals(1, viewModel.uiState.value.versions.size)
    }

    @Test
    fun `cancelling upload cancels the job and ignores late progress`() = runTest(dispatcher) {
        val fixture = Fixture(configuredSettings(), listOf(version()))
        val viewModel = fixture.viewModel
        val effects = recordEffects(viewModel)
        advanceUntilIdle()

        var progress: ((WebDavBackupProgress) -> Unit)? = null
        var cancelled = false
        fixture.gateway.backupImpl = { onProgress ->
            progress = onProgress
            onProgress(
                WebDavBackupProgress(
                    stage = WebDavBackupStage.UPLOADING,
                    bytesSent = 100L,
                    totalBytes = 1000L,
                )
            )
            try {
                awaitCancellation()
            } catch (error: CancellationException) {
                cancelled = true
                throw error
            }
        }

        viewModel.onIntent(BackupCenterIntent.UploadNow)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.upload.isRunning)
        assertEquals(100L, viewModel.uiState.value.upload.bytesSent)
        assertFalse(cancelled)

        viewModel.onIntent(BackupCenterIntent.CancelUpload)
        assertEquals(BackupUploadStatus.CANCELLED, viewModel.uiState.value.upload.status)
        assertNull(viewModel.uiState.value.upload.stage)
        assertFalse(viewModel.uiState.value.isBusy)
        advanceUntilIdle()

        assertTrue(cancelled)
        assertEquals(BackupUploadStatus.CANCELLED, viewModel.uiState.value.upload.status)

        // A late callback from the cancelled job must not move the state again.
        assertNotNull(progress)
        progress!!(
            WebDavBackupProgress(
                stage = WebDavBackupStage.UPLOADING,
                bytesSent = 900L,
                totalBytes = 1000L,
            )
        )
        assertEquals(100L, viewModel.uiState.value.upload.bytesSent)
        assertEquals(BackupUploadStatus.CANCELLED, viewModel.uiState.value.upload.status)
        assertTrue(
            effects.contains(
                BackupCenterEffect.ShowMessage(R.string.backup_center_upload_cancelled_message)
            )
        )
        // Cancel is not a failure: no retry hint and no cloud refresh.
        assertEquals(1, fixture.gateway.getBackupsCount)
        viewModel.onIntent(BackupCenterIntent.DismissUploadResult)
        assertEquals(BackupUploadStatus.IDLE, viewModel.uiState.value.upload.status)
    }

    @Test
    fun `restarting immediately after cancel is not clobbered by the old job`() =
        runTest(dispatcher) {
            val fixture = Fixture(configuredSettings(), listOf(version()))
            val viewModel = fixture.viewModel
            advanceUntilIdle()
            val secondGate = CompletableDeferred<Unit>()
            var calls = 0
            fixture.gateway.backupImpl = { onProgress ->
                calls++
                if (calls == 1) {
                    onProgress(
                        WebDavBackupProgress(
                            stage = WebDavBackupStage.UPLOADING,
                            bytesSent = 10L,
                            totalBytes = 100L,
                        )
                    )
                    awaitCancellation()
                } else {
                    onProgress(
                        WebDavBackupProgress(
                            stage = WebDavBackupStage.UPLOADING,
                            bytesSent = 50L,
                            totalBytes = 100L,
                        )
                    )
                    secondGate.await()
                }
            }

            viewModel.onIntent(BackupCenterIntent.UploadNow)
            advanceUntilIdle()
            assertEquals(10L, viewModel.uiState.value.upload.bytesSent)

            // Cancel and immediately start the next attempt on the same frame.
            viewModel.onIntent(BackupCenterIntent.CancelUpload)
            viewModel.onIntent(BackupCenterIntent.RetryUpload)
            assertEquals(BackupUploadStatus.RUNNING, viewModel.uiState.value.upload.status)
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertEquals(BackupUploadStatus.RUNNING, state.upload.status)
            assertEquals(50L, state.upload.bytesSent)
            assertEquals(100L, state.upload.totalBytes)
            assertEquals(2, fixture.gateway.backupCount)

            secondGate.complete(Unit)
            advanceUntilIdle()
            state = viewModel.uiState.value
            assertEquals(BackupUploadStatus.SUCCEEDED, state.upload.status)
            assertEquals(2, fixture.gateway.getBackupsCount)
        }

    // endregion

    // region Restore

    @Test
    fun `restore requires confirmation streams progress and blocks conflicting actions`() =
        runTest(dispatcher) {
            val target = version()
            val fixture = Fixture(configuredSettings(), listOf(target))
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(BackupCenterIntent.RequestRestore("missing.zip"))
            assertNull(viewModel.uiState.value.dialog)

            viewModel.onIntent(BackupCenterIntent.RequestRestore(target.name))
            val dialog = viewModel.uiState.value.dialog
            assertTrue(dialog is BackupCenterDialog.ConfirmRestore)
            assertEquals(
                target.name,
                (dialog as BackupCenterDialog.ConfirmRestore).version.name,
            )
            assertEquals(0, fixture.gateway.restoreCount)

            val gate = CompletableDeferred<Unit>()
            var progress: ((WebDavRestoreProgress) -> Unit)? = null
            fixture.gateway.restoreImpl = { name, onProgress ->
                assertEquals(target.name, name)
                progress = onProgress
                gate.await()
            }

            viewModel.onIntent(BackupCenterIntent.ConfirmRestore)
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertNull(state.dialog)
            assertEquals(BackupRestoreStatus.RUNNING, state.restore.status)
            assertEquals(target.name, state.restore.backupName)
            assertTrue(state.restore.isRunning)
            assertTrue(state.isBusy)
            assertEquals(1, fixture.gateway.restoreCount)

            val beforeBackups = fixture.gateway.getBackupsCount
            viewModel.onIntent(BackupCenterIntent.UploadNow)
            viewModel.onIntent(BackupCenterIntent.RequestDelete(target.name))
            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.Refresh)
            viewModel.onIntent(BackupCenterIntent.ConfirmRestore)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(0, fixture.gateway.backupCount)
            assertEquals(0, fixture.gateway.deleteCount)
            assertEquals(1, fixture.gateway.restoreCount)
            assertEquals(beforeBackups, fixture.gateway.getBackupsCount)
            assertNull(state.dialog)
            assertNull(state.deletingName)
            assertNull(state.configDraft)

            assertNotNull(progress)
            val reporter = progress!!
            reporter(
                WebDavRestoreProgress(
                    stage = WebDavRestoreStage.Downloading,
                    bytesReceived = 512L,
                    totalBytes = 2048L,
                )
            )
            state = viewModel.uiState.value
            assertEquals(WebDavRestoreStage.Downloading, state.restore.stage)
            assertEquals(512L, state.restore.bytesReceived)
            assertEquals(2048L, state.restore.totalBytes)
            assertEquals(
                25,
                backupProgressPercent(state.restore.bytesReceived, state.restore.totalBytes),
            )

            reporter(
                WebDavRestoreProgress(
                    stage = WebDavRestoreStage.Restoring,
                    bytesReceived = 2048L,
                    totalBytes = 2048L,
                )
            )
            state = viewModel.uiState.value
            assertEquals(WebDavRestoreStage.Restoring, state.restore.stage)

            gate.complete(Unit)
            advanceUntilIdle()
            state = viewModel.uiState.value
            assertEquals(BackupRestoreStatus.SUCCEEDED, state.restore.status)
            assertNull(state.restore.stage)
            assertNull(state.restore.errorMessage)
            assertFalse(state.isBusy)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_restore_success_message)
                )
            )

            viewModel.onIntent(BackupCenterIntent.DismissRestoreResult)
            assertEquals(BackupRestoreStatus.IDLE, viewModel.uiState.value.restore.status)
        }

    @Test
    fun `restore failure keeps the error and retry restores the same version`() =
        runTest(dispatcher) {
            val target = version()
            val fixture = Fixture(configuredSettings(), listOf(target))
            val viewModel = fixture.viewModel
            advanceUntilIdle()

            var calls = 0
            fixture.gateway.restoreImpl = { _, _ ->
                calls++
                if (calls == 1) throw IllegalStateException("bad archive")
            }

            viewModel.onIntent(BackupCenterIntent.RequestRestore(target.name))
            viewModel.onIntent(BackupCenterIntent.ConfirmRestore)
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertEquals(BackupRestoreStatus.FAILED, state.restore.status)
            assertEquals("bad archive", state.restore.errorMessage)
            assertEquals(target.name, state.restore.backupName)
            assertFalse(state.isBusy)
            assertEquals(1, fixture.gateway.restoreCount)

            viewModel.onIntent(BackupCenterIntent.RetryRestore)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(BackupRestoreStatus.SUCCEEDED, state.restore.status)
            assertNull(state.restore.errorMessage)
            assertEquals(2, fixture.gateway.restoreCount)

            viewModel.onIntent(BackupCenterIntent.DismissRestoreResult)
            assertEquals(BackupRestoreStatus.IDLE, viewModel.uiState.value.restore.status)
        }

    // endregion

    // region Delete

    @Test
    fun `delete requires confirmation blocks other actions and reassigns latest`() =
        runTest(dispatcher) {
            val newest = version(name = "backup2026-12-18-Pixel.zip")
            val older = version(
                name = "backup2026-12-17-Pixel.zip",
                time = 1_700_000_000_000L,
            )
            val fixture = Fixture(configuredSettings(), listOf(newest, older))
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(BackupCenterIntent.RequestDelete("missing.zip"))
            assertNull(viewModel.uiState.value.dialog)

            viewModel.onIntent(BackupCenterIntent.RequestDelete(newest.name))
            assertTrue(viewModel.uiState.value.dialog is BackupCenterDialog.ConfirmDelete)
            viewModel.onIntent(BackupCenterIntent.DismissDialog)
            assertNull(viewModel.uiState.value.dialog)
            assertEquals(0, fixture.gateway.deleteCount)

            val gate = CompletableDeferred<Unit>()
            fixture.gateway.deleteImpl = { name ->
                assertEquals(newest.name, name)
                gate.await()
                true
            }

            viewModel.onIntent(BackupCenterIntent.RequestDelete(newest.name))
            viewModel.onIntent(BackupCenterIntent.ConfirmDelete)
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertNull(state.dialog)
            assertEquals(newest.name, state.deletingName)
            assertTrue(state.isBusy)
            assertEquals(listOf(newest.name, older.name), state.versions.map { it.name })
            assertEquals(1, fixture.gateway.deleteCount)

            val beforeBackups = fixture.gateway.getBackupsCount
            viewModel.onIntent(BackupCenterIntent.UploadNow)
            viewModel.onIntent(BackupCenterIntent.RequestDelete(older.name))
            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.Refresh)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(0, fixture.gateway.backupCount)
            assertEquals(1, fixture.gateway.deleteCount)
            assertEquals(beforeBackups, fixture.gateway.getBackupsCount)
            assertNull(state.dialog)
            assertNull(state.configDraft)

            gate.complete(Unit)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertNull(state.deletingName)
            assertFalse(state.isBusy)
            assertEquals(listOf(older.name), state.versions.map { it.name })
            assertTrue(state.versions.single().isLatest)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_delete_success_message)
                )
            )

            // A failed delete keeps the list untouched and reports the failure.
            fixture.gateway.deleteImpl = { false }
            viewModel.onIntent(BackupCenterIntent.RequestDelete(older.name))
            viewModel.onIntent(BackupCenterIntent.ConfirmDelete)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertNull(state.deletingName)
            assertFalse(state.isBusy)
            assertEquals(listOf(older.name), state.versions.map { it.name })
            assertEquals(2, fixture.gateway.deleteCount)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_delete_failed_message)
                )
            )
        }

    // endregion

    // region Config and retention

    @Test
    fun `editing config saves normalized values and can test the connection`() =
        runTest(dispatcher) {
            val initial = configuredSettings(limit = 5)
            val fixture = Fixture(
                initial,
                listOf(version(name = "backup2026-12-18-Pixel.zip")),
            )
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            var draft = viewModel.uiState.value.configDraft
            assertNotNull(draft)
            assertEquals(initial.webDavUrl, draft!!.url)
            assertFalse(draft.passwordVisible)
            assertEquals(initial.webDavPassword, draft.password)

            viewModel.onIntent(
                BackupCenterIntent.EditConfig(
                    BackupConfigField.URL,
                    "  dav.new.example.com/root/ ",
                )
            )
            viewModel.onIntent(
                BackupCenterIntent.EditConfig(BackupConfigField.DIRECTORY, " /backups/ ")
            )
            viewModel.onIntent(
                BackupCenterIntent.EditConfig(BackupConfigField.DEVICE_NAME, "  Tablet  ")
            )
            viewModel.onIntent(
                BackupCenterIntent.EditConfig(BackupConfigField.ACCOUNT, "  bob  ")
            )
            viewModel.onIntent(
                BackupCenterIntent.EditConfig(BackupConfigField.PASSWORD, " p@ss word ")
            )
            viewModel.onIntent(BackupCenterIntent.TogglePasswordVisibility)

            draft = viewModel.uiState.value.configDraft!!
            assertTrue(draft.passwordVisible)
            assertEquals("  dav.new.example.com/root/ ", draft.url)
            assertEquals(" p@ss word ", draft.password)

            val newBackups = listOf(version(name = "backup2026-12-18-Tablet.zip", device = "Tablet"))
            fixture.gateway.backups = newBackups.toMutableList()
            viewModel.onIntent(BackupCenterIntent.SaveConfig(testAfterSave = false))
            advanceUntilIdle()

            var state = viewModel.uiState.value
            val saved = fixture.settings.currentSettings
            assertEquals("https://dav.new.example.com/root/", saved.webDavUrl)
            assertEquals("backups", saved.webDavDir)
            assertEquals("Tablet", saved.webDavDeviceName)
            assertEquals("bob", saved.webDavAccount)
            assertEquals(" p@ss word ", saved.webDavPassword)
            assertEquals(5, saved.webDavVersionLimit)
            assertNull(state.configDraft)
            assertFalse(state.savingConfig)
            assertFalse(state.isBusy)
            assertEquals(5, state.settings.webDavVersionLimit)
            assertEquals("https://dav.new.example.com/root/", state.settings.webDavUrl)
            assertEquals(2, fixture.gateway.getBackupsCount)
            assertEquals(listOf("backup2026-12-18-Tablet.zip"), state.versions.map { it.name })
            assertEquals(WebDavConnectionState.Ready, state.connection)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_config_saved_message)
                )
            )

            // Save & test failure keeps the draft closed and surfaces the real reason.
            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.EditConfig(BackupConfigField.ACCOUNT, "wrong"))
            fixture.gateway.testResult = Result.failure(IllegalStateException("401 Unauthorized"))
            fixture.gateway.getBackupsError = IllegalStateException("401 Unauthorized")
            viewModel.onIntent(BackupCenterIntent.SaveConfig(testAfterSave = true))
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertNull(state.configDraft)
            assertEquals(1, fixture.gateway.testConnectionCount)
            val failed = state.connection as? WebDavConnectionState.Failed
            assertNotNull(failed)
            assertEquals("401 Unauthorized", failed!!.message)
            assertEquals("401 Unauthorized", state.versionsError)
            assertFalse(state.isBusy)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(
                        R.string.backup_center_connection_failed_message,
                        "401 Unauthorized",
                    )
                )
            )

            // Explicit test success reloads versions and marks the connection ready again.
            fixture.gateway.testResult = Result.success(Unit)
            fixture.gateway.getBackupsError = null
            fixture.gateway.backups = newBackups.toMutableList()
            viewModel.onIntent(BackupCenterIntent.TestConnection)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(2, fixture.gateway.testConnectionCount)
            assertEquals(WebDavConnectionState.Ready, state.connection)
            assertNull(state.versionsError)
            assertEquals(listOf("backup2026-12-18-Tablet.zip"), state.versions.map { it.name })
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_connection_ok_message)
                )
            )
        }

    @Test
    fun `config save failure keeps the draft open and clears the saving flag`() =
        runTest(dispatcher) {
            val initial = configuredSettings()
            val fixture = Fixture(initial, listOf(version()))
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()
            fixture.settings.failUpdates = true

            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.EditConfig(BackupConfigField.URL, "dav.other.test"))
            viewModel.onIntent(BackupCenterIntent.SaveConfig(testAfterSave = false))
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertNotNull(state.configDraft)
            assertEquals("dav.other.test", state.configDraft!!.url)
            assertFalse(state.savingConfig)
            assertFalse(state.isBusy)
            assertEquals(initial, fixture.settings.currentSettings)
            assertEquals(0, fixture.settings.successfulUpdates)
            assertEquals(1, fixture.gateway.getBackupsCount)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(R.string.backup_center_config_save_failed_message)
                )
            )

            // A draft without a server address or credentials is never persisted.
            val attemptsBefore = fixture.settings.updateCount
            viewModel.onIntent(BackupCenterIntent.EditConfig(BackupConfigField.URL, "   "))
            viewModel.onIntent(BackupCenterIntent.EditConfig(BackupConfigField.ACCOUNT, "  "))
            viewModel.onIntent(BackupCenterIntent.EditConfig(BackupConfigField.PASSWORD, ""))
            viewModel.onIntent(BackupCenterIntent.SaveConfig(testAfterSave = false))
            advanceUntilIdle()
            assertEquals(attemptsBefore, fixture.settings.updateCount)
            assertEquals(0, fixture.settings.successfulUpdates)
            assertNotNull(viewModel.uiState.value.configDraft)

            viewModel.onIntent(BackupCenterIntent.DismissConfig)
            assertNull(viewModel.uiState.value.configDraft)
        }

    @Test
    fun `version limit persists and ignores edits while an upload is running`() =
        runTest(dispatcher) {
            val fixture = Fixture(configuredSettings(limit = 0), listOf(version()))
            val viewModel = fixture.viewModel
            val effects = recordEffects(viewModel)
            advanceUntilIdle()

            viewModel.onIntent(BackupCenterIntent.SetVersionLimit(5))
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertEquals(5, state.settings.webDavVersionLimit)
            assertEquals(5, fixture.settings.currentSettings.webDavVersionLimit)
            assertEquals(1, fixture.settings.successfulUpdates)

            // Selecting the same limit again is a no-op.
            viewModel.onIntent(BackupCenterIntent.SetVersionLimit(5))
            advanceUntilIdle()
            assertEquals(1, fixture.settings.successfulUpdates)

            // Negative values are rejected without touching settings.
            viewModel.onIntent(BackupCenterIntent.SetVersionLimit(-3))
            advanceUntilIdle()
            assertEquals(5, viewModel.uiState.value.settings.webDavVersionLimit)
            assertEquals(1, fixture.settings.successfulUpdates)

            val gate = CompletableDeferred<Unit>()
            fixture.gateway.backupImpl = { gate.await() }
            viewModel.onIntent(BackupCenterIntent.UploadNow)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isBusy)

            viewModel.onIntent(BackupCenterIntent.SetVersionLimit(3))
            viewModel.onIntent(BackupCenterIntent.OpenConfig)
            viewModel.onIntent(BackupCenterIntent.CancelUpload)
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertEquals(5, state.settings.webDavVersionLimit)
            assertEquals(5, fixture.settings.currentSettings.webDavVersionLimit)
            assertEquals(1, fixture.settings.successfulUpdates)
            assertNull(state.configDraft)
            assertEquals(BackupUploadStatus.CANCELLED, state.upload.status)
            assertTrue(
                effects.contains(
                    BackupCenterEffect.ShowMessage(
                        R.string.backup_center_policy_updated,
                        "5",
                    )
                )
            )
        }

    @Test
    fun `retention save failure restores the previous limit`() = runTest(dispatcher) {
        val fixture = Fixture(configuredSettings(limit = 3), listOf(version()))
        val viewModel = fixture.viewModel
        val effects = recordEffects(viewModel)
        advanceUntilIdle()
        fixture.settings.failUpdates = true

        viewModel.onIntent(BackupCenterIntent.SetVersionLimit(10))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.settings.webDavVersionLimit)
        assertEquals(3, fixture.settings.currentSettings.webDavVersionLimit)
        assertTrue(
            effects.contains(
                BackupCenterEffect.ShowMessage(R.string.backup_center_policy_save_failed)
            )
        )
    }

    // endregion

    private fun TestScope.recordEffects(viewModel: BackupCenterViewModel): List<BackupCenterEffect> {
        val effects = mutableListOf<BackupCenterEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect { effects += it }
        }
        return effects
    }

    private class Fixture(
        initialSettings: BackupSettings,
        initialBackups: List<WebDavBackup> = emptyList(),
    ) {
        val gateway = FakeWebDavGateway().apply { backups = initialBackups.toMutableList() }
        val settings = FakeBackupSettingsGateway(initialSettings)
        val viewModel = BackupCenterViewModel(
            settingsGateway = settings,
            webDavBackupUseCase = WebDavBackupUseCase(gateway),
        )
    }

    private class FakeBackupSettingsGateway(initial: BackupSettings) : BackupSettingsGateway {
        private val state = MutableStateFlow(initial)
        override val settings: Flow<BackupSettings> = state

        override var currentSettings: BackupSettings = initial
            private set

        var successfulUpdates = 0
        var updateCount = 0
        var failUpdates = false

        override suspend fun update(transform: (BackupSettings) -> BackupSettings) {
            updateCount++
            if (failUpdates) throw IllegalStateException("preferences unavailable")
            val updated = transform(currentSettings)
            currentSettings = updated
            state.value = updated
            successfulUpdates++
        }
    }

    private class FakeWebDavGateway : WebDavBackupGateway {
        override val isJianGuoYun: Boolean = false

        val connectionFlow = MutableStateFlow<WebDavConnectionState>(WebDavConnectionState.Idle)
        override val connectionState: Flow<WebDavConnectionState> = connectionFlow

        var backups: MutableList<WebDavBackup> = mutableListOf()
        var syncConfigCount = 0
        var getBackupsCount = 0
        var testConnectionCount = 0
        var backupCount = 0
        var restoreCount = 0
        var deleteCount = 0
        var lastDeletedName: String? = null
        var testResult: Result<Unit> = Result.success(Unit)
        var getBackupsError: Throwable? = null
        var backupImpl: suspend (onProgress: (WebDavBackupProgress) -> Unit) -> Unit = { }
        var restoreImpl: suspend (name: String, onProgress: (WebDavRestoreProgress) -> Unit) -> Unit =
            { _, _ -> }
        var deleteImpl: suspend (name: String) -> Boolean = { true }

        override suspend fun syncConfig() {
            syncConfigCount++
        }

        override suspend fun test(): Boolean = true

        override suspend fun testConnection(): Result<Unit> {
            testConnectionCount++
            return testResult
        }

        override suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit) {
            backupCount++
            backupImpl(onProgress)
        }

        override suspend fun getBackupNames(): List<String> = backups.map { it.name }

        override suspend fun getLatestBackup(): WebDavBackup? = backups.firstOrNull()

        override suspend fun getBackups(): List<WebDavBackup> {
            getBackupsCount++
            getBackupsError?.let { throw it }
            return backups.toList()
        }

        override suspend fun restore(name: String) {
            restoreCount++
        }

        override suspend fun restoreWithProgress(
            name: String,
            onProgress: (WebDavRestoreProgress) -> Unit,
        ) {
            restoreCount++
            restoreImpl(name, onProgress)
        }

        override suspend fun deleteBackup(name: String): Boolean {
            deleteCount++
            lastDeletedName = name
            return deleteImpl(name)
        }
    }
}
