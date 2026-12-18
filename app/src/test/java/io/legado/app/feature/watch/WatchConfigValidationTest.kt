package io.legado.app.feature.watch

import io.legado.app.domain.model.settings.BackupSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchConfigValidationTest {

    @Test
    fun configuredFlagMirrorsAppWebDavSemantics() {
        assertTrue(
            BackupSettings(webDavUrl = "", webDavAccount = "reader", webDavPassword = "pw")
                .hasWatchWebDavConfig()
        )
        assertTrue(
            BackupSettings(webDavAccount = "  reader  ", webDavPassword = "pw")
                .hasWatchWebDavConfig()
        )
        assertFalse(BackupSettings(webDavAccount = "", webDavPassword = "pw").hasWatchWebDavConfig())
        assertFalse(BackupSettings(webDavAccount = "   ", webDavPassword = "pw").hasWatchWebDavConfig())
        assertFalse(BackupSettings(webDavAccount = "reader", webDavPassword = "").hasWatchWebDavConfig())
    }

    @Test
    fun draftCopiesAllEditableFields() {
        val draft = BackupSettings(
            webDavUrl = "https://dav.example.com/dav/",
            webDavAccount = "reader",
            webDavPassword = "pw",
            webDavDeviceName = "Watch",
            webDavDir = "custom-dir",
        ).toWatchConfigDraft()
        assertEquals(
            WatchConfigDraft(
                url = "https://dav.example.com/dav/",
                account = "reader",
                password = "pw",
                deviceName = "Watch",
            ),
            draft,
        )
    }

    @Test
    fun validDraftsPassIncludingBlankUrlForDefaultJianguoCloud() {
        assertNull(validateWatchConfig(WatchConfigDraft(url = "", account = "reader", password = "pw")))
        assertNull(
            validateWatchConfig(
                WatchConfigDraft(
                    url = "  https://dav.example.com/dav/  ",
                    account = "  reader@example.com  ",
                    password = "app password",
                    deviceName = "  Watch  ",
                )
            )
        )
        assertNull(
            validateWatchConfig(
                WatchConfigDraft(
                    url = "http://192.168.1.10:8080/dav",
                    account = "reader",
                    password = "pw",
                )
            )
        )
        // 密码不 trim（首尾空格可能是有效密码）；仅要求非空，与 AppWebDav 的判定一致。
        assertNull(
            validateWatchConfig(
                WatchConfigDraft(url = "", account = "reader", password = " pw ")
            )
        )
    }

    @Test
    fun missingCredentialsAreReportedInFieldOrder() {
        assertEquals(
            WatchConfigError.AccountRequired,
            validateWatchConfig(WatchConfigDraft(url = "", account = "", password = "")),
        )
        assertEquals(
            WatchConfigError.AccountRequired,
            validateWatchConfig(WatchConfigDraft(url = "", account = "   ", password = "pw")),
        )
        assertEquals(
            WatchConfigError.PasswordRequired,
            validateWatchConfig(WatchConfigDraft(url = "", account = "reader", password = "")),
        )
        // URL 错误优先于凭据缺失，避免用户先填完账号密码才发现地址格式不对。
        assertEquals(
            WatchConfigError.InvalidUrl,
            validateWatchConfig(WatchConfigDraft(url = "dav.example.com", account = "", password = "")),
        )
    }

    @Test
    fun malformedUrlsAreRejected() {
        val invalid = listOf(
            "dav.example.com",
            "ftp://dav.example.com/dav/",
            "https://",
            "http://",
            "https:///dav",
            "http://?x=1",
            "http://#frag",
            "https://exa mple.com/dav/",
            "javascript:alert(1)",
            " /dav/ ",
        )
        for (url in invalid) {
            assertFalse("expected invalid: $url", isWatchWebDavUrlValid(url))
            assertEquals(
                "expected InvalidUrl: $url",
                WatchConfigError.InvalidUrl,
                validateWatchConfig(WatchConfigDraft(url = url, account = "reader", password = "pw")),
            )
        }
    }

    @Test
    fun httpAndHttpsUrlsWithAuthorityAreAccepted() {
        val valid = listOf(
            "https://dav.example.com",
            "https://dav.example.com/dav/",
            "HTTPS://DAV.EXAMPLE.COM/dav",
            "http://dav.example.com/dav/?x=1#frag",
            "http://192.168.1.10:8080/dav",
            " https://dav.example.com/dav/ ",
        )
        for (url in valid) {
            assertTrue("expected valid: $url", isWatchWebDavUrlValid(url))
        }
        assertFalse(isWatchWebDavUrlValid(""))
        assertFalse(isWatchWebDavUrlValid("   "))
    }
}
