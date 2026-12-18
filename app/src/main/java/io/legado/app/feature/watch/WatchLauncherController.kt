package io.legado.app.feature.watch

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log

/**
 * 手表桌面入口的运行时切换。
 *
 * 背景：`AndroidManifest` 的 `android:enabled` 不会按 `values-watch` 资源限定符在安装解析时选择
 * （Wear OS 实测仍解析到 `MainActivity`、`WatchUploadLauncher` alias 保持 disabled），
 * 因此不能在 manifest 里用 `@bool` 做手机/手表分支，改为在 App 运行时调用 PackageManager 切换组件：
 *
 * - **手机**：alias 默认 disabled，[promoteWatchLauncher] 直接返回；不改任何组件，不出现第二个桌面图标，
 *   也不影响 `LauncherW`/`Launcher0..Launcher6` 的动态图标逻辑。
 * - **手表**：先启用 `WatchUploadLauncher` activity-alias（必须成功），再把 `MainActivity` 与
 *   `LauncherW`/`Launcher0..Launcher6` 全部禁用（逐个容错）。之后手表桌面只剩手表上传入口。
 * - **首次安装 / OTA 重装后 alias 尚未启用**：旧 launcher 会进入 `MainActivity`，由它兜底跳到
 *   [WatchUploadActivity]；后者在 `setContent` 前调用本控制器完成切换。
 *
 * 所有 `ComponentName` 必须使用 `context.packageName`（debug 为 `io.legato.kazusa.debug`）+
 * manifest 中的完整类名；不能使用 namespace（`io.legado.app`）作为包名。
 */
object WatchLauncherController {
    private const val TAG = "WatchLauncher"

    /** 与 manifest 中 `<activity-alias android:name=".feature.watch.WatchUploadLauncher">` 对应；没有同名 Kotlin 类。 */
    const val WATCH_UPLOAD_LAUNCHER_CLASS: String =
        "io.legado.app.feature.watch.WatchUploadLauncher"

    /** 旧手机端桌面组件所在包（namespace）：`MainActivity` 与 `LauncherW/Launcher0..6`。 */
    internal const val MAIN_LAUNCHER_PACKAGE = "io.legado.app.ui.main"

    /** 手表端启用 alias 后必须禁用的旧桌面组件短名（顺序固定，便于单测核对）。 */
    internal val MAIN_LAUNCHER_SIMPLE_NAMES: List<String> = listOf(
        "MainActivity",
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
        val aliasClass: String,
        val disableClasses: List<String>,
    )

    internal fun buildComponentPlan(packageName: String): ComponentPlan = ComponentPlan(
        packageName = packageName.trim(),
        aliasClass = WATCH_UPLOAD_LAUNCHER_CLASS,
        disableClasses = MAIN_LAUNCHER_SIMPLE_NAMES.map { "$MAIN_LAUNCHER_PACKAGE.$it" },
    )

    /** 是否 Wear OS 手表：读取 `PackageManager.FEATURE_WATCH`（`android.hardware.type.watch`）。 */
    fun isWatchDevice(context: Context): Boolean = isWatchDevice {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
    }

    /**
     * 可注入 feature 探测的纯 JVM 重载；探测抛异常时保守当作手机，避免误禁用手机端 `MainActivity`。
     */
    internal fun isWatchDevice(hasWatchFeature: () -> Boolean): Boolean =
        runCatching(hasWatchFeature).getOrDefault(false)

    /**
     * 手表端切到 `WatchUploadLauncher`；手机端 no-op。
     *
     * @return `true` 表示 alias 已启用且所有旧 launcher 均成功禁用；alias 启用失败返回 `false`
     *   且不会禁用任何旧入口（避免桌面没有任何可用图标）。
     */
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
     * 仅启用 [WATCH_UPLOAD_LAUNCHER_CLASS]（不禁用任何旧入口）。用于 MainActivity 在表端首次
     * 启动时的安全跳转：先把手表入口准备好，再以独立 taskAffinity 启动 WatchUploadActivity，
     * 避免新任务以 MainActivity 为 task root 时一禁用 MainActivity 就整任务被系统关闭。
     */
    fun enableWatchLauncherAlias(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        if (!isWatchDevice(appContext)) return false
        return runCatching {
            appContext.packageManager.setComponentEnabledSetting(
                ComponentName(appContext.packageName, WATCH_UPLOAD_LAUNCHER_CLASS),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            true
        }.onFailure { Log.w(TAG, "Failed to enable $WATCH_UPLOAD_LAUNCHER_CLASS", it) }
            .getOrDefault(false)
    }

    /**
     * 可注入组件开关的纯 JVM 核心逻辑：非手表直接返回；手表先启用 alias（失败即中止且不 disable），
     * 再逐个禁用旧入口并收集失败（不影响其余组件继续禁用）。
     */
    internal fun promoteWatchLauncherIfNeeded(
        packageName: String,
        isWatch: Boolean,
        setEnabled: (packageName: String, className: String, enabled: Boolean) -> Unit,
        onWarning: (message: String, error: Throwable) -> Unit = { _, _ -> },
    ): Boolean {
        if (!isWatch) return false
        val plan = buildComponentPlan(packageName)
        // alias 必须成功；失败时不做任何禁用，保留原入口，避免手表桌面没有可用图标。
        try {
            setEnabled(plan.packageName, plan.aliasClass, true)
        } catch (t: Throwable) {
            onWarning("Failed to enable ${plan.aliasClass} in ${plan.packageName}", t)
            return false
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
        return allDisabled
    }
}
