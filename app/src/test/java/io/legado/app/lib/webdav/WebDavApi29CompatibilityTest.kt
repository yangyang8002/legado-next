package io.legado.app.lib.webdav

import io.legado.app.domain.model.WebDavBackupPolicy
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavBackupStage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Android 10 / 鸿蒙 4（API 29）上跑通基本 WebDAV 流程，并覆盖跨源 302 不泄漏凭据。
 * 代码仅使用 minSdk 26 已存在的 java.time 等 API，不依赖 API > 29 能力。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [29])
class WebDavApi29CompatibilityTest {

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
    fun `api29 check mkdir upload list and download flow works end to end`() {
        val payload = ByteArray(24_000) { (it % 113).toByte() }
        val backupName = "backup2026-12-18.zip"
        val backupPath = "/dav/legado/$backupName"
        var mkdirCalled = false
        val listXml = listXmlFor(backupName, payload.size.toLong())

        server.handler = { exchange, _ ->
            when (exchange.requestMethod) {
                "PROPFIND" -> {
                    val depth = exchange.requestHeaders.getFirst("Depth")
                    if (depth == "1" && exchange.requestURI.path == "/dav/legado/") {
                        exchange.respond(207, listXml, contentType = "application/xml; charset=utf-8")
                    } else {
                        // 目录/文件存在性由后续 MKCOL/PUT 流程覆盖；check() 对 404 放行。
                        exchange.respond(404, "", contentType = "")
                    }
                }

                "MKCOL" -> {
                    mkdirCalled = true
                    exchange.respond(201, "", contentType = "")
                }

                "PUT" -> {
                    if (exchange.requestURI.path != backupPath) {
                        exchange.respond(409, "", contentType = "")
                    } else {
                        exchange.respond(201, "", contentType = "")
                    }
                }

                "GET" -> {
                    if (exchange.requestURI.path != backupPath) {
                        exchange.respond(404, "", contentType = "")
                    } else {
                        exchange.responseHeaders.set("Content-Type", "application/zip")
                        exchange.sendResponseHeaders(200, payload.size.toLong())
                        exchange.responseBody.use { it.write(payload) }
                        exchange.close()
                    }
                }

                "DELETE" -> exchange.respond(204, "", contentType = "")
                else -> exchange.respond(405, "", contentType = "")
            }
        }

        val root = WebDav(server.rootUrl, auth, client)
        assertTrue(runBlocking { root.check() })
        assertTrue(runBlocking { root.makeAsDir() })
        assertTrue(mkdirCalled)

        val uploadFile = tempFolder.newFile("upload.zip").apply { writeBytes(payload) }
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()
        runBlocking {
            WebDav(server.url(backupName), auth, client).upload(
                uploadFile,
                retryDelayMillis = 0L,
                onProgress = { progress += it },
            )
        }
        assertEquals(payload.size.toLong(), progress.last { it.stage == WebDavBackupStage.UPLOADING }.bytesSent)
        assertArrayEquals(payload, server.requests.last { it.method == "PUT" }.body)

        val listed = runBlocking { WebDav(server.rootUrl, auth, client).listFiles() }
        val backup = listed
            .mapNotNull { WebDavBackupPolicy.toWebDavBackup(it.displayName, it.lastModify, it.size) }
            .single()
        assertEquals(backupName, backup.name)
        assertEquals(payload.size.toLong(), backup.size)

        val downloaded = runBlocking { WebDav(server.url(backupName), auth, client).download() }
        assertArrayEquals(payload, downloaded)
        assertTrue(server.requests.all { it.authorization?.startsWith("Basic ") == true })
    }

    @Test
    fun `api29 cross origin 302 redirect strips authorization and download still succeeds`() {
        val target = WebDavTestServer()
        try {
            val payload = "redirected-backup-content".toByteArray()
            server.handler = { exchange, _ ->
                exchange.respond(
                    302,
                    "",
                    contentType = "",
                    headers = mapOf("Location" to target.url("backup2026-12-18.zip")),
                )
            }
            target.handler = { exchange, _ ->
                exchange.responseHeaders.set("Content-Type", "application/zip")
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
                exchange.close()
            }

            val downloaded = runBlocking {
                WebDav(server.url("backup2026-12-18.zip"), auth, client).download()
            }

            assertArrayEquals(payload, downloaded)
            assertEquals(1, server.requests.size)
            assertEquals(1, target.requests.size)
            assertTrue(server.requests.single().authorization?.startsWith("Basic ") == true)
            // 下一跳到另一端口（不同源）时绝不能带 Basic 凭据，否则 CDN 预签名 URL 会 401。
            assertNull("跨端口/跨源重定向不得携带 Authorization", target.requests.single().authorization)
        } finally {
            target.close()
        }
    }

    private fun listXmlFor(name: String, size: Long): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <d:multistatus xmlns:d="DAV:">
          <d:response>
            <d:href>/dav/legado/$name</d:href>
            <d:propstat>
              <d:prop>
                <d:displayname>$name</d:displayname>
                <d:getcontentlength>$size</d:getcontentlength>
                <d:getlastmodified>Fri, 18 Dec 2026 00:00:00 GMT</d:getlastmodified>
                <d:resourcetype/>
              </d:prop>
              <d:status>HTTP/1.1 200 OK</d:status>
            </d:propstat>
          </d:response>
        </d:multistatus>
    """.trimIndent()

}
