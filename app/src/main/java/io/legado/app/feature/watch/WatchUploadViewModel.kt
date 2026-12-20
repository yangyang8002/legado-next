package io.legado.app.feature.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupPolicy
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavProgressEmissionGate
import io.legado.app.domain.usecase.WebDavBackupUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 手表端 WebDAV 上传状态机。
 *
 * 约定：
 * - 唯一用户入口 [onIntent]；状态只通过 [uiState] 暴露，一次性 UI 动作走 [effects]。
 * - 上传/检查/保存各自持有可取消的 Job，并在回调与结果落盘前用自增序号校验，
 *   保证“取消后晚到的成功/进度”不会覆盖最新状态。
 * - 取消（[WatchUploadIntent.CancelUpload]）与普通失败区分：取消回到 Idle 并给出 notice，
 *   不显示失败、不自动重试；普通失败进入 [WatchUploadStatus.Failed]，可 [WatchUploadIntent.RetryUpload]。
 * - 上传中重复点击 [WatchUploadIntent.BackupNow] 会被忽略；连接检查/保存也各有 busy 守卫。
 */
class WatchUploadViewModel(
    private val backupSettingsGateway: BackupSettingsGateway,
    private val webDavBackupUseCase: WebDavBackupUseCase,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val initialSettings = backupSettingsGateway.currentSettings
    private val initiallyConfigured = initialSettings.hasWatchWebDavConfig()

    private val _uiState = MutableStateFlow(
        WatchUploadUiState(
            configured = initiallyConfigured,
            connection = if (initiallyConfigured) {
                WebDavConnectionState.Idle
            } else {
                WebDavConnectionState.Unconfigured
            },
            configDraft = initialSettings.toWatchConfigDraft(),
        )
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<WatchUploadEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    private var refreshJob: Job? = null
    private var uploadJob: Job? = null
    private var configTapOpenJob: Job? = null
    private val configTapGate = WatchConfigHiddenHomeGate()

    /** 序号在后台进度回调线程读取，用 @Volatile 保证取消后晚到回调立即可见。 */
    @Volatile
    private var refreshSequence = 0L

    @Volatile
    private var uploadSequence = 0L

    init {
        observeSettings()
        refresh()
    }

    fun onIntent(intent: WatchUploadIntent) {
        if (intent != WatchUploadIntent.TapConfig) {
            cancelPendingConfigTap()
        }
        when (intent) {
            WatchUploadIntent.Refresh -> refresh()
            WatchUploadIntent.BackupNow,
            WatchUploadIntent.RetryUpload -> startBackup()
            WatchUploadIntent.CancelUpload -> cancelUpload()
            WatchUploadIntent.DismissResult -> dismissResult()
            WatchUploadIntent.OpenConfig -> openConfig()
            WatchUploadIntent.TapConfig -> onConfigTap()
            WatchUploadIntent.CloseConfig -> closeConfig()
            is WatchUploadIntent.UpdateUrl -> updateDraft { it.copy(url = intent.value) }
            is WatchUploadIntent.UpdateAccount -> updateDraft { it.copy(account = intent.value) }
            is WatchUploadIntent.UpdatePassword -> updateDraft { it.copy(password = intent.value) }
            is WatchUploadIntent.UpdateDeviceName -> updateDraft { it.copy(deviceName = intent.value) }
            WatchUploadIntent.SaveConfig -> saveConfig()
        }
    }

    /**
     * 配置按钮隐藏入口：连击达阈值直接请求完整 App 主页；单击防抖后仍走原打开配置。
     */
    private fun onConfigTap() {
        val state = _uiState.value
        if (state.editingConfig || state.uploading || state.configSaving) return
        val reachedHiddenHome = configTapGate.onTap(now())
        configTapOpenJob?.cancel()
        configTapOpenJob = null
        if (reachedHiddenHome) {
            _effects.tryEmit(WatchUploadEffect.OpenFullApp)
            return
        }
        configTapOpenJob = viewModelScope.launch {
            delay(WatchConfigHiddenHomeGate.SINGLE_TAP_DELAY_MILLIS)
            configTapOpenJob = null
            if (configTapGate.hasPendingTaps()) {
                configTapGate.reset()
                openConfig()
            }
        }
    }

    private fun cancelPendingConfigTap() {
        configTapOpenJob?.cancel()
        configTapOpenJob = null
        configTapGate.reset()
    }

    /**
     * 监听设置流以同步“是否已配置”和草稿（编辑中不覆盖用户输入）。
     * 不在流回调里自动发起网络请求：保存配置路径由 [saveConfig] 显式触发一次检查，
     * 避免设置流初始重放与首屏检查重复请求 WebDAV。
     */
    private fun observeSettings() {
        viewModelScope.launch {
            backupSettingsGateway.settings.collect { settings ->
                val configured = settings.hasWatchWebDavConfig()
                _uiState.update { state ->
                    val connection = when {
                        !configured && !state.uploading -> WebDavConnectionState.Unconfigured
                        configured && state.connection is WebDavConnectionState.Unconfigured ->
                            WebDavConnectionState.Idle
                        else -> state.connection
                    }
                    state.copy(
                        configured = configured,
                        connection = connection,
                        configDraft = if (state.editingConfig) state.configDraft else settings.toWatchConfigDraft(),
                        lastBackupAt = if (configured) state.lastBackupAt else null,
                        versionCount = if (configured) state.versionCount else null,
                    )
                }
            }
        }
    }

    private fun refresh() {
        val state = _uiState.value
        if (state.uploading || state.editingConfig || state.configSaving) return
        if (state.upload !is WatchUploadStatus.Idle) return
        if (refreshJob?.isActive == true) return

        val settings = backupSettingsGateway.currentSettings
        if (!settings.hasWatchWebDavConfig()) {
            refreshSequence++
            refreshJob?.cancel()
            refreshJob = null
            _uiState.update {
                it.copy(
                    configured = false,
                    connection = WebDavConnectionState.Unconfigured,
                    lastBackupAt = null,
                    versionCount = null,
                    notice = null,
                    configDraft = if (it.editingConfig) it.configDraft else settings.toWatchConfigDraft(),
                )
            }
            return
        }

        val token = ++refreshSequence
        _uiState.update {
            it.copy(
                configured = true,
                connection = WebDavConnectionState.Checking,
                lastBackupAt = null,
                versionCount = null,
                notice = null,
            )
        }
        refreshJob = viewModelScope.launch {
            runConnectionCheck(token)
        }
    }

    private suspend fun runConnectionCheck(token: Long) {
        val testResult = try {
            webDavBackupUseCase.testConnection()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (token != refreshSequence) return
        if (testResult.isFailure) {
            val message = testResult.exceptionOrNull()?.localizedMessage?.takeIf { it.isNotBlank() }
            _uiState.update { current ->
                if (token != refreshSequence) {
                    current
                } else {
                    current.copy(
                        connection = WebDavConnectionState.Failed(message),
                        lastBackupAt = null,
                        versionCount = null,
                    )
                }
            }
            return
        }
        // 等云端版本列表也返回后再从 Checking 切到 Ready：
        // 避免“已连接”先出现、但首屏短暂误显示“尚无云端备份”的闪烁。
        val snapshot = loadVersionSnapshot()
        if (token != refreshSequence) return
        _uiState.update { current ->
            if (token != refreshSequence) {
                current
            } else {
                current.copy(
                    connection = WebDavConnectionState.Ready,
                    versionCount = snapshot?.count,
                    lastBackupAt = snapshot?.latestModifiedAt,
                )
            }
        }
    }

    private suspend fun loadVersionSnapshot(): VersionSnapshot? {
        return try {
            val backups = webDavBackupUseCase.getBackups()
            VersionSnapshot(
                count = backups.size,
                latestModifiedAt = backups.maxOfOrNull { backupTimeOf(it) }?.takeIf { it > 0L },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 云端版本数/上次备份时间只是增强信息；列表失败不应把已就绪的连接判成失败。
            null
        }
    }

    private fun backupTimeOf(backup: WebDavBackup): Long =
        backup.lastModify.takeIf { it > 0L }
            ?: WebDavBackupPolicy.parseDateMillis(backup.name)
            ?: 0L

    private fun startBackup() {
        val state = _uiState.value
        if (state.uploading || state.configSaving || state.editingConfig) return
        if (state.upload is WatchUploadStatus.Success) return
        if (uploadJob?.isActive == true) return

        val settings = backupSettingsGateway.currentSettings
        if (!settings.hasWatchWebDavConfig()) {
            _uiState.update {
                it.copy(
                    configured = false,
                    connection = WebDavConnectionState.Unconfigured,
                    upload = WatchUploadStatus.Idle,
                    notice = null,
                    editingConfig = true,
                    configDraft = settings.toWatchConfigDraft(),
                    configError = null,
                )
            }
            return
        }

        // 让仍在进行的旧连接检查失效，避免它在上传期间把状态改回 Checking/Failed。
        refreshSequence++
        refreshJob?.cancel()
        refreshJob = null

        val token = ++uploadSequence
        val progressGate = WebDavProgressEmissionGate()
        _uiState.update {
            it.copy(
                configured = true,
                upload = WatchUploadStatus.Uploading(stage = WebDavBackupStage.PREPARING),
                notice = null,
                editingConfig = false,
                configError = null,
            )
        }
        uploadJob = viewModelScope.launch {
            try {
                webDavBackupUseCase.backup { progress ->
                    if (token != uploadSequence) return@backup
                    if (!progressGate.shouldEmit(
                            stage = progress.stage,
                            attempt = progress.attempt,
                            processed = progress.bytesSent,
                            total = progress.totalBytes,
                        )
                    ) return@backup
                    _uiState.update { current ->
                        if (token != uploadSequence || current.upload !is WatchUploadStatus.Uploading) {
                            current
                        } else {
                            current.copy(
                                upload = WatchUploadStatus.Uploading(
                                    stage = progress.stage,
                                    bytesSent = progress.bytesSent.coerceAtLeast(0L),
                                    totalBytes = progress.totalBytes.coerceAtLeast(0L),
                                    attempt = progress.attempt.coerceAtLeast(1),
                                    maxAttempts = progress.maxAttempts.coerceAtLeast(1),
                                )
                            )
                        }
                    }
                }
                if (token != uploadSequence) return@launch
                val snapshot = loadVersionSnapshot()
                if (token != uploadSequence) return@launch
                val finishedAt = now()
                _uiState.update { current ->
                    if (token != uploadSequence) {
                        current
                    } else {
                        val count = snapshot?.count ?: current.versionCount?.let { it + 1 }
                        current.copy(
                            upload = WatchUploadStatus.Success(
                                finishedAt = finishedAt,
                                versionCount = count,
                            ),
                            connection = WebDavConnectionState.Ready,
                            versionCount = count,
                            lastBackupAt = snapshot?.latestModifiedAt ?: finishedAt,
                            notice = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                // 用户取消：状态已由 cancelUpload() 置回 Idle + notice，这里只结束协程。
                throw e
            } catch (t: Throwable) {
                if (token != uploadSequence) return@launch
                val message = t.localizedMessage?.takeIf { it.isNotBlank() }
                _uiState.update { current ->
                    if (token != uploadSequence) current
                    else current.copy(upload = WatchUploadStatus.Failed(message))
                }
            } finally {
                if (token == uploadSequence) uploadJob = null
            }
        }
    }

    private fun cancelUpload() {
        val state = _uiState.value
        if (state.upload !is WatchUploadStatus.Uploading) return
        // 先让序号失效，再取消协程：即使底层实现忽略取消后仍返回，也不会把状态写成 Success/Failed。
        uploadSequence++
        uploadJob?.cancel()
        uploadJob = null
        _uiState.update {
            it.copy(
                upload = WatchUploadStatus.Idle,
                notice = WatchUploadNotice.UploadCancelled,
            )
        }
    }

    private fun dismissResult() {
        if (_uiState.value.uploading) return
        _uiState.update {
            it.copy(
                upload = WatchUploadStatus.Idle,
                notice = null,
            )
        }
    }

    private fun openConfig() {
        val state = _uiState.value
        if (state.uploading || state.configSaving) return
        val settings = backupSettingsGateway.currentSettings
        _uiState.update {
            it.copy(
                editingConfig = true,
                configDraft = settings.toWatchConfigDraft(),
                configError = null,
                notice = null,
                upload = WatchUploadStatus.Idle,
            )
        }
    }

    private fun closeConfig() {
        val state = _uiState.value
        if (state.configSaving) return
        val settings = backupSettingsGateway.currentSettings
        _uiState.update {
            it.copy(
                editingConfig = false,
                configDraft = settings.toWatchConfigDraft(),
                configError = null,
            )
        }
        _effects.tryEmit(WatchUploadEffect.HideKeyboard)
        if (!settings.hasWatchWebDavConfig()) {
            _uiState.update {
                it.copy(
                    configured = false,
                    connection = WebDavConnectionState.Unconfigured,
                    lastBackupAt = null,
                    versionCount = null,
                )
            }
        } else if (_uiState.value.connection is WebDavConnectionState.Idle) {
            // 之前没有进行中的检查（例如从 Unconfigured 外部切到已配置）时，回到首页立即补一次。
            refresh()
        }
    }

    private fun updateDraft(transform: (WatchConfigDraft) -> WatchConfigDraft) {
        _uiState.update { state ->
            if (!state.editingConfig) {
                state
            } else {
                state.copy(
                    configDraft = transform(state.configDraft),
                    configError = null,
                )
            }
        }
    }

    private fun saveConfig() {
        val state = _uiState.value
        if (!state.editingConfig || state.configSaving || state.uploading) return
        val error = validateWatchConfig(state.configDraft)
        if (error != null) {
            _uiState.update { it.copy(configError = error) }
            return
        }
        val draft = state.configDraft

        // 丢弃旧配置的检查结果，保存成功后重新测试新配置。
        refreshSequence++
        refreshJob?.cancel()
        refreshJob = null

        _uiState.update { it.copy(configSaving = true, configError = null) }
        viewModelScope.launch {
            try {
                backupSettingsGateway.update { current ->
                    current.copy(
                        webDavUrl = draft.url.trim(),
                        webDavAccount = draft.account.trim(),
                        webDavPassword = draft.password,
                        webDavDeviceName = draft.deviceName.trim(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val message = t.localizedMessage?.takeIf { it.isNotBlank() }
                _uiState.update {
                    it.copy(
                        configSaving = false,
                        configError = WatchConfigError.SaveFailed(message),
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    configSaving = false,
                    editingConfig = false,
                    configError = null,
                    configured = true,
                    connection = WebDavConnectionState.Checking,
                    lastBackupAt = null,
                    versionCount = null,
                    upload = WatchUploadStatus.Idle,
                    notice = null,
                    configDraft = draft,
                )
            }
            _effects.tryEmit(WatchUploadEffect.HideKeyboard)

            val token = ++refreshSequence
            refreshJob = viewModelScope.launch {
                runConnectionCheck(token)
            }
        }
    }

    private data class VersionSnapshot(
        val count: Int,
        val latestModifiedAt: Long?,
    )

    companion object {
        fun factory(
            backupSettingsGateway: BackupSettingsGateway,
            webDavBackupUseCase: WebDavBackupUseCase,
            now: () -> Long = System::currentTimeMillis,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(WatchUploadViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return WatchUploadViewModel(backupSettingsGateway, webDavBackupUseCase, now) as T
            }
        }
    }
}
