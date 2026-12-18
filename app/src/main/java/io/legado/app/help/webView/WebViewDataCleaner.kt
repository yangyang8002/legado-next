package io.legado.app.help.webView

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

object WebViewDataCleaner {

    internal const val STANDARD_WEBVIEW_DIRECTORY = "app_webview"

    /**
     * 华为（含 HarmonyOS 4）WebView 使用独立的数据目录 `app_hws_webview`。
     * 只清理 `app_webview` 会留下 Cookie / LocalStorage / IndexedDB，导致"清除 WebView 数据"后
     * 登录态仍在；不要删除此列表之外未知名称的目录，避免误删应用其它数据。
     */
    internal const val HUAWEI_WEBVIEW_DIRECTORY = "app_hws_webview"

    /** 旧/OEM WebView 的 removeAllCookies 回调可能永不返回；限时等待后按失败上报，避免永久卡住。 */
    private const val COOKIE_REMOVE_TIMEOUT_MS = 10_000L

    suspend fun clear(context: Context) {
        val appContext = context.applicationContext

        val platformFailures = withContext(Dispatchers.Main.immediate) {
            clearPlatformData(appContext)
        }
        val directoryFailures = withContext(Dispatchers.IO) {
            clearDataDirectoriesWithFailures(
                webViewDirectory = File(appContext.applicationInfo.dataDir, STANDARD_WEBVIEW_DIRECTORY),
                huaweiWebViewDirectory = File(appContext.applicationInfo.dataDir, HUAWEI_WEBVIEW_DIRECTORY),
            )
        }
        if (platformFailures.isNotEmpty() || directoryFailures.isNotEmpty()) {
            throw IOException(buildFailureMessage(platformFailures, directoryFailures))
        }
    }

    /**
     * 逐项清理平台数据：任一项抛错都继续清理其余项和磁盘目录，最后统一上报。
     * 华为/旧 WebView 在 WebView 未安装、被禁用或 OEM 定制异常时可能在第一步就抛
     * `AndroidRuntimeException`，不能因此跳过后续仍然有效的清理步骤。
     */
    private suspend fun clearPlatformData(context: Context): List<Exception> {
        val failures = ArrayList<Exception>()
        val cookieManager = try {
            CookieManager.getInstance()
        } catch (e: Exception) {
            failures.add(e)
            null
        }
        if (cookieManager != null) {
            try {
                val completed = withTimeoutOrNull(COOKIE_REMOVE_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        cookieManager.removeAllCookies {
                            if (continuation.isActive) {
                                continuation.resume(Unit)
                            }
                        }
                    }
                    true
                }
                if (completed != true) {
                    failures.add(IOException("Timed out clearing WebView cookies"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures.add(e)
            }
            try {
                cookieManager.flush()
            } catch (e: Exception) {
                failures.add(e)
            }
        }
        try {
            WebStorage.getInstance().deleteAllData()
        } catch (e: Exception) {
            failures.add(e)
        }
        try {
            WebViewDatabase.getInstance(context).apply {
                clearFormData()
                clearHttpAuthUsernamePassword()
            }
        } catch (e: Exception) {
            failures.add(e)
        }
        return failures
    }

    private fun buildFailureMessage(
        platformFailures: List<Exception>,
        failedDirectories: List<File>,
    ): String = buildString {
        if (failedDirectories.isNotEmpty()) {
            append("Unable to delete WebView data directories: ")
            append(failedDirectories.joinToString(", ") { it.name })
        }
        if (platformFailures.isNotEmpty()) {
            if (isNotEmpty()) append("; ")
            append("Unable to clear WebView platform data: ")
            append(platformFailures.joinToString(", ") { failure ->
                "${failure.javaClass.simpleName}(${failure.message.orEmpty()})"
            })
        }
    }
}

internal fun clearDataDirectories(
    webViewDirectory: File,
    huaweiWebViewDirectory: File,
): Boolean = clearDataDirectoriesWithFailures(webViewDirectory, huaweiWebViewDirectory).isEmpty()

/**
 * 返回未能清空的目录列表（空列表表示成功）。
 * `app_webview` 保留目录本身、只删子项；`app_hws_webview` 整目录删除（原有行为）。
 */
internal fun clearDataDirectoriesWithFailures(
    webViewDirectory: File,
    huaweiWebViewDirectory: File,
): List<File> {
    val failures = ArrayList<File>(2)
    if (!webViewDirectory.clearContents()) failures.add(webViewDirectory)
    if (!huaweiWebViewDirectory.deleteDirectory()) failures.add(huaweiWebViewDirectory)
    return failures
}

private fun File.clearContents(): Boolean {
    if (!exists()) return true
    if (!isDirectory) return false

    val children = listFiles() ?: return false
    val childrenDeleted = children.fold(true) { success, child ->
        child.deleteRecursively() && success
    }
    return childrenDeleted && listFiles()?.isEmpty() == true
}

private fun File.deleteDirectory(): Boolean {
    if (!exists()) return true
    if (!isDirectory) return false
    return deleteRecursively() && !exists()
}
