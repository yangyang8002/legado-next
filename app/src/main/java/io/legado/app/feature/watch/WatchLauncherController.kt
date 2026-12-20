package io.legado.app.feature.watch

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.util.Log

/**
 * 手表桌面入口的运行时切换。
 *
 * 背景：`AndroidManifest` 的 `android:enabled` 不会按 `values-watch` 资源限定符在安装解析时选择
 * （Wear OS 实测仍解析到 `MainActivity`、`WatchUploadLauncher` alias 保持 disabled），
 * 因此不能在 manifest 里用 `@bool` 做手机/手表分支，改为在 App 运行时调用 PackageManager 切换组件：
 *
 * - **手机**：[promoteWatchLauncher] 直接返回；不改任何组件，不出现第二个桌面图标。
 * - **手表**：保留完整手机功能入口 `MainActivity`，同时启用 `WatchUploadLauncher` 作为
 *   「Watch Backup」快捷入口；只禁用 `LauncherW`/`Launcher0..Launcher6` 这些备用图标，
 *   避免桌面出现一堆重复图标。手表端不再强制跳转到上传页。
 * - **首次安装 / OTA 重装**：`MainActivity` 在表端启动时调用 [promoteWatchLauncher]，
 *   自动补齐 Watch Backup 快捷入口并启用主入口。
 *
 * 所有 `ComponentName` 必须使用 `context.packageName`（debug 为 `io.legato.kazusa.debug`）+
 * manifest 中的完整类名；不能使用 namespace（`io.legado.app`）作为包名。
 */
object WatchLauncherController {
    private const val TAG = "WatchLauncher"

    /** 手表级小屏兜底：部分国产/旧手表不声明 FEATURE_WATCH，按最小宽度识别。 */
    internal const val MAX_WATCH_SMALLEST_WIDTH_DP = 260

    /** 圆形屏兜底：够小的圆屏即使没有 watch feature 也按手表处理。 */
    internal const val MAX_ROUND_WATCH_SMALLEST_WIDTH_DP = 320

    /** 与 manifest 中 `<activity-alias android:name=".feature.watch.WatchUploadLauncher">` 对应；没有同名 Kotlin 类。 */
    const val WATCH_UPLOAD_LAUNCHER_CLASS: String =
        "io.legado.app.feature.watch.WatchUploadLauncher"

    /** 旧手机端桌面组件所在包（namespace）：`MainActivity` 与 `LauncherW/Launcher0..6`。 */
    internal const val MAIN_LAUNCHER_PACKAGE = "io.legado.app.ui.main"

    /** 完整手机功能的主入口；手表上必须保持启用。 */
    internal const val MAIN_ACTIVITY_CLASS = "$MAIN_LAUNCHER_PACKAGE.MainActivity"

    /** 手表端仍需禁用的备用桌面图标短名（顺序固定，便于单测核对）；MainActivity 不在其中。 */
    internal val MAIN_LAUNCHER_SIMPLE_NAMES: List<String> = listOf(
        "LauncherW",
        "Launcher0",
        "Launcher1",
        "Launcher2",
        "Launcher3",
        "Launcher4",
        "Launcher5",
        "Launcher6",
    )

    /** 纯数据计划：让 JVM 单测无需真实 PackageManager 也能验证组件名与包名。 */
    internal data class ComponentPlan(
        val packageName: String,
        val fullAppClass: String,
        val aliasClass: String,
        val disableClasses: List<String>,
    )

    internal fun buildComponentPlan(packageName: String): ComponentPlan = ComponentPlan(
        packageName = packageName.trim(),
        fullAppClass = MAIN_ACTIVITY_CLASS,
        aliasClass = WATCH_UPLOAD_LAUNCHER_CLASS,
        disableClasses = MAIN_LAUNCHER_SIMPLE_NAMES.map { "$MAIN_LAUNCHER_PACKAGE.$it" },
    )

    /**
     * 是否手表设备。
     *
     * 首选 `PackageManager.FEATURE_WATCH`（`android.hardware.type.watch`）；此外 Wear OS 的
     * `UI_MODE_TYPE_WATCH`、以及不声明 feature 的 192–260dp 级小屏 / 320dp 以下圆屏也按手表处理。
     * 这样即使个别国产圆屏手表没有上报 FEATURE_WATCH，也不会落入手机端 Welcome/Onboarding
     * （在小圆屏上无法操作），同时普通手机（通常 >= 320dp 且非圆屏）不会误判。
     */
    fun isWatchDevice(context: Context): Boolean = runCatching {
        val configuration = context.resources.configuration
        isWatchDevice(
            hasWatchFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH),
            uiModeType = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK,
            smallestScreenWidthDp = configuration.smallestScreenWidthDp,
            isScreenRound = configuration.isScreenRound,
        )
    }.getOrDefault(false)

    /** 纯 JVM 可测的手表判定。 */
    internal fun isWatchDevice(
        hasWatchFeature: Boolean,
        uiModeType: Int,
        smallestScreenWidthDp: Int,
        isScreenRound: Boolean,
    ): Boolean {
        if (hasWatchFeature) return true
        if (uiModeType == Configuration.UI_MODE_TYPE_WATCH) return true
        val smallest = smallestScreenWidthDp
        if (smallest in 1..MAX_WATCH_SMALLEST_WIDTH_DP) return true
        return isScreenRound && smallest in 1..MAX_ROUND_WATCH_SMALLEST_WIDTH_DP
    }

    /**
     * 可注入 feature 探测的纯 JVM 重载；探测抛异常时保守当作手机，避免误禁用手机端 `MainActivity`。
     */
    internal fun isWatchDevice(hasWatchFeature: () -> Boolean): Boolean =
        runCatching(hasWatchFeature).getOrDefault(false)

    /** 手表端保留完整主界面并确保 `WatchUploadLauncher` 可用；手机端 no-op。 */
    fun promoteWatchLauncher(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        val packageManager = appContext.packageManager
        return promoteWatchLauncherIfNeeded(
            packageName = appContext.packageName,
            isWatch = isWatchDevice(appContext),
            setEnabled = { packageName, className, enabled ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(packageName, className),
                    if (enabled) {
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    } else {
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    },
                    PackageManager.DONT_KILL_APP,
                )
            },
            onWarning = { message, error -> Log.w(TAG, message, error) },
        )
    }

    /**
     * 可注入组件开关的纯 JVM 核心逻辑：非手表直接返回；手表确保完整主界面 `MainActivity` 与
     * `WatchUploadLauncher` 快捷入口可用，再逐个禁用备用 `Launcher*` 图标。单个组件失败只记录
     * warning/影响返回值，不阻断其他组件。
     */
    internal fun promoteWatchLauncherIfNeeded(
        packageName: String,
        isWatch: Boolean,
        setEnabled: (packageName: String, className: String, enabled: Boolean) -> Unit,
        onWarning: (message: String, error: Throwable) -> Unit = { _, _ -> },
    ): Boolean {
        if (!isWatch) return false
        val plan = buildComponentPlan(packageName)
        var allEnabled = true
        try {
            setEnabled(plan.packageName, plan.fullAppClass, true)
        } catch (t: Throwable) {
            allEnabled = false
            onWarning("Failed to enable ${plan.fullAppClass} in ${plan.packageName}", t)
        }
        try {
            setEnabled(plan.packageName, plan.aliasClass, true)
        } catch (t: Throwable) {
            allEnabled = false
            onWarning("Failed to enable ${plan.aliasClass} in ${plan.packageName}", t)
        }
        var allDisabled = true
        plan.disableClasses.forEach { className ->
            try {
                setEnabled(plan.packageName, className, false)
            } catch (t: Throwable) {
                allDisabled = false
                onWarning("Failed to disable $className in ${plan.packageName}", t)
            }
        }
        return allEnabled && allDisabled
    }
}
