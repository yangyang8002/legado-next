package io.legado.app.feature.watch

import androidx.compose.runtime.Stable
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.settings.BackupSettings

/**
 * 手表端可编辑的 WebDAV 配置草稿。
 *
 * 目录（webDavDir）沿用手机端已有设置，手表端不暴露，避免在 192dp 屏幕上堆叠过多字段。
 */
@Stable
data class WatchConfigDraft(
    val url: String = "",
    val account: String = "",
    val password: String = "",
    val deviceName: String = "",
)

/** 配置表单的本地校验/保存失败原因；展示文案由 Screen 按资源映射。 */
@Stable
sealed interface WatchConfigError {
    data object AccountRequired : WatchConfigError
    data object PasswordRequired : WatchConfigError
    data object InvalidUrl : WatchConfigError
    data class SaveFailed(val message: String?) : WatchConfigError
}

/** 上传状态机：Idle → Uploading → Success / Failed；取消回到 Idle 并带一条 notice。 */
@Stable
sealed interface WatchUploadStatus {
    data object Idle : WatchUploadStatus

    data class Uploading(
        val stage: WebDavBackupStage,
        val bytesSent: Long = 0L,
        val totalBytes: Long = 0L,
        val attempt: Int = 1,
        val maxAttempts: Int = 3,
    ) : WatchUploadStatus {
        /** 真实上传比例；尚无真实字节总数时为 null（不确定进度）。 */
        val fraction: Float? get() = uploadFraction(bytesSent, totalBytes)
        val percent: Int? get() = uploadPercent(bytesSent, totalBytes)
    }

    data class Success(
        val finishedAt: Long,
        val versionCount: Int? = null,
    ) : WatchUploadStatus

    data class Failed(val message: String?) : WatchUploadStatus
}

enum class WatchUploadNotice {
    UploadCancelled,
}

/**
 * 手表上传界面唯一状态。
 *
 * - [connection] 由本 ViewModel 调用 `WebDavBackupUseCase.testConnection()` 驱动，
 *   不直接收集 Gateway flow，避免初始 Idle 覆盖首屏检查状态。
 * - [lastBackupAt] / [versionCount] 来自云端版本列表（`getBackups()`，最新在前）；
 *   获取失败时保持 null，不影响连接就绪与上传。
 */
@Stable
data class WatchUploadUiState(
    val configured: Boolean = false,
    val connection: WebDavConnectionState = WebDavConnectionState.Idle,
    val lastBackupAt: Long? = null,
    val versionCount: Int? = null,
    val upload: WatchUploadStatus = WatchUploadStatus.Idle,
    val notice: WatchUploadNotice? = null,
    val editingConfig: Boolean = false,
    val configDraft: WatchConfigDraft = WatchConfigDraft(),
    val configSaving: Boolean = false,
    val configError: WatchConfigError? = null,
) {
    val uploading: Boolean get() = upload is WatchUploadStatus.Uploading
}

sealed interface WatchUploadIntent {
    /** 重新检查配置、连接与云端版本（上传进行中/编辑配置时忽略）。 */
    data object Refresh : WatchUploadIntent

    /** 主操作：上传到 WebDAV。上传中重复调用会被忽略；未配置时打开配置页。 */
    data object BackupNow : WatchUploadIntent

    /** 上传失败后的重试；等价于在失败态重新开始 [BackupNow]。 */
    data object RetryUpload : WatchUploadIntent

    /** 取消当前上传 Job，回到首页并显示“已取消上传”。 */
    data object CancelUpload : WatchUploadIntent

    /** 离开成功/失败结果面板，回到首页。 */
    data object DismissResult : WatchUploadIntent

    /** 打开表内 WebDAV 配置编辑。 */
    data object OpenConfig : WatchUploadIntent

    /**
     * 点击「配置」按钮（未配置时为「立即上传」）。短按在短暂防抖后打开配置；约 2.5 秒内
     * 连续 5 次则触发隐藏入口 [WatchUploadEffect.OpenFullApp]，进入完整 Legado 主页。
     */
    data object TapConfig : WatchUploadIntent

    /** 放弃编辑并返回首页。 */
    data object CloseConfig : WatchUploadIntent

    data class UpdateUrl(val value: String) : WatchUploadIntent
    data class UpdateAccount(val value: String) : WatchUploadIntent
    data class UpdatePassword(val value: String) : WatchUploadIntent
    data class UpdateDeviceName(val value: String) : WatchUploadIntent

    /** 校验并保存配置（保留其他设置），成功后关闭编辑并重新测试连接。 */
    data object SaveConfig : WatchUploadIntent
}

sealed interface WatchUploadEffect {
    /** 保存/关闭配置后收起输入法（由 Screen 的 LocalFocusManager 执行）。 */
    data object HideKeyboard : WatchUploadEffect

    /** 连续点击「配置」达到阈值：宿主启动完整 Legado 主页。 */
    data object OpenFullApp : WatchUploadEffect
}

fun BackupSettings.toWatchConfigDraft(): WatchConfigDraft = WatchConfigDraft(
    url = webDavUrl,
    account = webDavAccount,
    password = webDavPassword,
    deviceName = webDavDeviceName,
)

/**
 * 与 `AppWebDav.isConfigured` 保持一致：账号非空且密码非空即视为已配置；
 * 服务器地址留空时由 WebDAV 层回退到默认坚果云地址。
 */
fun BackupSettings.hasWatchWebDavConfig(): Boolean =
    webDavAccount.trim().isNotEmpty() && webDavPassword.isNotEmpty()

/**
 * 手表内配置校验：URL 可留空（走默认坚果云），非空时必须是带主机名的 http(s) 地址；
 * 账号必填（去空白），密码原样必填（不 trim，密码中的空格可能有效）。
 */
fun validateWatchConfig(draft: WatchConfigDraft): WatchConfigError? {
    val url = draft.url.trim()
    if (url.isNotEmpty() && !isWatchWebDavUrlValid(url)) return WatchConfigError.InvalidUrl
    if (draft.account.trim().isEmpty()) return WatchConfigError.AccountRequired
    if (draft.password.isEmpty()) return WatchConfigError.PasswordRequired
    return null
}

fun isWatchWebDavUrlValid(value: String): Boolean {
    val trimmed = value.trim()
    val scheme = when {
        trimmed.startsWith("https://", ignoreCase = true) -> "https://"
        trimmed.startsWith("http://", ignoreCase = true) -> "http://"
        else -> return false
    }
    val authority = trimmed.substring(scheme.length)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    return authority.isNotBlank() && authority.none { it.isWhitespace() }
}
