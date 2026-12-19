package io.legado.app.lib.webdav

import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavBackupStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * WebDav 上传的真实字节进度、有限重试、退避、错误分类与取消传播。
 * 使用 JDK HttpServer，不新增测试依赖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class WebDavUploadTest {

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
    fun `upload reports monotonic real byte progress and raw request content`() {
        val payload = ByteArray(40_000) { (it % 251).toByte() }
        server.handler = { exchange, _ -> exchange.respond(201, "", contentType = "") }
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()
        val file = uploadFile(payload)

        runBlocking {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(file, retryDelayMillis = 0L, onProgress = { progress += it })
        }

        val request = server.requests.single()
        assertEquals("PUT", request.method)
        assertEquals("/dav/legado/backup2026-12-18.zip", request.path)
        assertArrayEquals(payload, request.body)
        assertTrue(request.authorization?.startsWith("Basic ") == true)
        assertTrue(request.contentType?.startsWith("application/octet-stream") == true)

        val uploading = progress.filter { it.stage == WebDavBackupStage.UPLOADING }
        assertEquals(0L, uploading.first().bytesSent)
        assertTrue("应收到中间字节进度", uploading.any { it.bytesSent in 1 until payload.size.toLong() })
        assertTrue("进度不得回退", uploading.zipWithNext().all { (a, b) -> b.bytesSent >= a.bytesSent })
        val last = uploading.last()
        assertEquals(payload.size.toLong(), last.bytesSent)
        assertEquals(payload.size.toLong(), last.totalBytes)
        assertEquals(1, last.attempt)
        assertEquals(3, last.maxAttempts)
        assertTrue(progress.none { it.stage == WebDavBackupStage.RETRYING })
    }

    @Test
    fun `upload retries 5xx with exponential backoff and reports retrying stage`() {
        var attempts = 0
        server.handler = { exchange, _ ->
            attempts++
            if (attempts < 3) exchange.respond(503, "<error/>") else exchange.respond(201, "")
        }
        val payload = ByteArray(12_000) { 7 }
        val file = uploadFile(payload)
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()

        val startedAt = System.nanoTime()
        runBlocking {
            WebDav(server.url("backup2026-12-18.zip"), auth, client).upload(
                file,
                retryDelayMillis = 25L,
                onProgress = { progress += it },
            )
        }
        val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000L

        assertEquals(3, server.requestsWith("PUT").size)
        assertTrue(server.requests.all { it.body.contentEquals(payload) })
        val retrying = progress.filter { it.stage == WebDavBackupStage.RETRYING }
        assertEquals(listOf(2, 3), retrying.map { it.attempt })
        assertTrue(retrying.all { it.maxAttempts == 3 })
        assertTrue(
            progress.any {
                it.stage == WebDavBackupStage.UPLOADING &&
                    it.attempt == 3 &&
                    it.bytesSent == payload.size.toLong()
            }
        )
        // 第一次退避 25ms，第二次 50ms；给调度留余量但必须明显大于单次退避。
        assertTrue("expected backoff >= 55ms, was $elapsedMillis", elapsedMillis >= 55L)
    }

    @Test
    fun `upload retries 429 with Retry-After and succeeds`() {
        var attempts = 0
        server.handler = { exchange, _ ->
            attempts++
            if (attempts == 1) {
                exchange.respond(
                    429,
                    "slow down",
                    contentType = "text/plain",
                    headers = mapOf("Retry-After" to "0"),
                )
            } else {
                exchange.respond(201, "", contentType = "")
            }
        }
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()

        runBlocking {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(ByteArray(512)), retryDelayMillis = 0L) { progress += it }
        }

        assertEquals(2, server.requestsWith("PUT").size)
        assertEquals(listOf(2), progress.filter { it.stage == WebDavBackupStage.RETRYING }.map { it.attempt })
    }

    @Test
    fun `upload does not retry 429 without Retry-After to avoid extending OpenList lockout`() {
        server.handler = { exchange, _ ->
            exchange.respond(429, "", contentType = "")
        }

        val error = expectFailure {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(ByteArray(512)), retryDelayMillis = 0L)
        }

        assertTrue(error is WebDavHttpException)
        val http = error as WebDavHttpException
        assertEquals(429, http.statusCode)
        assertEquals(WebDavErrorType.RATE_LIMITED, http.errorType)
        assertEquals(1, server.requestsWith("PUT").size)
        assertTrue(http.localizedMessage.orEmpty().contains("5 分钟"))
        assertTrue(http.localizedMessage.orEmpty().contains("延长锁定"))
    }

    @Test
    fun `upload does not retry authentication failure and exposes status classification`() {
        server.handler = { exchange, _ ->
            exchange.respond(401, "unauthorized", contentType = "text/plain")
        }

        val error = expectFailure {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(ByteArray(128)), maxAttempts = 3, retryDelayMillis = 0L)
        }

        assertTrue(error is WebDavHttpException)
        val http = error as WebDavHttpException
        assertEquals(401, http.statusCode)
        assertEquals(WebDavErrorType.AUTHENTICATION, http.errorType)
        assertFalse(http.errorType.isRetryable)
        assertEquals(1, server.requests.size)
        assertTrue(http.localizedMessage.orEmpty().contains("401"))
    }

    @Test
    fun `upload does not retry forbidden or not found`() {
        server.handler = { exchange, _ ->
            exchange.respond(403, "forbidden", contentType = "text/plain")
        }
        val forbidden = expectFailure {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(ByteArray(32)), maxAttempts = 3, retryDelayMillis = 0L)
        }
        assertTrue(forbidden is WebDavHttpException)
        val forbiddenHttp = forbidden as WebDavHttpException
        assertEquals(403, forbiddenHttp.statusCode)
        assertEquals(WebDavErrorType.ACCESS_DENIED, forbiddenHttp.errorType)
        assertEquals(1, server.requestsWith("PUT").size)

        server.requests.clear()
        server.handler = { exchange, _ ->
            exchange.respond(404, "missing", contentType = "text/plain")
        }
        val notFound = expectFailure {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(ByteArray(32)), maxAttempts = 3, retryDelayMillis = 0L)
        }
        assertTrue(notFound is ObjectNotFoundException)
        val notFoundError = notFound as ObjectNotFoundException
        assertEquals(404, notFoundError.statusCode)
        assertEquals(WebDavErrorType.NOT_FOUND, notFoundError.errorType)
        assertEquals(1, server.requestsWith("PUT").size)
    }

    @Test
    fun `upload stops after max attempts on persistent server error`() {
        server.handler = { exchange, _ ->
            exchange.respond(500, "boom", contentType = "text/plain")
        }
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()

        val error = expectFailure {
            WebDav(server.url("backup2026-12-18.zip"), auth, client).upload(
                uploadFile(ByteArray(256)),
                maxAttempts = 3,
                retryDelayMillis = 0L,
                onProgress = { progress += it },
            )
        }

        assertTrue(error is WebDavHttpException)
        val http = error as WebDavHttpException
        assertEquals(500, http.statusCode)
        assertEquals(WebDavErrorType.SERVER, http.errorType)
        assertTrue(http.errorType.isRetryable)
        assertEquals(3, server.requestsWith("PUT").size)
        assertEquals(listOf(2, 3), progress.filter { it.stage == WebDavBackupStage.RETRYING }.map { it.attempt })
        assertEquals(listOf(1, 2, 3), progress.filter { it.stage == WebDavBackupStage.UPLOADING }.map { it.attempt }.distinct())
    }

    @Test
    fun `upload retries network failure and classifies it as retryable network error`() {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val webDav = WebDav("http://127.0.0.1:$unusedPort/backup2026-12-18.zip", auth, client)
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()

        val error = expectFailure {
            webDav.upload(
                uploadFile(ByteArray(64)),
                maxAttempts = 3,
                retryDelayMillis = 0L,
                onProgress = { progress += it },
            )
        }

        assertTrue(error is WebDavNetworkException)
        val network = error as WebDavNetworkException
        assertNull(network.statusCode)
        assertEquals(WebDavErrorType.NETWORK, network.errorType)
        assertTrue(network.errorType.isRetryable)
        assertTrue(network.localizedMessage.orEmpty().contains("网络"))
        assertEquals(listOf(2, 3), progress.filter { it.stage == WebDavBackupStage.RETRYING }.map { it.attempt })
    }

    @Test
    fun `upload recovers when connection drops before first two responses`() {
        var attempts = 0
        server.handler = { exchange, _ ->
            attempts++
            if (attempts < 3) {
                // 不发送响应头直接断开 -> 客户端得到 EOF/IOException，应被当作网络错误重试。
                exchange.close()
            } else {
                exchange.respond(201, "", contentType = "")
            }
        }
        val payload = ByteArray(2048) { 3 }
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()

        runBlocking {
            WebDav(server.url("backup2026-12-18.zip"), auth, client)
                .upload(uploadFile(payload), retryDelayMillis = 0L) { progress += it }
        }

        assertEquals(3, server.requestsWith("PUT").size)
        assertEquals(listOf(2, 3), progress.filter { it.stage == WebDavBackupStage.RETRYING }.map { it.attempt })
        assertTrue(server.requestsWith("PUT").all { it.body.contentEquals(payload) })
    }

    @Test
    fun `cancelling coroutine aborts in-flight upload without retry`() {
        val requestArrived = CountDownLatch(1)
        val releaseHandler = CountDownLatch(1)
        server.handler = { exchange, _ ->
            requestArrived.countDown()
            releaseHandler.await(10, TimeUnit.SECONDS)
            runCatching { exchange.respond(201, "") }
        }
        val file = uploadFile(ByteArray(4096) { 5 })
        val progress = CopyOnWriteArrayList<WebDavBackupProgress>()
        val cancellation = AtomicReference<Throwable?>()

        try {
            runBlocking {
                val job = launch(Dispatchers.Default) {
                    try {
                        WebDav(server.url("backup2026-12-18.zip"), auth, client).upload(
                            file,
                            maxAttempts = 3,
                            retryDelayMillis = 0L,
                            onProgress = { progress += it },
                        )
                    } catch (e: CancellationException) {
                        cancellation.set(e)
                        throw e
                    }
                }
                assertTrue("请求应到达服务端", requestArrived.await(5, TimeUnit.SECONDS))
                withTimeout(5_000L) { job.cancelAndJoin() }
                assertTrue(job.isCancelled)
            }
        } finally {
            releaseHandler.countDown()
        }

        assertTrue("取消应以 CancellationException 传播", cancellation.get() is CancellationException)
        assertTrue("取消后不得进入重试", progress.none { it.stage == WebDavBackupStage.RETRYING })
        assertEquals(1, server.requests.size)
    }

    private fun uploadFile(payload: ByteArray): File =
        tempFolder.newFile("backup-${System.nanoTime()}.zip").apply { writeBytes(payload) }

    private fun expectFailure(block: suspend () -> Unit): Throwable {
        val result = runCatching { runBlocking { block() } }
        return requireNotNull(result.exceptionOrNull()) { "Expected WebDavException but upload succeeded" }
    }
}
