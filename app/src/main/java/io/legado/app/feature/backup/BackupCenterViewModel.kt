package io.legado.app.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.R
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavProgressEmissionGate
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.usecase.WebDavBackupUseCase
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State owner for the backup center. Network work is delegated to [WebDavBackupUseCase]; settings
 * and the retention limit are persisted through [BackupSettingsGateway]. Every state write goes
 * through [MutableStateFlow.update] so progress callbacks from I/O threads and Main-thread
 * outcomes are merged atomically.
 */
class BackupCenterViewModel(
    private val settingsGateway: BackupSettingsGateway,
    private val webDavBackupUseCase: WebDavBackupUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BackupCenterUiState(settings = settingsGateway.currentSettings)
    )
    val uiState = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<BackupCenterEffect>(extraBufferCapacity = 16)
    val effects = _effects.asSharedFlow()

    private var uploadJob: Job? = null
    private var versionsJob: Job? = null

    /**
     * Monotonic tokens let a cancelled upload/restore ignore late progress callbacks and never
     * overwrite a newer operation. Written on Main, read from progress callbacks on I/O threads.
     */
    @Volatile
    private var uploadGeneration = 0L

    @Volatile
    private var restoreGeneration = 0L

    /** Only touched on Main (viewModelScope), so a plain counter is sufficient. */
    private var versionsGeneration = 0L

    init {
        viewModelScope.launch {
            webDavBackupUseCase.connectionState.collect { connection ->
                _uiState.update { state ->
                    val resolved = if (!state.isConfigured && connection is WebDavConnectionState.Idle) {
                        WebDavConnectionState.Unconfigured
                    } else {
                        connection
                    }
                    state.copy(connection = resolved)
                }
            }
        }
        viewModelScope.launch {
            settingsGateway.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        if (isBackupCenterConfigured(settingsGateway.currentSettings)) {
            refreshVersions()
        } else {
            _uiState.update {
                it.copy(versionsLoaded = true, connection = WebDavConnectionState.Unconfigured)
            }
        }
    }

    fun onIntent(intent: BackupCenterIntent) {
        when (intent) {
            BackupCenterIntent.Refresh -> {
                if (!_uiState.value.isBusy) refreshVersions()
            }
            BackupCenterIntent.TestConnection -> testConnection()
            BackupCenterIntent.OpenConfig -> openConfig()
            BackupCenterIntent.DismissConfig -> dismissConfig()
            is BackupCenterIntent.EditConfig -> editConfig(intent.field, intent.value)
            BackupCenterIntent.TogglePasswordVisibility -> togglePasswordVisibility()
            is BackupCenterIntent.SaveConfig -> saveConfig(intent.testAfterSave)
            BackupCenterIntent.UploadNow, BackupCenterIntent.RetryUpload -> startUpload()
            BackupCenterIntent.CancelUpload -> cancelUpload()
            BackupCenterIntent.DismissUploadResult -> dismissUploadResult()
            is BackupCenterIntent.RequestRestore -> requestRestore(intent.name)
            BackupCenterIntent.ConfirmRestore -> confirmRestore()
            BackupCenterIntent.RetryRestore -> retryRestore()
            BackupCenterIntent.DismissRestoreResult -> dismissRestoreResult()
            is BackupCenterIntent.RequestDelete -> requestDelete(intent.name)
            BackupCenterIntent.ConfirmDelete -> confirmDelete()
            BackupCenterIntent.DismissDialog -> _uiState.update { it.copy(dialog = null) }
            is BackupCenterIntent.SetVersionLimit -> setVersionLimit(intent.limit)
        }
    }

    // region Cloud versions

    /**
     * Loads the cloud version list. [force] cancels an in-flight reload (used after uploads and
     * connection tests); [updateConnection] is false for those callers because they already
     * reduced the authoritative connection outcome themselves.
     */
    private fun refreshVersions(force: Boolean = false, updateConnection: Boolean = true) {
        val state = _uiState.value
        if (!state.isConfigured) {
            _uiState.update {
                it.copy(
                    versions = persistentListOf(),
                    versionsLoaded = true,
                    versionsLoading = false,
                    versionsError = null,
                )
            }
            return
        }
        if (state.upload.isRunning || state.restore.isRunning ||
            state.deletingName != null || state.savingConfig
        ) {
            return
        }
        if (!force && versionsJob?.isActive == true) return
        if (force) versionsJob?.cancel()

        val generation = ++versionsGeneration
        _uiState.update { it.copy(versionsLoading = true, versionsError = null) }
        versionsJob = viewModelScope.launch {
            try {
                val backups = webDavBackupUseCase.getBackups()
                if (versionsGeneration != generation) return@launch
                _uiState.update { current ->
                    current.copy(
                        versions = backups.toBackupVersionUi(),
                        versionsLoaded = true,
                        versionsError = null,
                        connection = if (updateConnection) {
                            WebDavConnectionState.Ready
                        } else {
                            current.connection
                        },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (versionsGeneration == generation) {
                    val message = error.displayMessage()
                    _uiState.update { current ->
                        current.copy(
                            versionsLoaded = true,
                            versionsError = message,
                            connection = if (updateConnection) {
                                WebDavConnectionState.Failed(message)
                            } else {
                                current.connection
                            },
                        )
                    }
                }
            } finally {
                if (versionsGeneration == generation) {
                    _uiState.update { it.copy(versionsLoading = false) }
                }
            }
        }
    }

    // endregion

    // region Connection test

    private fun testConnection() {
        val state = _uiState.value
        if (!state.isConfigured) {
            emitMessage(R.string.backup_center_config_required_message)
            return
        }
        if (state.isBusy) return
        viewModelScope.launch { runConnectionTest() }
    }

    private suspend fun runConnectionTest() {
        _uiState.update { it.copy(checkingConnection = true) }
        val result = try {
            webDavBackupUseCase.testConnection()
        } catch (error: CancellationException) {
            _uiState.update { it.copy(checkingConnection = false) }
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }
        result.fold(
            onSuccess = {
                _uiState.update {
                    it.copy(
                        checkingConnection = false,
                        connection = WebDavConnectionState.Ready,
                    )
                }
                emitMessage(R.string.backup_center_connection_ok_message)
            },
            onFailure = { error ->
                val message = error.displayMessage()
                _uiState.update {
                    it.copy(
                        checkingConnection = false,
                        connection = WebDavConnectionState.Failed(message),
                    )
                }
                emitMessage(R.string.backup_center_connection_failed_message, message)
            },
        )
        // A successful test should reveal the versions of the tested server. A failed test still
        // refreshes so a stale/cleared list is replaced with an explicit error state.
        refreshVersions(force = true, updateConnection = false)
    }

    // endregion

    // region Upload

    private fun startUpload() {
        val state = _uiState.value
        if (!state.isConfigured) {
            emitMessage(R.string.backup_center_config_required_message)
            return
        }
        if (state.isBusy) return

        val generation = ++uploadGeneration
        val progressGate = WebDavProgressEmissionGate()
        _uiState.update {
            it.copy(
                upload = BackupUploadUi(status = BackupUploadStatus.RUNNING),
                dialog = null,
            )
        }
        uploadJob = viewModelScope.launch {
            try {
                webDavBackupUseCase.backup { progress ->
                    if (uploadGeneration != generation) return@backup
                    if (!progressGate.shouldEmit(
                            stage = progress.stage,
                            attempt = progress.attempt,
                            processed = progress.bytesSent,
                            total = progress.totalBytes,
                        )
                    ) return@backup
                    _uiState.update { current ->
                        if (!current.upload.isRunning) {
                            current
                        } else {
                            current.copy(upload = current.upload.withProgress(progress))
                        }
                    }
                }
                if (uploadGeneration != generation) return@launch
                _uiState.update { current ->
                    current.copy(
                        upload = current.upload.copy(
                            status = BackupUploadStatus.SUCCEEDED,
                            stage = null,
                            errorMessage = null,
                        ),
                        connection = WebDavConnectionState.Ready,
                    )
                }
                emitMessage(R.string.backup_center_upload_success_message)
                // The new file (and any retention cleanup) must show up in the list below.
                refreshVersions(force = true, updateConnection = false)
            } catch (error: CancellationException) {
                // cancelUpload() already moved the state; only handle cancellation that did not
                // come from an explicit cancel (for example an internal timeout).
                if (uploadGeneration == generation) {
                    _uiState.update { current ->
                        if (current.upload.isRunning) {
                            current.copy(
                                upload = current.upload.copy(
                                    status = BackupUploadStatus.CANCELLED,
                                    stage = null,
                                    errorMessage = null,
                                )
                            )
                        } else {
                            current
                        }
                    }
                }
                throw error
            } catch (error: Throwable) {
                if (uploadGeneration == generation) {
                    _uiState.update { current ->
                        current.copy(
                            upload = current.upload.copy(
                                status = BackupUploadStatus.FAILED,
                                errorMessage = error.displayMessage(),
                            )
                        )
                    }
                }
            }
        }
    }

    private fun cancelUpload() {
        if (!_uiState.value.upload.isRunning) return
        uploadGeneration++
        val job = uploadJob
        uploadJob = null
        job?.cancel()
        _uiState.update { current ->
            if (!current.upload.isRunning) {
                current
            } else {
                current.copy(
                    upload = current.upload.copy(
                        status = BackupUploadStatus.CANCELLED,
                        stage = null,
                        errorMessage = null,
                    )
                )
            }
        }
        emitMessage(R.string.backup_center_upload_cancelled_message)
    }

    private fun dismissUploadResult() {
        if (_uiState.value.upload.isRunning) return
        _uiState.update { it.copy(upload = BackupUploadUi()) }
    }

    private fun BackupUploadUi.withProgress(progress: WebDavBackupProgress): BackupUploadUi =
        copy(
            stage = progress.stage,
            bytesSent = progress.bytesSent,
            totalBytes = progress.totalBytes,
            attempt = progress.attempt,
            maxAttempts = progress.maxAttempts,
        )

    // endregion

    // region Restore

    private fun requestRestore(name: String) {
        val state = _uiState.value
        if (state.isBusy) return
        val version = state.versions.firstOrNull { it.name == name } ?: return
        _uiState.update { it.copy(dialog = BackupCenterDialog.ConfirmRestore(version)) }
    }

    private fun confirmRestore() {
        val state = _uiState.value
        val dialog = state.dialog as? BackupCenterDialog.ConfirmRestore ?: return
        if (state.isBusy) return
        startRestore(dialog.version)
    }

    private fun retryRestore() {
        val state = _uiState.value
        if (state.restore.status != BackupRestoreStatus.FAILED || state.isBusy) return
        val name = state.restore.backupName
        val version = state.versions.firstOrNull { it.name == name }
            ?: BackupVersionUi(name = name)
        startRestore(version)
    }

    private fun startRestore(version: BackupVersionUi) {
        val generation = ++restoreGeneration
        val progressGate = WebDavProgressEmissionGate()
        _uiState.update {
            it.copy(
                restore = BackupRestoreUi(
                    status = BackupRestoreStatus.RUNNING,
                    backupName = version.name,
                ),
                dialog = null,
            )
        }
        viewModelScope.launch {
            try {
                webDavBackupUseCase.restoreWithProgress(version.name) { progress ->
                    if (restoreGeneration != generation) return@restoreWithProgress
                    if (!progressGate.shouldEmit(
                            stage = progress.stage,
                            attempt = 1,
                            processed = progress.bytesReceived,
                            total = progress.totalBytes,
                        )
                    ) return@restoreWithProgress
                    _uiState.update { current ->
                        if (!current.restore.isRunning) {
                            current
                        } else {
                            current.copy(restore = current.restore.withProgress(progress))
                        }
                    }
                }
                if (restoreGeneration != generation) return@launch
                _uiState.update { current ->
                    current.copy(
                        restore = current.restore.copy(
                            status = BackupRestoreStatus.SUCCEEDED,
                            stage = null,
                            errorMessage = null,
                        ),
                        connection = WebDavConnectionState.Ready,
                    )
                }
                emitMessage(R.string.backup_center_restore_success_message)
            } catch (error: CancellationException) {
                if (restoreGeneration == generation) {
                    _uiState.update { current ->
                        if (current.restore.isRunning) {
                            current.copy(restore = BackupRestoreUi())
                        } else {
                            current
                        }
                    }
                }
                throw error
            } catch (error: Throwable) {
                if (restoreGeneration == generation) {
                    _uiState.update { current ->
                        current.copy(
                            restore = current.restore.copy(
                                status = BackupRestoreStatus.FAILED,
                                errorMessage = error.displayMessage(),
                            )
                        )
                    }
                }
            }
        }
    }

    private fun dismissRestoreResult() {
        if (_uiState.value.restore.isRunning) return
        _uiState.update { it.copy(restore = BackupRestoreUi()) }
    }

    private fun BackupRestoreUi.withProgress(progress: WebDavRestoreProgress): BackupRestoreUi =
        copy(
            stage = progress.stage,
            bytesReceived = progress.bytesReceived,
            totalBytes = progress.totalBytes,
        )

    // endregion

    // region Delete

    private fun requestDelete(name: String) {
        val state = _uiState.value
        if (state.isBusy) return
        val version = state.versions.firstOrNull { it.name == name } ?: return
        _uiState.update { it.copy(dialog = BackupCenterDialog.ConfirmDelete(version)) }
    }

    private fun confirmDelete() {
        val state = _uiState.value
        val dialog = state.dialog as? BackupCenterDialog.ConfirmDelete ?: return
        if (state.isBusy) return
        val name = dialog.version.name
        _uiState.update { it.copy(dialog = null, deletingName = name) }
        viewModelScope.launch {
            val deleted = try {
                webDavBackupUseCase.deleteBackup(name)
            } catch (error: CancellationException) {
                _uiState.update { current ->
                    if (current.deletingName == name) current.copy(deletingName = null) else current
                }
                throw error
            } catch (error: Throwable) {
                false
            }
            _uiState.update { current ->
                if (current.deletingName != name) {
                    current
                } else if (deleted) {
                    val remaining = current.versions
                        .filterNot { it.name == name }
                        .mapIndexed { index, item -> item.copy(isLatest = index == 0) }
                        .toImmutableList()
                    current.copy(deletingName = null, versions = remaining)
                } else {
                    current.copy(deletingName = null)
                }
            }
            if (deleted) {
                emitMessage(R.string.backup_center_delete_success_message)
            } else {
                emitMessage(R.string.backup_center_delete_failed_message)
            }
        }
    }

    // endregion

    // region WebDAV config

    private fun openConfig() {
        val state = _uiState.value
        if (state.isBusy || state.configDraft != null) return
        _uiState.update { it.copy(configDraft = it.settings.toConfigDraft()) }
    }

    private fun dismissConfig() {
        if (_uiState.value.savingConfig) return
        _uiState.update { it.copy(configDraft = null) }
    }

    private fun editConfig(field: BackupConfigField, value: String) {
        _uiState.update { state ->
            val draft = state.configDraft ?: return@update state
            if (state.savingConfig) return@update state
            val updated = when (field) {
                BackupConfigField.URL -> draft.copy(url = value)
                BackupConfigField.DIRECTORY -> draft.copy(directory = value)
                BackupConfigField.DEVICE_NAME -> draft.copy(deviceName = value)
                BackupConfigField.ACCOUNT -> draft.copy(account = value)
                BackupConfigField.PASSWORD -> draft.copy(password = value)
            }
            state.copy(configDraft = updated)
        }
    }

    private fun togglePasswordVisibility() {
        _uiState.update { state ->
            val draft = state.configDraft ?: return@update state
            if (state.savingConfig) return@update state
            state.copy(configDraft = draft.copy(passwordVisible = !draft.passwordVisible))
        }
    }

    private fun saveConfig(testAfterSave: Boolean) {
        val state = _uiState.value
        val draft = state.configDraft ?: return
        if (!draft.canSave || state.isBusy) return
        val normalized = draft.normalized()
        _uiState.update { it.copy(savingConfig = true) }

        viewModelScope.launch {
            val saved = try {
                settingsGateway.update { current ->
                    current.copy(
                        webDavUrl = normalized.url,
                        webDavDir = normalized.directory,
                        webDavDeviceName = normalized.deviceName,
                        webDavAccount = normalized.account,
                        webDavPassword = normalized.password,
                    )
                }
                true
            } catch (error: CancellationException) {
                _uiState.update { it.copy(savingConfig = false) }
                throw error
            } catch (error: Throwable) {
                false
            }
            if (!saved) {
                _uiState.update { it.copy(savingConfig = false) }
                emitMessage(R.string.backup_center_config_save_failed_message)
                return@launch
            }
            // Apply the normalized values immediately so the hero card does not wait for the
            // settings Flow emission. The version list belongs to the old server and is cleared.
            _uiState.update {
                it.copy(
                    savingConfig = false,
                    configDraft = null,
                    settings = it.settings.copy(
                        webDavUrl = normalized.url,
                        webDavDir = normalized.directory,
                        webDavDeviceName = normalized.deviceName,
                        webDavAccount = normalized.account,
                        webDavPassword = normalized.password,
                    ),
                    versions = persistentListOf(),
                    versionsLoaded = false,
                    versionsError = null,
                )
            }
            emitMessage(R.string.backup_center_config_saved_message)

            if (testAfterSave) {
                runConnectionTest()
            } else {
                try {
                    webDavBackupUseCase.refreshConfig()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // The connection-state Flow reports sync failures; the user can test again.
                }
                if (isBackupCenterConfigured(_uiState.value.settings)) {
                    refreshVersions(force = true)
                }
            }
        }
    }

    // endregion

    // region Version retention

    private fun setVersionLimit(limit: Int) {
        if (limit < 0) return
        val state = _uiState.value
        if (state.isBusy || state.settings.webDavVersionLimit == limit) return
        val previousLimit = state.settings.webDavVersionLimit
        _uiState.update { it.copy(settings = it.settings.copy(webDavVersionLimit = limit)) }
        viewModelScope.launch {
            val saved = try {
                settingsGateway.update { it.copy(webDavVersionLimit = limit) }
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                false
            }
            if (saved) {
                if (limit == 0) {
                    emitMessage(R.string.backup_center_policy_updated_unlimited)
                } else {
                    emitMessage(R.string.backup_center_policy_updated, limit.toString())
                }
            } else {
                _uiState.update { current ->
                    current.copy(
                        settings = current.settings.copy(webDavVersionLimit = previousLimit)
                    )
                }
                emitMessage(R.string.backup_center_policy_save_failed)
            }
        }
    }

    // endregion

    private fun emitMessage(messageRes: Int, argument: String? = null) {
        _effects.tryEmit(BackupCenterEffect.ShowMessage(messageRes, argument))
    }

    private fun Throwable.displayMessage(): String =
        localizedMessage?.takeIf { it.isNotBlank() } ?: javaClass.simpleName.ifBlank { "Error" }
}
