package io.legado.app.lib.webdav

import io.legado.app.domain.model.WebDavBackupPolicy
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.model.WebDavRestoreStage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * WebDAV 协议细节：check() 状态判断、PROPFIND 的 XML Content-Type 与旧命名解析、
 * MKCOL 建目录、幂等 DELETE、下载真实字节进度。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class WebDavProtocolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: WebDavTestServer
    private lateinit var client: OkHttpClient
    private val auth = Authorization("reader", "secret")

    @Before
    fun setUp() {
        server = WebDavTestServer()
        client = newWebDavTestClient()
    }

    @After
    fun tearDown() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        server.close()
    }

    @Test
    fun `check is strict for auth server and network errors but allows missing directory`() {
        assertTrue(checkFor(207))
        assertTrue(checkFor(200))
        assertTrue("尚不存在的子目录应允许继续 MKCOL", checkFor(404))
        assertTrue(checkFor(410))
        assertFalse(checkFor(401))
        assertFalse(checkFor(403))
        assertFalse(checkFor(405))
        assertFalse(checkFor(429))
        assertFalse(checkFor(500))
        assertFalse(checkFor(503))

        val request = server.requests.last()
        assertEquals("PROPFIND", request.method)
        assertTrue(
            "PROPFIND 必须发送标准 XML Content-Type，实际为 ${request.contentType}",
            request.contentType.orEmpty().startsWith("application/xml"),
        )
        assertEquals("0", request.depth)
        assertTrue(request.authorization?.startsWith("Basic ") == true)

        // 原实现 getOrDefault(true) 会把连不上/网络错误当成鉴权成功，这里必须为 false。
        val unusedPort = ServerSocket(0).use { it.localPort }
        val offline = runBlocking {
            WebDav("http://127.0.0.1:$unusedPort/dav/legado/", auth, client).check()
        }
        assertFalse(offline)
    }

    @Test
    fun `listFiles parses legacy backup entries and sends XML PROPFIND`() {
        server.handler = { exchange, _ ->
            exchange.respond(207, MULTISTATUS, contentType = "application/xml; charset=utf-8")
        }

        val files = runBlocking { WebDav(server.rootUrl, auth, client).listFiles() }
        val request = server.requests.single()
        assertEquals("PROPFIND", request.method)
        assertTrue(request.contentType.orEmpty().startsWith("application/xml"))
        assertEquals("1", request.depth)

        val backups = files.mapNotNull { file ->
            if (file.isDir) {
                null
            } else {
                WebDavBackupPolicy.toWebDavBackup(file.displayName, file.lastModify, file.size)
            }
        }
        assertEquals(
            listOf(
                "backup2024-05-02-Phone.zip",
                "backup2024-05-01.zip",
                "backup-legacy.zip",
                "backup.zip",
            ),
            WebDavBackupPolicy.sortNewestFirst(backups).map { it.name },
        )

        val byName = backups.associateBy { it.name }
        assertTrue(byName.getValue("backup.zip").isLegacy)
        assertTrue(byName.getValue("backup-legacy.zip").isLegacy)
        assertFalse(byName.getValue("backup2024-05-01.zip").isLegacy)
        assertFalse(byName.getValue("backup2024-05-02-Phone.zip").isLegacy)
        assertEquals("Phone", byName.getValue("backup2024-05-02-Phone.zip").deviceName)
        assertNull(byName.getValue("backup2024-05-01.zip").deviceName)
        assertEquals(1024L, byName.getValue("backup2024-05-01.zip").size)
        assertEquals(rfc1123Millis("Wed, 01 May 2024 00:00:00 GMT"), byName.getValue("backup2024-05-01.zip").lastModify)
        assertTrue("目录项应被识别为目录", files.any { it.isDir && it.displayName == "backup-dir" })
        assertTrue("非 backup*.zip 不应进入版本列表", backups.none { it.name == "other.zip" })
    }

    @Test
    fun `checkOrThrow preserves HTTP status classification and network classification`() {
        server.handler = { exchange, _ ->
            exchange.respond(401, "no", contentType = "text/plain")
        }
        val unauthorized = expectFailure {
            WebDav(server.rootUrl, auth, client).checkOrThrow()
        }
        assertTrue(unauthorized is WebDavHttpException)
        val unauthorizedHttp = unauthorized as WebDavHttpException
        assertEquals(401, unauthorizedHttp.statusCode)
        assertEquals(WebDavErrorType.AUTHENTICATION, unauthorizedHttp.errorType)

        server.handler = { exchange, _ ->
            exchange.respond(503, "", contentType = "")
        }
        val serverError = expectFailure {
            WebDav(server.rootUrl, auth, client).checkOrThrow()
        }
        assertTrue(serverError is WebDavHttpException)
        val serverHttp = serverError as WebDavHttpException
        assertEquals(503, serverHttp.statusCode)
        assertEquals(WebDavErrorType.SERVER, serverHttp.errorType)

        val unusedPort = ServerSocket(0).use { it.localPort }
        val network = expectFailure {
            WebDav("http://127.0.0.1:$unusedPort/dav/legado/", auth, client).checkOrThrow()
        }
        assertTrue(network is WebDavNetworkException)
        val networkError = network as WebDavNetworkException
        assertNull(networkError.statusCode)
        assertEquals(WebDavErrorType.NETWORK, networkError.errorType)
    }

    @Test
    fun `makeAsDir creates missing directory and propagates creation failure as false`() {
        var mkcolStatus = 201
        server.handler = { exchange, _ ->
            when (exchange.requestMethod) {
                "PROPFIND" -> exchange.respond(404, "", contentType = "")
                "MKCOL" -> exchange.respond(mkcolStatus, "", contentType = "")
                else -> exchange.respond(405)
            }
        }
        val webDav = WebDav(server.rootUrl, auth, client)

        assertTrue(runBlocking { webDav.makeAsDir() })
        assertEquals(listOf("PROPFIND", "MKCOL"), server.requests.map { it.method })

        server.requests.clear()
        mkcolStatus = 403
        assertFalse(runBlocking { webDav.makeAsDir() })
        assertEquals(listOf("PROPFIND", "MKCOL"), server.requests.map { it.method })

        // 已存在：只发 PROPFIND，不发 MKCOL。
        server.requests.clear()
        server.handler = { exchange, _ -> exchange.respond(207, "", contentType = "") }
        assertTrue(runBlocking { webDav.makeAsDir() })
        assertEquals(listOf("PROPFIND"), server.requests.map { it.method })
    }

    @Test
    fun `delete treats missing target as idempotent success and reports server failure`() {
        val webDav = WebDav(server.url("backup2026-12-18.zip"), auth, client)

        server.handler = { exchange, _ -> exchange.respond(404, "", contentType = "") }
        assertTrue(runBlocking { webDav.delete() })

        server.handler = { exchange, _ -> exchange.respond(204, "", contentType = "") }
        assertTrue(runBlocking { webDav.delete() })

        server.handler = { exchange, _ -> exchange.respond(500, "error", contentType = "text/plain") }
        assertFalse(runBlocking { webDav.delete() })
    }

    @Test
    fun `downloadTo reports real download byte progress`() {
        val payload = ByteArray(200_000) { (it % 200).toByte() }
        server.handler = { exchange, _ ->
            exchange.responseHeaders.set("Content-Type", "application/zip")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
            exchange.close()
        }
        val target = tempFolder.newFile("restored.zip")
        val progress = CopyOnWriteArrayList<WebDavRestoreProgress>()

        runBlocking {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .downloadTo(target.absolutePath, true) { progress += it }
        }

        assertTrue(target.readBytes().contentEquals(payload))
        val downloading = progress.filter { it.stage == WebDavRestoreStage.Downloading }
        assertEquals(0L, downloading.first().bytesReceived)
        assertTrue(downloading.any { it.bytesReceived in 1 until payload.size.toLong() })
        assertTrue(downloading.zipWithNext().all { (a, b) -> b.bytesReceived >= a.bytesReceived })
        assertEquals(payload.size.toLong(), downloading.last().bytesReceived)
        assertEquals(payload.size.toLong(), downloading.last().totalBytes)
    }

    private fun checkFor(status: Int): Boolean {
        server.handler = { exchange, _ -> exchange.respond(status, "", contentType = "") }
        return runBlocking { WebDav(server.rootUrl, auth, client).check() }
    }

    private fun rfc1123Millis(value: String): Long =
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()

    private fun expectFailure(block: suspend () -> Unit): Throwable {
        val result = runCatching { runBlocking { block() } }
        return requireNotNull(result.exceptionOrNull()) { "Expected WebDavException but call succeeded" }
    }

    private companion object {
        val MULTISTATUS = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/dav/legado/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>legado</d:displayname>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/backup.zip</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>backup.zip</d:displayname>
                    <d:getcontentlength>2048</d:getcontentlength>
                    <d:getlastmodified>Mon, 01 Jan 2024 00:00:00 GMT</d:getlastmodified>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/backup2024-05-01.zip</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>backup2024-05-01.zip</d:displayname>
                    <d:getcontentlength>1024</d:getcontentlength>
                    <d:getlastmodified>Wed, 01 May 2024 00:00:00 GMT</d:getlastmodified>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/backup2024-05-02-Phone.zip</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>backup2024-05-02-Phone.zip</d:displayname>
                    <d:getcontentlength>4096</d:getcontentlength>
                    <d:getlastmodified>Thu, 02 May 2024 00:00:00 GMT</d:getlastmodified>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/backup-legacy.zip</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>backup-legacy.zip</d:displayname>
                    <d:getcontentlength>512</d:getcontentlength>
                    <d:getlastmodified>Tue, 30 Apr 2024 00:00:00 GMT</d:getlastmodified>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/backup-dir/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>backup-dir</d:displayname>
                    <d:resourcetype><d:collection/></d:resourcetype>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:response>
                <d:href>/dav/legado/other.zip</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>other.zip</d:displayname>
                    <d:getcontentlength>100</d:getcontentlength>
                    <d:resourcetype/>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()
    }
}
