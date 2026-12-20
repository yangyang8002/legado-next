package io.legado.app.feature.watch

import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.gateway.WebDavBackupGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.model.settings.BackupSettings
import io.legado.app.domain.usecase.WebDavBackupUseCase
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchUploadViewModelTest {

    @Test
    fun initialLoadShowsReadyConnectionLastBackupAndVersionCount() = scenario { vm, gateway, _, _ ->
        val state = vm.uiState.value
        assertTrue(state.configured)
        assertEquals(WebDavConnectionState.Ready, state.connection)
        assertEquals(2, state.versionCount)
        assertEquals(NOW - 120_000L, state.lastBackupAt)
        assertEquals(1, gateway.testCalls)
        assertEquals(1, gateway.getBackupsCalls)
        assertEquals(WatchUploadStatus.Idle, state.upload)
        assertNull(state.notice)
        assertFalse(state.editingConfig)
    }

    @Test
    fun unconfiguredSettingsSkipNetworkAndOpenConfigInsteadOfUploading() = scenario(
        settings = BackupSettings(),
    ) { vm, gateway, settingsGateway, settle ->
        val initial = vm.uiState.value
        assertFalse(initial.configured)
        assertEquals(WebDavConnectionState.Unconfigured, initial.connection)
        assertNull(initial.lastBackupAt)
        assertNull(initial.versionCount)
        assertEquals(0, gateway.testCalls)
        assertEquals(0, gateway.getBackupsCalls)

        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        val opened = vm.uiState.value
        assertTrue(opened.editingConfig)
        assertEquals(WatchUploadStatus.Idle, opened.upload)
        assertEquals(0, gateway.backupCalls)
        assertEquals("", opened.configDraft.url)
        assertEquals("", settingsGateway.currentSettings.webDavAccount)
    }

    @Test
    fun configuredFlagRequiresAccountAndPasswordButNotUrl() {
        scenario(
            settings = BackupSettings(webDavAccount = "account", webDavPassword = ""),
        ) { vm, gateway, _, _ ->
            assertFalse(vm.uiState.value.configured)
            assertEquals(WebDavConnectionState.Unconfigured, vm.uiState.value.connection)
            assertEquals(0, gateway.testCalls)
        }
        scenario(
            settings = BackupSettings(webDavUrl = "", webDavAccount = "account", webDavPassword = "pw"),
        ) { vm, gateway, _, _ ->
            assertTrue(vm.uiState.value.configured)
            assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
            assertEquals(1, gateway.testCalls)
        }
    }

    @Test
    fun connectionFailureShowsMessageAndRetryRecovers() = scenario { vm, gateway, _, settle ->
        assertTrue(vm.uiState.value.configured)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)

        gateway.testResult = Result.failure(IOException("TLS handshake failed"))
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        val failed = vm.uiState.value
        assertEquals(WebDavConnectionState.Failed("TLS handshake failed"), failed.connection)
        assertNull(failed.versionCount)
        assertNull(failed.lastBackupAt)
        assertEquals(2, gateway.testCalls)
        assertEquals(1, gateway.getBackupsCalls)

        // 无 message 的异常保留 null，由 UI 显示本地化兜底文案；失败详情不伪造成功。
        gateway.testResult = Result.failure(RuntimeException())
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        assertEquals(WebDavConnectionState.Failed(null), vm.uiState.value.connection)
        assertEquals(3, gateway.testCalls)
        assertEquals(1, gateway.getBackupsCalls)

        gateway.testResult = Result.success(Unit)
        gateway.backups = listOf(WebDavBackup("backup2026-12-18.zip", NOW - 60_000L))
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        val recovered = vm.uiState.value
        assertEquals(WebDavConnectionState.Ready, recovered.connection)
        assertEquals(1, recovered.versionCount)
        assertEquals(NOW - 60_000L, recovered.lastBackupAt)
        assertEquals(4, gateway.testCalls)
        assertEquals(2, gateway.getBackupsCalls)
    }

    @Test
    fun versionListFailureKeepsConnectionReadyAndStillAllowsUpload() = scenario { vm, gateway, _, settle ->
        gateway.backupsFailure = IOException("PROPFIND failed")
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        val listFailed = vm.uiState.value
        assertEquals(WebDavConnectionState.Ready, listFailed.connection)
        assertTrue(listFailed.configured)
        assertNull(listFailed.versionCount)
        assertNull(listFailed.lastBackupAt)
        assertEquals(2, gateway.testCalls)
        assertEquals(2, gateway.getBackupsCalls)

        // 版本列表只是可选增强信息；即使列表失败，上传本身仍可正常完成。
        gateway.backupsFailure = null
        gateway.backupBehavior = null
        gateway.backups = listOf(WebDavBackup("backup.zip", NOW - 10_000L))
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        val success = vm.uiState.value.upload as WatchUploadStatus.Success
        assertEquals(1, success.versionCount)
        assertEquals(NOW - 10_000L, vm.uiState.value.lastBackupAt)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertEquals(1, gateway.backupCalls)
    }

    @Test
    fun backupPublishesRealStageAndByteProgressAndIgnoresDuplicateTaps() = scenario { vm, gateway, _, settle ->
        val gate = CompletableDeferred<Unit>()
        gateway.backupBehavior = { emit ->
            emit(WebDavBackupProgress(WebDavBackupStage.COMPRESSING))
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 25L, 100L, attempt = 1, maxAttempts = 3))
            gate.await()
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 100L, 100L, attempt = 1, maxAttempts = 3))
            emit(WebDavBackupProgress(WebDavBackupStage.VERIFYING, 100L, 100L, attempt = 1, maxAttempts = 3))
        }

        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        val uploading = vm.uiState.value.upload as WatchUploadStatus.Uploading
        assertEquals(WebDavBackupStage.UPLOADING, uploading.stage)
        assertEquals(25L, uploading.bytesSent)
        assertEquals(100L, uploading.totalBytes)
        assertEquals(0.25f, uploading.fraction!!, 0.0001f)
        assertEquals(25, uploading.percent)
        assertTrue(vm.uiState.value.uploading)
        assertEquals(1, gateway.backupCalls)

        // 防重复点击：上传中再次 BackupNow/RetryUpload 不会开第二个上传 Job。
        vm.onIntent(WatchUploadIntent.BackupNow)
        vm.onIntent(WatchUploadIntent.RetryUpload)
        vm.onIntent(WatchUploadIntent.Refresh)
        vm.onIntent(WatchUploadIntent.OpenConfig)
        settle()
        assertEquals(1, gateway.backupCalls)
        assertEquals(1, gateway.testCalls)
        assertFalse(vm.uiState.value.editingConfig)
        assertTrue(vm.uiState.value.uploading)

        gateway.backups = listOf(
            WebDavBackup("backup2026-12-18-Watch.zip", NOW - 5_000L),
            WebDavBackup("backup2026-12-17.zip", NOW - 86_400_000L),
        )
        gate.complete(Unit)
        settle()
        val success = vm.uiState.value.upload as WatchUploadStatus.Success
        assertEquals(NOW, success.finishedAt)
        assertEquals(2, success.versionCount)
        assertEquals(2, vm.uiState.value.versionCount)
        assertEquals(NOW - 5_000L, vm.uiState.value.lastBackupAt)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertFalse(vm.uiState.value.uploading)
        assertNull(vm.uiState.value.notice)
        assertEquals(1, gateway.backupCalls)
        assertEquals(2, gateway.getBackupsCalls)
    }

    @Test
    fun retryAfterFailureStartsFreshUploadAndKeepsLocalizedError() = scenario { vm, gateway, _, settle ->
        var attempt = 0
        gateway.backupBehavior = { emit ->
            attempt++
            if (attempt == 1) throw IllegalStateException("server said 507")
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 100L, 100L, attempt = 2, maxAttempts = 3))
        }
        gateway.backups = listOf(WebDavBackup("backup2026-12-18.zip", NOW - 1_000L))

        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        val failed = vm.uiState.value.upload as WatchUploadStatus.Failed
        assertEquals("server said 507", failed.message)
        assertFalse(vm.uiState.value.uploading)
        assertEquals(1, gateway.backupCalls)
        // 失败不刷新版本列表，也不伪装成连接失败；连接测试结果保持就绪。
        assertEquals(1, gateway.getBackupsCalls)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)

        vm.onIntent(WatchUploadIntent.RetryUpload)
        settle()
        val success = vm.uiState.value.upload as WatchUploadStatus.Success
        assertEquals(NOW, success.finishedAt)
        assertEquals(1, success.versionCount)
        assertEquals(NOW - 1_000L, vm.uiState.value.lastBackupAt)
        assertEquals(2, gateway.backupCalls)
        assertEquals(2, gateway.getBackupsCalls)
    }

    @Test
    fun failureWithoutMessageKeepsNullForUiFallbackAndDismissReturnsHome() = scenario { vm, gateway, _, settle ->
        gateway.backupBehavior = { throw RuntimeException() }
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertEquals(WatchUploadStatus.Failed(null), vm.uiState.value.upload)
        assertTrue(vm.uiState.value.configured)

        vm.onIntent(WatchUploadIntent.DismissResult)
        settle()
        assertEquals(WatchUploadStatus.Idle, vm.uiState.value.upload)
        assertNull(vm.uiState.value.notice)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertFalse(vm.uiState.value.editingConfig)
    }

    @Test
    fun cancelStopsJobShowsCancelledNoticeAndDoesNotReportFailure() = scenario { vm, gateway, _, settle ->
        gateway.backupBehavior = { emit ->
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 10L, 100L))
            awaitCancellation()
        }
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertTrue(vm.uiState.value.uploading)
        assertEquals(1, gateway.backupCalls)

        vm.onIntent(WatchUploadIntent.CancelUpload)
        settle()
        val cancelled = vm.uiState.value
        assertEquals(WatchUploadStatus.Idle, cancelled.upload)
        assertEquals(WatchUploadNotice.UploadCancelled, cancelled.notice)
        assertFalse(cancelled.uploading)
        assertEquals(WebDavConnectionState.Ready, cancelled.connection)
        assertEquals(1, gateway.backupCalls)

        // 取消后可以重新上传；再次点击 CancelUpload 在非上传态是 no-op。
        gateway.backupBehavior = null
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertTrue(vm.uiState.value.upload is WatchUploadStatus.Success)
        assertNull(vm.uiState.value.notice)
        assertEquals(2, gateway.backupCalls)

        vm.onIntent(WatchUploadIntent.CancelUpload)
        settle()
        assertTrue(vm.uiState.value.upload is WatchUploadStatus.Success)
        assertNull(vm.uiState.value.notice)
    }

    @Test
    fun lateSuccessFromBackendThatIgnoresCancellationCannotOverrideCancelledState() = scenario { vm, gateway, _, settle ->
        val gate = CompletableDeferred<Unit>()
        gateway.backupBehavior = { emit ->
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 10L, 100L))
            // 模拟忽略取消的底层实现：取消后仍尝试返回成功，并回调 100%。
            withContext(NonCancellable) { gate.await() }
            emit(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 100L, 100L))
        }
        gateway.backups = listOf(WebDavBackup("backup2026-12-18.zip", NOW - 1_000L))

        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertTrue(vm.uiState.value.uploading)
        vm.onIntent(WatchUploadIntent.CancelUpload)
        settle()
        assertEquals(WatchUploadStatus.Idle, vm.uiState.value.upload)
        assertEquals(WatchUploadNotice.UploadCancelled, vm.uiState.value.notice)

        gate.complete(Unit)
        settle()
        // 晚到的成功/进度被上传序号拦截：仍是取消后的首页，不会变成 Success/Failed。
        assertEquals(WatchUploadStatus.Idle, vm.uiState.value.upload)
        assertEquals(WatchUploadNotice.UploadCancelled, vm.uiState.value.notice)
        assertFalse(vm.uiState.value.uploading)
        assertEquals(1, gateway.backupCalls)
        assertEquals(1, gateway.getBackupsCalls)
    }

    @Test
    fun dismissResultAndRefreshAreIgnoredWhileSuccessIsShowing() = scenario { vm, gateway, _, settle ->
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertTrue(vm.uiState.value.upload is WatchUploadStatus.Success)
        assertEquals(1, gateway.testCalls)
        assertEquals(2, gateway.getBackupsCalls)

        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        assertTrue(vm.uiState.value.upload is WatchUploadStatus.Success)
        assertEquals(1, gateway.testCalls)
        assertEquals(2, gateway.getBackupsCalls)

        vm.onIntent(WatchUploadIntent.DismissResult)
        settle()
        assertEquals(WatchUploadStatus.Idle, vm.uiState.value.upload)
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertEquals(2, gateway.testCalls)
        assertEquals(3, gateway.getBackupsCalls)
    }

    @Test
    fun saveConfigValidatesBeforePersistingAndPreservesUnrelatedSettings() = scenario(
        settings = BackupSettings(),
    ) { vm, gateway, settingsGateway, settle ->
        vm.onIntent(WatchUploadIntent.OpenConfig)
        settle()
        assertTrue(vm.uiState.value.editingConfig)

        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        assertEquals(WatchConfigError.AccountRequired, vm.uiState.value.configError)
        assertEquals(0, settingsGateway.updateCalls)
        assertTrue(vm.uiState.value.editingConfig)

        vm.onIntent(WatchUploadIntent.UpdateAccount("  reader@example.com  "))
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        assertEquals(WatchConfigError.PasswordRequired, vm.uiState.value.configError)
        assertEquals(0, settingsGateway.updateCalls)

        vm.onIntent(WatchUploadIntent.UpdatePassword("app password"))
        vm.onIntent(WatchUploadIntent.UpdateUrl("dav.example.com"))
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        assertEquals(WatchConfigError.InvalidUrl, vm.uiState.value.configError)
        assertEquals(0, settingsGateway.updateCalls)

        vm.onIntent(WatchUploadIntent.UpdateUrl("  https://dav.example.com/dav/  "))
        vm.onIntent(WatchUploadIntent.UpdateDeviceName("  Watch  "))
        // 校验失败期间不应误改草稿里的其他值；修改字段会清掉上一次错误。
        assertNull(vm.uiState.value.configError)
        gateway.backups = listOf(WebDavBackup("backup2026-12-18.zip", NOW - 1_000L))

        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        val saved = settingsGateway.currentSettings
        assertEquals(1, settingsGateway.updateCalls)
        assertEquals("https://dav.example.com/dav/", saved.webDavUrl)
        assertEquals("reader@example.com", saved.webDavAccount)
        assertEquals("app password", saved.webDavPassword)
        assertEquals("Watch", saved.webDavDeviceName)
        assertEquals("legado", saved.webDavDir)
        assertTrue(saved.syncBookProgress)

        val state = vm.uiState.value
        assertFalse(state.editingConfig)
        assertFalse(state.configSaving)
        assertNull(state.configError)
        assertTrue(state.configured)
        assertEquals(WebDavConnectionState.Ready, state.connection)
        assertEquals(1, state.versionCount)
        assertEquals(NOW - 1_000L, state.lastBackupAt)
        assertEquals(1, gateway.testCalls)
        assertEquals(1, gateway.getBackupsCalls)
        assertEquals(0, gateway.backupCalls)

        // 留空 URL 表示使用默认坚果云，允许保存。
        vm.onIntent(WatchUploadIntent.OpenConfig)
        vm.onIntent(WatchUploadIntent.UpdateUrl(""))
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        assertEquals(2, settingsGateway.updateCalls)
        assertEquals("", settingsGateway.currentSettings.webDavUrl)
        assertTrue(vm.uiState.value.configured)
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertEquals(2, gateway.testCalls)
    }

    @Test
    fun saveConfigFailureKeepsEditorOpenAndSurfacesMessage() = scenario(
        settings = BackupSettings(),
    ) { vm, gateway, settingsGateway, settle ->
        settingsGateway.updateFailure = IllegalStateException("disk full")
        vm.onIntent(WatchUploadIntent.OpenConfig)
        vm.onIntent(WatchUploadIntent.UpdateAccount("account"))
        vm.onIntent(WatchUploadIntent.UpdatePassword("pw"))
        vm.onIntent(WatchUploadIntent.UpdateUrl("https://dav.example.com"))
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        val failed = vm.uiState.value
        assertTrue(failed.editingConfig)
        assertFalse(failed.configSaving)
        assertEquals(WatchConfigError.SaveFailed("disk full"), failed.configError)
        assertFalse(failed.configured)
        assertEquals(1, settingsGateway.updateCalls)
        assertEquals(0, gateway.testCalls)

        settingsGateway.updateFailure = null
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        val recovered = vm.uiState.value
        assertFalse(recovered.editingConfig)
        assertFalse(recovered.configSaving)
        assertNull(recovered.configError)
        assertTrue(recovered.configured)
        assertEquals(WebDavConnectionState.Ready, recovered.connection)
        assertEquals(2, settingsGateway.updateCalls)
        assertEquals(1, gateway.testCalls)
    }

    @Test
    fun settingsEmissionDoesNotOverwriteDraftWhileEditing() = scenario { vm, gateway, settingsGateway, settle ->
        vm.onIntent(WatchUploadIntent.OpenConfig)
        settle()
        vm.onIntent(WatchUploadIntent.UpdateUrl("https://edited.example.com/dav/"))
        assertTrue(vm.uiState.value.editingConfig)

        settingsGateway.replace(
            CONFIGURED.copy(
                webDavUrl = "https://other.example.com/dav/",
                webDavDeviceName = "Other",
            )
        )
        settle()
        val editing = vm.uiState.value
        assertTrue(editing.editingConfig)
        assertEquals("https://edited.example.com/dav/", editing.configDraft.url)
        assertEquals("Watch", editing.configDraft.deviceName)

        vm.onIntent(WatchUploadIntent.CloseConfig)
        settle()
        val closed = vm.uiState.value
        assertFalse(closed.editingConfig)
        assertEquals("https://other.example.com/dav/", closed.configDraft.url)
        assertEquals("Other", closed.configDraft.deviceName)
        assertTrue(closed.configured)
        assertEquals(WebDavConnectionState.Ready, closed.connection)
        assertEquals(1, gateway.testCalls)
    }

    @Test
    fun externalUnconfiguredSettingsClearSnapshotAndConnection() = scenario { vm, gateway, settingsGateway, settle ->
        assertTrue(vm.uiState.value.versionCount != null)
        assertNotNull(vm.uiState.value.lastBackupAt)

        settingsGateway.replace(BackupSettings())
        settle()
        val cleared = vm.uiState.value
        assertFalse(cleared.configured)
        assertEquals(WebDavConnectionState.Unconfigured, cleared.connection)
        assertNull(cleared.versionCount)
        assertNull(cleared.lastBackupAt)
        assertEquals(WatchUploadStatus.Idle, cleared.upload)

        settingsGateway.replace(CONFIGURED)
        settle()
        val reconfigured = vm.uiState.value
        assertTrue(reconfigured.configured)
        assertEquals(WebDavConnectionState.Idle, reconfigured.connection)
        assertEquals(1, gateway.testCalls)

        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        assertEquals(WebDavConnectionState.Ready, vm.uiState.value.connection)
        assertEquals(2, gateway.testCalls)
    }

    @Test
    fun duplicateSaveAndCloseWhileSavingAreIgnored() = scenario(
        settings = BackupSettings(),
    ) { vm, gateway, settingsGateway, settle ->
        val updateGate = CompletableDeferred<Unit>()
        settingsGateway.updateGate = updateGate
        vm.onIntent(WatchUploadIntent.OpenConfig)
        vm.onIntent(WatchUploadIntent.UpdateAccount("account"))
        vm.onIntent(WatchUploadIntent.UpdatePassword("pw"))
        vm.onIntent(WatchUploadIntent.UpdateUrl("https://dav.example.com"))
        vm.onIntent(WatchUploadIntent.SaveConfig)
        settle()
        assertTrue(vm.uiState.value.configSaving)
        assertTrue(vm.uiState.value.editingConfig)

        vm.onIntent(WatchUploadIntent.SaveConfig)
        vm.onIntent(WatchUploadIntent.CloseConfig)
        vm.onIntent(WatchUploadIntent.OpenConfig)
        vm.onIntent(WatchUploadIntent.BackupNow)
        settle()
        assertEquals(1, settingsGateway.updateCalls)
        assertEquals(0, gateway.backupCalls)
        assertTrue(vm.uiState.value.configSaving)
        assertTrue(vm.uiState.value.editingConfig)

        updateGate.complete(Unit)
        settle()
        val done = vm.uiState.value
        assertFalse(done.configSaving)
        assertFalse(done.editingConfig)
        assertEquals(1, settingsGateway.updateCalls)
        assertEquals(1, gateway.testCalls)
        assertEquals(WebDavConnectionState.Ready, done.connection)
    }

    @Test
    fun singleConfigTapOpensConfigAfterDebounceAndOtherIntentCancelsIt() = scenario { vm, _, _, settle ->
        vm.onIntent(WatchUploadIntent.TapConfig)
        assertFalse("单击先进入短防抖，不立刻打开配置", vm.uiState.value.editingConfig)
        settle()
        assertTrue("防抖后仍执行原「打开配置」", vm.uiState.value.editingConfig)
        vm.onIntent(WatchUploadIntent.CloseConfig)
        settle()
        assertFalse(vm.uiState.value.editingConfig)

        vm.onIntent(WatchUploadIntent.TapConfig)
        vm.onIntent(WatchUploadIntent.Refresh)
        settle()
        assertFalse("其他操作会取消尚未执行的配置点击", vm.uiState.value.editingConfig)
    }

    @Test
    fun fiveRapidConfigTapsRequestFullAppWithoutOpeningConfig() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gateway = FakeWebDavGateway()
            val vm = WatchUploadViewModel(
                backupSettingsGateway = FakeBackupSettingsGateway(CONFIGURED),
                webDavBackupUseCase = WebDavBackupUseCase(gateway),
                now = { NOW },
            )
            advanceUntilIdle()
            val effects = mutableListOf<WatchUploadEffect>()
            val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.effects.collect { effects += it }
            }

            repeat(4) {
                vm.onIntent(WatchUploadIntent.TapConfig)
            }
            assertFalse(vm.uiState.value.editingConfig)
            assertTrue(effects.isEmpty())

            vm.onIntent(WatchUploadIntent.TapConfig)
            advanceUntilIdle()
            assertFalse("达到隐藏阈值时不应同时打开配置", vm.uiState.value.editingConfig)
            assertEquals(listOf(WatchUploadEffect.OpenFullApp), effects)
            collector.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun scenario(
        settings: BackupSettings = CONFIGURED,
        block: (WatchUploadViewModel, FakeWebDavGateway, FakeBackupSettingsGateway, () -> Unit) -> Unit,
    ) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val gateway = FakeWebDavGateway().apply {
                backups = listOf(
                    WebDavBackup("backup2026-12-18-Watch.zip", NOW - 120_000L),
                    WebDavBackup("backup2026-12-17.zip", NOW - 86_400_000L),
                )
            }
            val settingsGateway = FakeBackupSettingsGateway(settings)
            val vm = WatchUploadViewModel(
                backupSettingsGateway = settingsGateway,
                webDavBackupUseCase = WebDavBackupUseCase(gateway),
                now = { NOW },
            )
            advanceUntilIdle()
            block(vm, gateway, settingsGateway) { advanceUntilIdle() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeBackupSettingsGateway(initial: BackupSettings) : BackupSettingsGateway {
        private val state = MutableStateFlow(initial)
        var updateCalls = 0
        var updateFailure: Throwable? = null
        var updateGate: CompletableDeferred<Unit>? = null

        override val currentSettings: BackupSettings
            get() = state.value

        override val settings: Flow<BackupSettings>
            get() = state

        override suspend fun update(transform: (BackupSettings) -> BackupSettings) {
            updateCalls++
            updateGate?.await()
            updateFailure?.let { throw it }
            state.value = transform(state.value)
        }

        fun replace(settings: BackupSettings) {
            state.value = settings
        }
    }

    private class FakeWebDavGateway : WebDavBackupGateway {
        override val isJianGuoYun: Boolean = false

        private val connectionStates = MutableStateFlow<WebDavConnectionState>(WebDavConnectionState.Idle)
        override val connectionState: Flow<WebDavConnectionState> = connectionStates

        var testCalls = 0
        var backupCalls = 0
        var getBackupsCalls = 0
        var testResult: Result<Unit> = Result.success(Unit)
        var backups: List<WebDavBackup> = emptyList()
        var backupsFailure: Throwable? = null

        /**
         * 自定义上传流程；参数是真实上传进度回调。为 null 时默认发一条 50% 进度并成功返回。
         */
        var backupBehavior: (suspend ((WebDavBackupProgress) -> Unit) -> Unit)? = null

        override suspend fun syncConfig() = Unit

        override suspend fun test(): Boolean {
            syncConfig()
            return testConnection().isSuccess
        }

        override suspend fun testConnection(): Result<Unit> {
            testCalls++
            testResult.onSuccess {
                connectionStates.value = WebDavConnectionState.Ready
            }.onFailure {
                connectionStates.value = WebDavConnectionState.Failed(it.localizedMessage)
            }
            return testResult
        }

        override suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit) {
            backupCalls++
            val behavior = backupBehavior
            if (behavior != null) {
                behavior(onProgress)
            } else {
                onProgress(WebDavBackupProgress(WebDavBackupStage.UPLOADING, 50L, 100L))
            }
        }

        override suspend fun getBackupNames(): List<String> = backups.map { it.name }

        override suspend fun getLatestBackup(): WebDavBackup? = backups.firstOrNull()

        override suspend fun getBackups(): List<WebDavBackup> {
            getBackupsCalls++
            backupsFailure?.let { throw it }
            return backups
        }

        override suspend fun restore(name: String) = Unit

        override suspend fun restoreWithProgress(
            name: String,
            onProgress: (WebDavRestoreProgress) -> Unit,
        ) = Unit

        override suspend fun deleteBackup(name: String): Boolean = true
    }

    private companion object {
        const val NOW = 1_700_000_000_000L

        val CONFIGURED = BackupSettings(
            webDavUrl = "https://dav.example.com/dav/",
            webDavAccount = "reader@example.com",
            webDavPassword = "app-password",
            webDavDeviceName = "Watch",
        )
    }
}
