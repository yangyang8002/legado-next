package io.legado.app.help.webView

import android.content.Context
import android.os.Build
import android.webkit.WebSettings

/**
 * Android 10 / 华为（含 HarmonyOS 4）WebView 兼容工具。
 *
 * 只做纯判断与受保护的系统调用，不改变普通设备的行为：
 * - [parseChromiumMajor] / [isLegacyChromium] 用于识别旧内核（Chromium < 80，不支持 `?.` / `??` 等
 *   ES2020 语法）以及日志/诊断；所有注入脚本本身已统一为 ES5，不依赖该判断才安全。
 * - [isHuaweiFamilyDevice] 识别 HUAWEI / HONOR 设备（HarmonyOS 4 仍上报 HUAWEI/HONOR，Android
 *   没有公开稳定的 HarmonyOS 版本字段，因此不使用隐藏系统属性猜测版本）。
 * - [defaultUserAgentOrNull] / [safeDefaultUserAgent] 对 `WebSettings.getDefaultUserAgent` 做异常
 *   兜底：WebView 未安装、被禁用或 OEM 定制异常时返回固定 Android 10 WebView UA，避免书源 JS
 *   调用 `getWebViewUA()` 直接抛错。
 */
object WebViewCompatibility {

    /** Chromium 80 开始支持可选链与空值合并；低于该版本按旧内核处理。 */
    const val LEGACY_CHROMIUM_MAJOR = 80

    /**
     * WebView 不可用 / UA 获取失败时的保底 UA：Android 10 通用 WebView（Chromium 74）。
     * 与 AOSP Android 10 模拟器自带的 74.0.3729.185 同代，避免在拿不到真实 UA 时冒充新内核。
     */
    const val FALLBACK_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; wv) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Version/4.0 Chrome/74.0.3729.185 Mobile Safari/537.36"

    private val CHROMIUM_VERSION_REGEX = Regex("""(?:Chrome|Chromium)/(\d+)""", RegexOption.IGNORE_CASE)

    data class EngineInfo(
        val userAgent: String?,
        val chromiumMajor: Int?,
        val isLegacyChromium: Boolean,
        val isHuaweiFamilyDevice: Boolean,
    )

    /**
     * 从 WebView UA 提取 Chromium 主版本（`Chrome/74.0.3729.185` → 74）。
     * 无法解析时返回 null，调用方不得因此抛错或强制走旧内核分支。
     */
    fun parseChromiumMajor(userAgent: String?): Int? {
        val value = userAgent?.trim().orEmpty()
        if (value.isEmpty()) return null
        return CHROMIUM_VERSION_REGEX.find(value)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
    }

    fun isLegacyChromium(chromiumMajor: Int?): Boolean =
        chromiumMajor != null && chromiumMajor < LEGACY_CHROMIUM_MAJOR

    /** UA 无法解析时返回 false（未知不等同于旧内核）；脚本已 ES5 化，不依赖此结果兜底。 */
    fun isLegacyWebView(userAgent: String?): Boolean =
        isLegacyChromium(parseChromiumMajor(userAgent))

    fun isHuaweiFamilyDevice(
        manufacturer: String? = Build.MANUFACTURER,
        brand: String? = Build.BRAND,
    ): Boolean = listOf(manufacturer, brand).any { value ->
        val normalized = value?.trim()?.lowercase().orEmpty()
        normalized.contains("huawei") || normalized.contains("honor")
    }

    fun inspect(
        userAgent: String?,
        manufacturer: String? = Build.MANUFACTURER,
        brand: String? = Build.BRAND,
    ): EngineInfo {
        val chromiumMajor = parseChromiumMajor(userAgent)
        return EngineInfo(
            userAgent = userAgent,
            chromiumMajor = chromiumMajor,
            isLegacyChromium = isLegacyChromium(chromiumMajor),
            isHuaweiFamilyDevice = isHuaweiFamilyDevice(manufacturer, brand),
        )
    }

    /** 获取系统 WebView 默认 UA；WebView 不可用或返回空白时返回 null。 */
    fun defaultUserAgentOrNull(context: Context): String? =
        runCatching { WebSettings.getDefaultUserAgent(context) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /** 获取默认 UA，失败时回退到 [FALLBACK_USER_AGENT]，永不抛错。 */
    fun safeDefaultUserAgent(
        context: Context,
        fallback: String = FALLBACK_USER_AGENT,
    ): String = defaultUserAgentOrNull(context) ?: fallback

    internal fun safeDefaultUserAgent(
        loadUserAgent: () -> String?,
        fallback: String = FALLBACK_USER_AGENT,
    ): String = runCatching(loadUserAgent)
        .getOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: fallback

    /**
     * UA 优先级：用户显式配置 → 系统 WebView 默认 UA → 保底 UA。
     * 空字符串/空白按未配置处理，避免把空 UA 写进 WebView 请求头。
     */
    fun resolveUserAgent(
        configuredUserAgent: String?,
        systemUserAgent: String?,
        fallback: String = FALLBACK_USER_AGENT,
    ): String {
        val configured = configuredUserAgent?.trim()
        if (!configured.isNullOrEmpty()) return configured
        val system = systemUserAgent?.trim()
        if (!system.isNullOrEmpty()) return system
        return fallback
    }
}
