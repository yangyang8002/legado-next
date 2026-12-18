package io.legado.app.help.webView

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewCompatibilityTest {

    @Test
    fun parseChromiumMajor_readsChromeAndChromiumTokens() {
        assertEquals(74, WebViewCompatibility.parseChromiumMajor(AOSP_ANDROID_10_UA))
        assertEquals(74, WebViewCompatibility.parseChromiumMajor(HUAWEI_MATE_30_UA))
        assertEquals(83, WebViewCompatibility.parseChromiumMajor(HUAWEI_CHROME_83_UA))
        assertEquals(99, WebViewCompatibility.parseChromiumMajor("Mozilla/5.0 Chromium/99.0.1.2"))
        assertEquals(81, WebViewCompatibility.parseChromiumMajor("mozilla/5.0 chrome/81.0.4044.138"))
        assertEquals(74, WebViewCompatibility.parseChromiumMajor("  $AOSP_ANDROID_10_UA  "))
    }

    @Test
    fun parseChromiumMajor_returnsNullForMissingOrMalformedVersion() {
        assertNull(WebViewCompatibility.parseChromiumMajor(null))
        assertNull(WebViewCompatibility.parseChromiumMajor(""))
        assertNull(WebViewCompatibility.parseChromiumMajor("   "))
        assertNull(WebViewCompatibility.parseChromiumMajor("Mozilla/5.0 Android WebView"))
        assertNull(WebViewCompatibility.parseChromiumMajor("Chrome/abc Mobile"))
    }

    @Test
    fun isLegacyChromium_thresholdIsChromium80() {
        assertEquals(80, WebViewCompatibility.LEGACY_CHROMIUM_MAJOR)
        assertTrue(WebViewCompatibility.isLegacyChromium(74))
        assertTrue(WebViewCompatibility.isLegacyChromium(79))
        assertFalse(WebViewCompatibility.isLegacyChromium(80))
        assertFalse(WebViewCompatibility.isLegacyChromium(120))
        assertFalse(WebViewCompatibility.isLegacyChromium(null))
    }

    @Test
    fun isLegacyWebView_handlesOldAndModernUserAgents() {
        assertTrue(WebViewCompatibility.isLegacyWebView(AOSP_ANDROID_10_UA))
        assertTrue(WebViewCompatibility.isLegacyWebView(HUAWEI_MATE_30_UA))
        assertFalse(WebViewCompatibility.isLegacyWebView(HUAWEI_CHROME_83_UA))
        assertFalse(WebViewCompatibility.isLegacyWebView("Mozilla/5.0 Android WebView"))
        assertFalse(WebViewCompatibility.isLegacyWebView(null))
    }

    @Test
    fun isHuaweiFamilyDevice_detectsHuaweiAndHonorOnly() {
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice("HUAWEI", "HUAWEI"))
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice("HUAWEI", "HONOR"))
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice("HONOR", "HONOR"))
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice(" huawei ", "Huawei"))
        assertTrue(WebViewCompatibility.isHuaweiFamilyDevice(null, "HONOR"))
        assertFalse(WebViewCompatibility.isHuaweiFamilyDevice("Xiaomi", "Redmi"))
        assertFalse(WebViewCompatibility.isHuaweiFamilyDevice("Google", "google"))
        assertFalse(WebViewCompatibility.isHuaweiFamilyDevice(null, null))
        assertFalse(WebViewCompatibility.isHuaweiFamilyDevice("", ""))
    }

    @Test
    fun inspect_combinesEngineAndDeviceInfo() {
        val oldHuawei = WebViewCompatibility.inspect(HUAWEI_MATE_30_UA, "HUAWEI", "HUAWEI")
        assertEquals(74, oldHuawei.chromiumMajor)
        assertTrue(oldHuawei.isLegacyChromium)
        assertTrue(oldHuawei.isHuaweiFamilyDevice)

        val unknown = WebViewCompatibility.inspect(null, "Xiaomi", "Xiaomi")
        assertNull(unknown.chromiumMajor)
        assertFalse(unknown.isLegacyChromium)
        assertFalse(unknown.isHuaweiFamilyDevice)
        assertNull(unknown.userAgent)
    }

    @Test
    fun fallbackUserAgentIsAndroid10Chromium74WebView() {
        assertTrue(WebViewCompatibility.FALLBACK_USER_AGENT.contains("Android 10"))
        assertTrue(WebViewCompatibility.FALLBACK_USER_AGENT.contains("wv"))
        assertEquals(74, WebViewCompatibility.parseChromiumMajor(WebViewCompatibility.FALLBACK_USER_AGENT))
        assertTrue(WebViewCompatibility.isLegacyWebView(WebViewCompatibility.FALLBACK_USER_AGENT))
    }

    @Test
    fun safeDefaultUserAgent_providerFailureOrBlankFallsBack() {
        val fallback = "fallback-ua"
        assertEquals(
            fallback,
            WebViewCompatibility.safeDefaultUserAgent(
                loadUserAgent = { throw IllegalStateException("WebView package missing") },
                fallback = fallback,
            ),
        )
        assertEquals(
            fallback,
            WebViewCompatibility.safeDefaultUserAgent(loadUserAgent = { null }, fallback = fallback),
        )
        assertEquals(
            fallback,
            WebViewCompatibility.safeDefaultUserAgent(loadUserAgent = { "   " }, fallback = fallback),
        )
        assertEquals(
            AOSP_ANDROID_10_UA,
            WebViewCompatibility.safeDefaultUserAgent(
                loadUserAgent = { "  $AOSP_ANDROID_10_UA  " },
                fallback = fallback,
            ),
        )
        assertEquals(
            WebViewCompatibility.FALLBACK_USER_AGENT,
            WebViewCompatibility.safeDefaultUserAgent(loadUserAgent = { throw RuntimeException("boom") }),
        )
    }

    @Test
    fun resolveUserAgent_prefersConfiguredThenSystemThenFallback() {
        val fallback = "fallback-ua"
        assertEquals(
            "custom-ua",
            WebViewCompatibility.resolveUserAgent("  custom-ua  ", "system-ua", fallback),
        )
        assertEquals(
            "system-ua",
            WebViewCompatibility.resolveUserAgent("   ", " system-ua ", fallback),
        )
        assertEquals(
            fallback,
            WebViewCompatibility.resolveUserAgent(null, null, fallback),
        )
        assertEquals(
            fallback,
            WebViewCompatibility.resolveUserAgent("", "  ", fallback),
        )
    }

    private companion object {
        const val AOSP_ANDROID_10_UA =
            "Mozilla/5.0 (Linux; Android 10; Android SDK built for x86; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/74.0.3729.185 Mobile Safari/537.36"

        const val HUAWEI_MATE_30_UA =
            "Mozilla/5.0 (Linux; Android 10; ELS-AN00; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/74.0.3729.136 Mobile Safari/537.36"

        const val HUAWEI_CHROME_83_UA =
            "Mozilla/5.0 (Linux; Android 10; HUAWEI P40; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/83.0.4103.106 Mobile Safari/537.36"
    }
}
