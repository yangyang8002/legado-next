# Legado Next：备份中心与手表上传契约

本文是本次 `Legado Next` 垂直切片的实现契约。目标是在 MD3 备份源码分支上补上：

1. 可观察、可取消、可重试的 WebDAV 上传（含真实字节进度）；
2. 以 RFC 4918 标准请求与明确的 HTTP 错误分类提升通用 WebDAV 兼容性；
3. 云端备份版本列表与可选保留策略；
4. **不改变备份压缩包格式**，旧版 `backup*.zip` 与 `backup.zip` 持续可列、可还原；
5. 手机/平板上的 Material 3 Expressive「备份中心」；
6. 圆屏 / 方屏两种形态的独立手表上传界面。

## 兼容性不变量

- `Backup` 生成的 zip 仍只包含现有的 JSON、`config.xml`、主题配置与可选 `bubblePackages/`；不新增必需条目。
- 新版本仍能识别 `backup.zip`、`backupYYYY-MM-DD.zip`、`backupYYYY-MM-DD-<device>.zip` 等既有命名。
- 恢复继续走 `Restore.restoreUnzipped`，并保留旧 `bubblePackages.zip` 兼容分支。
- 新增的版本保留策略默认**不删除**（`webDavVersionLimit = 0`）；只有用户显式设置正整数后才清理超出数量的旧 `backup*.zip`，且不会删除刚上传的那一份。
- 不修改旧版备份里的字段语义；新增设置只写入本地偏好，不要求旧版读取。

## 领域模型（`domain/model`）

```kotlin
data class WebDavBackup(
    val name: String,
    val lastModify: Long,
    val size: Long = 0L,
    val deviceName: String? = null,
    val isLegacy: Boolean = false,
)

enum class WebDavBackupStage {
    PREPARING, COMPRESSING, UPLOADING, RETRYING, VERIFYING, FINALIZING,
}

data class WebDavBackupProgress(
    val stage: WebDavBackupStage,
    val bytesSent: Long = 0L,
    val totalBytes: Long = 0L,
    val attempt: Int = 1,
    val maxAttempts: Int = 3,
)

sealed interface WebDavConnectionState {
    data object Idle : WebDavConnectionState
    data object Unconfigured : WebDavConnectionState
    data object Checking : WebDavConnectionState
    data object Ready : WebDavConnectionState
    data class Failed(val message: String?) : WebDavConnectionState
}

sealed interface WebDavRestoreStage {
    data object Downloading : WebDavRestoreStage
    data object Restoring : WebDavRestoreStage
    data object Finishing : WebDavRestoreStage
}

data class WebDavRestoreProgress(
    val stage: WebDavRestoreStage,
    val bytesReceived: Long = 0L,
    val totalBytes: Long = 0L,
)
```

`WebDavBackup.name` 保持旧有可还原语义（与 `AppWebDav.restoreWebDav(name)` 匹配的远端文件名）；`size/lastModify` 来自 PROPFIND。`isLegacy` 用于在 UI 标注旧命名（无可解析日期/仅 `backup.zip`），不影响可恢复性。

## Gateway / UseCase

`WebDavBackupGateway` 新增（保留旧方法签名可用）：

```kotlin
val connectionState: Flow<WebDavConnectionState>
suspend fun testConnection(): Result<Unit>
suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit = {})
suspend fun getBackups(): List<WebDavBackup>
suspend fun restoreWithProgress(
    name: String,
    onProgress: (WebDavRestoreProgress) -> Unit = {},
)
suspend fun deleteBackup(name: String): Boolean
```

`WebDavBackupUseCase` 暴露同名便捷方法；`getBackupNames()`、`getLatestBackup()`、`restore(name)`、`test()`、`backup()` 保持兼容。

新增偏好 `BackupSettings.webDavVersionLimit: Int = 0`（0 表示保留全部版本）；键为 `webDavVersionLimit`。上传成功后按该值清理最旧的远端备份。错误信息要可被 UI 按 `localizedMessage` 展示，不能把上传失败静默当成功。

## 备份中心 UI（`feature/backup`）

- 路由：`MainRouteSettingsBackupCenter`（`@Serializable`），从备份设置页顶部的入口卡进入；返回沿用 `onNavigateBack`。
- 结构：`BackupCenterContract.kt` / `BackupCenterViewModel.kt` / `BackupCenterScreen.kt`，遵循项目 UDF 约定（`@Stable` UiState、Intent、Effect、单一 `onIntent`、`@Immutable` 集合）。
- 视觉：Material 3 Expressive；圆角大卡、动态主题色、清晰的状态层级；同时适配手机与大屏（内容最大宽度约束、可滚动）。
- 功能：连接状态/测试、编辑 WebDAV 配置、手动上传（带阶段与真实进度、取消、失败重试）、云端版本列表、恢复确认与进度、删除版本、版本保留数量。
- 所有旧版命名条目都必须出现在版本列表并可恢复，不能只展示新格式。
- 旧备份设置页保留全部既有配置与忽略列表能力；只增加新的「备份中心」入口。

## 手表上传（`feature/watch`）

- `WatchUploadActivity`：独立 Compose 入口，读取同一 `BackupSettingsGateway` / `WebDavBackupUseCase`。
- 监听 `resources.configuration.isScreenRound`（并结合尺寸）区分圆屏与方屏；圆屏使用圆形安全区（内容宽度约为直径的 80%，居中），方屏使用紧凑列表/整宽按钮。
- 体验：显示当前 WebDAV 配置是否就绪、上次成功备份时间；一键上传；阶段化进度、取消/重试、成功/失败反馈；未配置时给出手机端配置或手表内简单设置的路径。
- 入口：通过 `values-watch` 资源启用的独立 launcher（`WatchUploadLauncher` alias），避免在手机上出现第二个桌面图标；手机端不默认显示该入口，但可用显式 Intent 在模拟器验证圆/方两种布局。
- 不引入新的 Wear Compose 依赖；仅用现有 Compose/Material3 与 Android 配置 API，保持最小依赖面。

## Android 10 / 鸿蒙 4 / 华为 WebView（追加要求）

- 目标系统：Android 10（API 29，含用户所指的鸿蒙 4 兼容层）；现有 `minSdk = 26`，不得新增无保护的 API 30+ 调用或仅新内核可用的依赖。
- WebView：注入脚本改为 ES5 安全语法（支持旧 Chromium / 华为系统 WebView），`screen.orientation` 等 polyfill 缺失时安全降级；保留并验证华为 `app_hws_webview` 数据目录清理。
- 验证：Robolectric `@Config(sdk = [29])` 覆盖关键状态/脚本；API 29 AOSP 模拟器做安装与启动冒烟；AOSP Android 10 自带旧 WebView 可用于验证脚本兼容（不把它等同于华为真机）。
- 详细说明与未验证风险见 `docs/dev/huawei-webview-android10.md`。

## 验证

- `:app:testAppCoreDebugUnitTest`：WebDAV 协议/重试/进度/版本解析/保留策略/旧备份兼容测试、备份中心和手表 UI 状态/布局测试、API 29 兼容测试。
- `:app:assembleAppCoreDebug`、`:app:assembleAppCoreRelease`（或文档说明已执行范围）。
- `git diff --check`。
