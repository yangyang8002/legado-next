package io.legado.app.lib.webdav

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 测试用最小 WebDAV 服务端：JDK 自带 HttpServer，不引入 MockWebServer 依赖。
 *
 * 每个请求先完整读出 request body 并记录，再交给 [handler] 决定响应；
 * 因此可同时断言方法、路径、Content-Type、Authorization 与上传字节。
 */
internal class WebDavTestServer : AutoCloseable {

    data class RecordedRequest(
        val method: String,
        val path: String,
        val contentType: String?,
        val authorization: String?,
        val depth: String?,
        val body: ByteArray,
    )

    val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile
    var handler: (HttpExchange, ByteArray) -> Unit = { exchange, _ ->
        exchange.respond(404)
    }

    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "webdav-test-server").apply { isDaemon = true }
    }
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    init {
        server.executor = executor
        server.createContext("/") { exchange ->
            try {
                val body = exchange.requestBody.use { it.readBytes() }
                requests += RecordedRequest(
                    method = exchange.requestMethod,
                    path = exchange.requestURI.path,
                    contentType = exchange.requestHeaders.getFirst("Content-Type"),
                    authorization = exchange.requestHeaders.getFirst("Authorization"),
                    depth = exchange.requestHeaders.getFirst("Depth"),
                    body = body,
                )
                handler(exchange, body)
            } catch (_: Throwable) {
                runCatching { exchange.close() }
            }
        }
        server.start()
    }

    val port: Int get() = server.address.port

    /** 与 AppWebDav 默认目录一致的根路径。 */
    val rootUrl: String get() = "http://127.0.0.1:$port/dav/legado/"

    fun url(fileName: String): String = rootUrl + fileName

    fun requestsWith(method: String): List<RecordedRequest> =
        requests.filter { it.method.equals(method, ignoreCase = true) }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }
}

internal fun HttpExchange.respond(
    code: Int,
    body: String = "",
    contentType: String = "application/xml; charset=utf-8",
    headers: Map<String, String> = emptyMap(),
) {
    headers.forEach { (name, value) -> responseHeaders.set(name, value) }
    if (contentType.isNotEmpty()) {
        responseHeaders.set("Content-Type", contentType)
    }
    val bytes = body.toByteArray(Charsets.UTF_8)
    if (bytes.isEmpty()) {
        sendResponseHeaders(code, -1)
        close()
    } else {
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
        close()
    }
}

internal fun newWebDavTestClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(2, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.SECONDS)
    .writeTimeout(5, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()
