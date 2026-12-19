package io.legado.app.lib.webdav

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OpenList/AList 的 WebDAV 入口在连续 5 次登录失败后会返回 HTTP 429（锁定约 5 分钟），
 * 期间每次 429 还会延长锁定；错误文案必须能指导用户等待并核对凭据，而不是误以为只是“请求太快”。
 */
class WebDavRateLimitMessageTest {

    @Test
    fun rateLimitedMessageExplainsLockoutAndWait() {
        val message = webDavHttpErrorMessage(429, WebDavErrorType.RATE_LIMITED)

        assertTrue(message.contains("429"))
        assertTrue(message.contains("账号密码"))
        assertTrue(message.contains("5 分钟"))
        assertTrue(message.contains("延长锁定"))
    }

    @Test
    fun rateLimitedStatusIsClassifiedForRetryPolicy() {
        val type = webDavErrorTypeForStatus(429)
        assertTrue(type == WebDavErrorType.RATE_LIMITED)
        assertTrue(type.isRetryable)
    }

    @Test
    fun notFoundMessageMentionsOpenListBasePathHint() {
        val message = webDavHttpErrorMessage(404, WebDavErrorType.NOT_FOUND)

        assertTrue(message.contains("404"))
        assertTrue(message.contains("基础路径"))
        assertTrue(message.contains("OpenList/AList"))
    }
}
