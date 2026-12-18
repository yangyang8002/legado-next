package io.legado.app.compat

import android.app.Application
import android.content.Context
import android.os.Build
import io.legado.app.help.webView.Es5SyntaxCheck
import io.legado.app.help.webView.WebViewBridgeScripts
import io.legado.app.help.webView.WebViewCompatibility
import io.legado.app.help.webView.WebViewDataCleaner.HUAWEI_WEBVIEW_DIRECTORY
import io.legado.app.help.webView.WebViewDataCleaner.STANDARD_WEBVIEW_DIRECTORY
import io.legado.app.help.webView.clearDataDirectoriesWithFailures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.ContextFactory
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * Android 10（API 29）回归验证：WebView 注入脚本 ES5 门禁、旧 WebView 兼容工具与华为数据目录。
 *
 * 注意：Robolectric 只验证 API 29 的 JVM/Robolectric 行为，不能替代 AOSP 模拟器或华为真机上的
 * WebView 实测；真实 Chromium 74 渲染验证由 lead 在 emulator-5556 上执行。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
class Android10WebViewCompatibilityTest {

    private val javaName = "jqabc123def456"
    private val sourceName = "sqabc123def456"
    private val cacheName = "cqabc123def456"
    private val basicName = "bqabc123def456"
    private val resultName = "rqabc123def456"

    @Test
    fun runsOnAndroid10Api29() {
        assertEquals(29, Build.VERSION.SDK_INT)
        assertEquals("10", Build.VERSION.RELEASE)
    }

    @Test
    fun bridgeScripts_areEs5AndCompileOnApi29() {
        val scripts = mapOf(
            "injection" to WebViewBridgeScripts.injectionScript(
                javaName, sourceName, cacheName, resultName,
            ),
            "injection2" to WebViewBridgeScripts.runOnlyInjectionScript(
                javaName, cacheName, resultName,
            ),
            "basic" to WebViewBridgeScripts.basicScript(basicName),
            "theme" to WebViewBridgeScripts.themeChangeScript(true),
            "selection" to WebViewBridgeScripts.selectionChangeScript("TextSelectionBridge"),
            "preload" to WebViewBridgeScripts.preloadScript(
                WebViewBridgeScripts.injectionScript(javaName, sourceName, cacheName, resultName),
                "java.log('preload');",
            ),
        )
        scripts.forEach { (name, script) ->
            val violations = Es5SyntaxCheck.violations(script)
            assertTrue("$name 在 API 29 下仍须为 ES5: $violations", violations.isEmpty())
            val cx = ContextFactory().enterContext()
            try {
                cx.languageVersion = RhinoContext.VERSION_1_8
                cx.optimizationLevel = -1
                cx.compileString(script, name, 1, null)
            } finally {
                RhinoContext.exit()
            }
        }
    }

    @Test
    fun compatibilityTools_workOnApi29() {
        val context = RuntimeEnvironment.getApplication() as Context
        assertEquals(29, Build.VERSION.SDK_INT)

        assertTrue(WebViewCompatibility.isLegacyWebView(WebViewCompatibility.FALLBACK_USER_AGENT))
        assertEquals(74, WebViewCompatibility.parseChromiumMajor(WebViewCompatibility.FALLBACK_USER_AGENT))
        assertEquals(
            WebViewCompatibility.FALLBACK_USER_AGENT,
            WebViewCompatibility.resolveUserAgent(null, null),
        )

        // WebView 不可用/UA 获取抛错时 safeDefaultUserAgent 不得抛出，必须返回可用 UA。
        val userAgent = WebViewCompatibility.safeDefaultUserAgent(context)
        assertTrue(userAgent.isNotBlank())
        assertFalse(WebViewCompatibility.isHuaweiFamilyDevice("Xiaomi", "Redmi"))
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice("HUAWEI", "HUAWEI"))
    }

    @Test
    fun clearDataDirectories_coversHuaweiWebViewOnApi29() {
        val root = Files.createTempDirectory("a10-webview-data").toFile()
        try {
            assertEquals("app_webview", STANDARD_WEBVIEW_DIRECTORY)
            assertEquals("app_hws_webview", HUAWEI_WEBVIEW_DIRECTORY)

            val webViewDirectory = File(root, STANDARD_WEBVIEW_DIRECTORY).apply {
                File(this, "Default/Local Storage/data").apply {
                    parentFile?.mkdirs()
                    writeText("cookie")
                }
            }
            val huaweiWebViewDirectory = File(root, HUAWEI_WEBVIEW_DIRECTORY).apply {
                File(this, "Default/Cookies").apply {
                    parentFile?.mkdirs()
                    writeText("cookie")
                }
            }

            val failures = clearDataDirectoriesWithFailures(
                webViewDirectory,
                huaweiWebViewDirectory,
            )
            assertTrue("未能清理: $failures", failures.isEmpty())
            assertTrue(webViewDirectory.isDirectory)
            assertTrue(webViewDirectory.listFiles().isNullOrEmpty())
            assertFalse(huaweiWebViewDirectory.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
