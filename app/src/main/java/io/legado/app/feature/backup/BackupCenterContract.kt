package io.legado.app.feature.backup

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreStage
import io.legado.app.domain.model.settings.BackupSettings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** A cloud backup rendered as a list row. All display strings are produced by pure formatters. */
@Stable
data class BackupVersionUi(
    val name: String,
    val displayTime: String = "",
    val displaySize: String = "",
    val deviceName: String? = null,
    val isLegacy: Boolean = false,
    val isLatest: Boolean = false,
)

enum class BackupUploadStatus {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

@Stable
data class BackupUploadUi(
    val status: BackupUploadStatus = BackupUploadStatus.IDLE,
    val stage: WebDavBackupStage? = null,
    val bytesSent: Long = 0L,
    val totalBytes: Long = 0L,
    val attempt: Int = 1,
    val maxAttempts: Int = 3,
    val errorMessage: String? = null,
) {
    val isRunning: Boolean get() = status == BackupUploadStatus.RUNNING
}

enum class BackupRestoreStatus {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
}

@Stable
data class BackupRestoreUi(
    val status: BackupRestoreStatus = BackupRestoreStatus.IDLE,
    val backupName: String = "",
    val stage: WebDavRestoreStage? = null,
    val bytesReceived: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
) {
    val isRunning: Boolean get() = status == BackupRestoreStatus.RUNNING
}

enum class BackupConfigField {
    URL,
    DIRECTORY,
    DEVICE_NAME,
    ACCOUNT,
    PASSWORD,
}

/** Editable copy of the WebDAV settings. Persisted only when the user saves the sheet. */
@Stable
data class BackupConfigDraft(
    val url: String = "",
    val directory: String = "",
    val deviceName: String = "",
    val account: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
) {
    val hasCredentials: Boolean get() = account.isNotBlank() && password.isNotEmpty()

    /**
     * A server address is enough to persist a draft. An empty address is also valid when both
     * credentials are present, because the gateway falls back to the legacy default server.
     */
    val canSave: Boolean get() = url.isNotBlank() || hasCredentials
}

sealed interface BackupCenterDialog {
    @Stable
    data class ConfirmRestore(val version: BackupVersionUi) : BackupCenterDialog

    @Stable
    data class ConfirmDelete(val version: BackupVersionUi) : BackupCenterDialog
}

@Stable
data class BackupCenterUiState(
    val settings: BackupSettings = BackupSettings(),
    val connection: WebDavConnectionState = WebDavConnectionState.Idle,
    val checkingConnection: Boolean = false,
    val savingConfig: Boolean = false,
    val versions: ImmutableList<BackupVersionUi> = persistentListOf(),
    val versionsLoaded: Boolean = false,
    val versionsLoading: Boolean = false,
    val versionsError: String? = null,
    val upload: BackupUploadUi = BackupUploadUi(),
    val restore: BackupRestoreUi = BackupRestoreUi(),
    val configDraft: BackupConfigDraft? = null,
    val dialog: BackupCenterDialog? = null,
    val deletingName: String? = null,
) {
    val isConfigured: Boolean get() = isBackupCenterConfigured(settings)

    val isChecking: Boolean
        get() = checkingConnection || connection is WebDavConnectionState.Checking

    /** Upload, restore, delete, config persistence and connection tests exclude each other. */
    val isBusy: Boolean
        get() = upload.isRunning || restore.isRunning || deletingName != null ||
            savingConfig || isChecking
}

sealed interface BackupCenterIntent {
    data object Refresh : BackupCenterIntent
    data object TestConnection : BackupCenterIntent

    data object OpenConfig : BackupCenterIntent
    data object DismissConfig : BackupCenterIntent
    data class EditConfig(val field: BackupConfigField, val value: String) : BackupCenterIntent
    data object TogglePasswordVisibility : BackupCenterIntent
    data class SaveConfig(val testAfterSave: Boolean = false) : BackupCenterIntent

    data object UploadNow : BackupCenterIntent
    data object CancelUpload : BackupCenterIntent
    data object RetryUpload : BackupCenterIntent
    data object DismissUploadResult : BackupCenterIntent

    data class RequestRestore(val name: String) : BackupCenterIntent
    data object ConfirmRestore : BackupCenterIntent
    data object RetryRestore : BackupCenterIntent
    data object DismissRestoreResult : BackupCenterIntent

    data class RequestDelete(val name: String) : BackupCenterIntent
    data object ConfirmDelete : BackupCenterIntent
    data object DismissDialog : BackupCenterIntent

    data class SetVersionLimit(val limit: Int) : BackupCenterIntent
}

sealed interface BackupCenterEffect {
    /**
     * Best-effort snackbar feedback. State-changing outcomes (upload, restore, delete, list
     * refresh) are also reduced into [BackupCenterUiState], so a lost snackbar never hides
     * success or failure.
     */
    data class ShowMessage(
        @StringRes val messageRes: Int,
        val argument: String? = null,
    ) : BackupCenterEffect
}
