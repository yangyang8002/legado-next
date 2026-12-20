package io.legado.app.lib.webdav

import android.annotation.SuppressLint
import android.net.Uri
import io.legado.app.constant.AppLog
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.model.WebDavRestoreStage
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.http.text
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.model.analyzeRule.CustomUrl
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.findNS
import io.legado.app.utils.findNSPrefix
import io.legado.app.utils.printOnDebug
import io.legado.app.utils.toRequestBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import org.intellij.lang.annotations.Language
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.net.MalformedURLException
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

@Suppress("unused", "MemberVisibilityCanBePrivate")
open class WebDav(
    val path: String,
    val authorization: Authorization,
    private val baseClient: OkHttpClient? = null,
) {
    companion object {

        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_RETRY_DELAY_MILLIS = 500L

        private const val MAX_RETRY_DELAY_MILLIS = 10_000L
        private const val MAX_RETRY_AFTER_MILLIS = 30_000L
        /** 大块读取减少小屏/低性能设备上的读写与进度回调次数；UI 端另有 WebDavProgressEmissionGate。 */
        private const val PROGRESS_BUFFER_SIZE = 64 * 1024
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private const val DEFAULT_CONTENT_TYPE = "application/octet-stream"

        fun fromPath(path: String): WebDav {
            val id = AnalyzeUrl(path).serverID ?: throw WebDavException("没有serverID")
            val authorization = Authorization(id)
            return WebDav(path, authorization)
        }

        @SuppressLint("DateTimeFormatter")
        private val dateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME

        // 指定返回哪些属性
        @Language("xml")
        private const val DIR =
            """<?xml version="1.0"?>
            <a:propfind xmlns:a="DAV:">
                <a:prop>
                    <a:displayname/>
                    <a:resourcetype/>
                    <a:getcontentlength/>
                    <a:creationdate/>
                    <a:getlastmodified/>
                    %s
                </a:prop>
            </a:propfind>"""

        @Language("xml")
        private const val EXISTS =
            """<?xml version="1.0"?>
            <propfind xmlns="DAV:">
               <prop>
                  <resourcetype />
               </prop>
            </propfind>"""
    }


    private val url: URL = URL(CustomUrl(path).getUrl())
    private val httpUrl: String? by lazy {
        val raw = url.toString()
            .replace("davs://", "https://")
            .replace("dav://", "http://")
        return@lazy kotlin.runCatching {
            URLEncoder.encode(raw, "UTF-8")
                .replace("+", "%20")
                .replace("%3A", ":")
                .replace("%2F", "/")
            raw.toHttpUrl().toString()
        }.getOrNull()
    }
    private val webDavClient by lazy {
        val authInterceptor = Interceptor { chain ->
            val request = chain.request()
            val authorizedRequest = if (shouldAttachAuthorization(request.url)) {
                request.newBuilder()
                    .header(authorization.name, authorization.data)
                    .build()
            } else {
                // 跨源重定向（如 CDN 预签名 URL）绝不能携带 Basic 凭据：即使上一跳请求
                // 或调用方留下了 Authorization，也在真正发包前显式剥掉。
                request.newBuilder()
                    .removeHeader(authorization.name)
                    .removeHeader("Authorization")
                    .build()
            }
            chain.proceed(authorizedRequest)
        }
        (baseClient ?: okHttpClient).newBuilder().run {
            // 备份列表、存在性与认证校验不能被 OkHttp 缓存：命中旧缓存会在断网或改密码后
            // 仍返回上一次的成功结果；下载备份也必须拿最新文件。
            cache(null)
            callTimeout(0, TimeUnit.SECONDS)
            // 只注册 network interceptor：每一跳重定向都会重新经过它，只对同源目标注入
            // 凭据；application interceptor 只在首跳前运行一次，无法约束后续跳转。
            addNetworkInterceptor(authInterceptor)
            build()
        }
    }
    /** davs://、dav:// 已归一为 https/http，鉴权同源判断必须以归一后的地址为准。 */
    private val originUrl: HttpUrl? by lazy {
        httpUrl?.let { runCatching { it.toHttpUrl() }.getOrNull() }
    }
    private val host: String?
        get() = originUrl?.host ?: url.host?.let {
            if (it.startsWith("[")) {
                it.substring(1, it.lastIndex)
            } else {
                it
            }
        }
    private val port: Int
        get() = originUrl?.port
            ?: url.port.takeIf { it != -1 }
            ?: if (url.protocol.equals("https", true) || url.protocol.equals("davs", true)) 443 else 80
    private val isHttpOrigin: Boolean
        get() = originUrl?.scheme?.equals("http", true) == true ||
            url.protocol.equals("http", true) ||
            url.protocol.equals("dav", true)

    /**
     * 仅对同源（同主机 + 同有效端口）请求附带 Basic 凭据；同主机 http -> https 默认端口
     * 的升级跳转除外。跨主机/跨端口重定向（如 OneDrive 跳到 CDN 预签名 URL）不带凭据。
     */
    private fun shouldAttachAuthorization(requestUrl: HttpUrl): Boolean {
        if (!requestUrl.host.equals(host, true)) return false
        if (requestUrl.port == port) return true
        return isHttpOrigin &&
            requestUrl.scheme.equals("https", true) &&
            requestUrl.port == 443
    }

    private fun decodeForPath(str: String): String {
        if (str.isEmpty()) return ""
        val result = StringBuilder(str.length / 3)
        var begin = 0
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c == '%' || c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F') {
                i++
                continue
            }
            if (i > begin) result.append(decodeSub(str, begin, i))
            result.append(c)
            begin = i + 1
            i++
        }
        if (begin < str.length) result.append(decodeSub(str, begin, str.length))
        return result.toString()
    }

    private fun decodeSub(str: String, begin: Int, end: Int): String =
        String(decodePercent(str.substring(begin, end).toByteArray(Charsets.ISO_8859_1)), Charsets.UTF_8)

    private fun decodePercent(bytes: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b == '%'.code) {
                if (i + 1 < bytes.size) {
                    val u = Character.digit((bytes[i + 1].toInt() and 0xFF).toChar(), 16)
                    if (u >= 0 && i + 2 < bytes.size) {
                        val l = Character.digit((bytes[i + 2].toInt() and 0xFF).toChar(), 16)
                        if (l >= 0) {
                            buffer.write((u shl 4) + l)
                            i += 3
                            continue
                        }
                    }
                }
                buffer.write(b)
            } else {
                buffer.write(b)
            }
            i++
        }
        return buffer.toByteArray()
    }

    /**
     * 获取当前url文件信息
     */
    @Throws(WebDavException::class)
    suspend fun getWebDavFile(): WebDavFile? {
        return propFindResponse(depth = 0)?.let {
            parseBody(it).firstOrNull()
        }
    }

    /**
     * 列出当前路径下的文件
     * @return 文件列表
     */
    @Throws(WebDavException::class)
    suspend fun listFiles(): List<WebDavFile> {
        propFindResponse()?.let { body ->
            return parseBody(body).filter {
                it.path != path
            }
        }
        return emptyList()
    }

    /**
     * @param propsList 指定列出文件的哪些属性
     */
    @Throws(WebDavException::class)
    private suspend fun propFindResponse(
        propsList: List<String> = emptyList(),
        depth: Int = 1
    ): String? {
        val requestProps = StringBuilder()
        for (p in propsList) {
            requestProps.append("<a:").append(p).append("/>\n")
        }
        val requestPropsStr: String = if (requestProps.toString().isEmpty()) {
            DIR.replace("%s", "")
        } else {
            String.format(DIR, requestProps.toString() + "\n")
        }
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav地址无效")
        return try {
            webDavClient.newCallResponse {
                url(url)
                addHeader("Depth", depth.toString())
                // 添加RequestBody对象，可以只返回的属性。如果设为null，则会返回全部属性
                // 注意：尽量手动指定需要返回的属性。若返回全部属性，可能后由于Prop.java里没有该属性名，而崩溃。
                val requestBody = requestPropsStr.toRequestBody(XML_MEDIA_TYPE)
                method("PROPFIND", requestBody)
            }.apply {
                checkResult(this)
            }.body.text()
        } catch (e: IOException) {
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        }
    }

    /**
     * 解析webDav返回的xml
     */
    private fun parseBody(s: String): List<WebDavFile> {
        val list = ArrayList<WebDavFile>()
        val document = kotlin.runCatching {
            Jsoup.parse(s, Parser.xmlParser())
        }.getOrElse {
            Jsoup.parse(s)
        }
        val ns = document.findNSPrefix("DAV:")
        val elements = document.findNS("response", ns)
        val urlStr = httpUrl ?: return list
        val baseUrl = NetworkUtils.getBaseUrl(urlStr)
        for (element in elements) {
            //依然是优化支持 caddy 自建的 WebDav ，其目录后缀都为“/”, 所以删除“/”的判定，不然无法获取该目录项
            val href = element.findNS("href", ns)[0].text()
            val hrefDecode = decodeForPath(href)
            val fileName = hrefDecode.removeSuffix("/").substringAfterLast("/")
            val webDavFile: WebDav
            try {
                val urlName = hrefDecode.ifEmpty {
                    url.file.replace("/", "")
                }
                val displayName = element
                    .findNS("displayname", ns)
                    .firstOrNull()?.text()?.takeIf { it.isNotEmpty() }
                    ?.let { decodeForPath(it) } ?: fileName
                val contentType = element
                    .findNS("getcontenttype", ns)
                    .firstOrNull()?.text().orEmpty()
                val resourceType = element
                    .findNS("resourcetype", ns)
                    .firstOrNull()?.html()?.trim().orEmpty()
                val size = kotlin.runCatching {
                    element.findNS("getcontentlength", ns)
                        .firstOrNull()?.text()?.toLong() ?: 0
                }.getOrDefault(0)
                val lastModify: Long = kotlin.runCatching {
                    element.findNS("getlastmodified", ns)
                        .firstOrNull()?.text()?.let {
                            ZonedDateTime.parse(it, dateTimeFormatter)
                                .toInstant().toEpochMilli()
                        }
                }.getOrNull() ?: 0
                var fullURL = NetworkUtils.getAbsoluteURL(baseUrl, hrefDecode)
                if (WebDavFile.isDir(contentType, resourceType) && !fullURL.endsWith("/")) {
                    fullURL += "/"
                }
                webDavFile = WebDavFile(
                    fullURL,
                    authorization,
                    displayName = displayName,
                    urlName = urlName,
                    size = size,
                    contentType = contentType,
                    resourceType = resourceType,
                    lastModify = lastModify,
                    baseClient = baseClient,
                )
                list.add(webDavFile)
            } catch (e: MalformedURLException) {
                e.printOnDebug()
            }
        }
        return list
    }

    /**
     * 文件是否存在（2xx=true，404/410=false）；网络/鉴权/服务端错误返回 false。
     * 需要区分失败原因时使用 [existsOrThrow]。
     */
    suspend fun exists(): Boolean {
        return try {
            existsOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 校验远端文件/目录是否存在：2xx 返回 true，404/410 返回 false，
     * 其他 HTTP/网络异常原样抛出（已分类的 [WebDavException]）。
     */
    @Throws(WebDavException::class)
    suspend fun existsOrThrow(): Boolean {
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav地址无效")
        return try {
            webDavClient.newCallResponse {
                url(url)
                addHeader("Depth", "0")
                method("PROPFIND", EXISTS.toRequestBody(XML_MEDIA_TYPE))
            }.use { response ->
                when {
                    response.isSuccessful -> true
                    response.code == 404 || response.code == 410 -> false
                    else -> {
                        checkResult(response)
                        false
                    }
                }
            }
        } catch (e: IOException) {
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        }
    }

    /**
     * 检查用户名密码与服务连通性
     *
     * 网络错误/5xx/429 一律返回 false，不能把连不上当作鉴权通过。
     * 404/410 表示配置目录尚未创建，但鉴权本身未必失败，返回 true 以便调用方继续
     * MKCOL（随后 [makeAsDirOrThrow] 的失败会被上层检查并抛出）。401/403/405/其他 4xx 返回 false。
     */
    suspend fun check(): Boolean {
        return try {
            checkOrThrow()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 严格校验认证与连通性并保留失败分类/状态码：
     * 2xx 与 404/410（目录待创建）通过；401/403/429/5xx/其他非成功状态抛
     * [WebDavHttpException]；IO 失败抛 [WebDavNetworkException]。
     */
    @Throws(WebDavException::class)
    suspend fun checkOrThrow() {
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav地址无效")
        try {
            webDavClient.newCallResponse {
                url(url)
                addHeader("Depth", "0")
                method("PROPFIND", EXISTS.toRequestBody(XML_MEDIA_TYPE))
            }.use { response ->
                when {
                    response.isSuccessful -> return
                    // 子目录尚未创建：允许调用方继续 MKCOL；真实创建失败由 makeAsDirOrThrow 报告。
                    response.code == 404 || response.code == 410 -> return
                    else -> checkResult(response)
                }
            }
        } catch (e: IOException) {
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        }
    }

    /**
     * 根据自己的URL，在远程处创建对应的文件夹
     * @return 是否创建成功（失败原因记录日志；需要原始分类请用 [makeAsDirOrThrow]）
     */
    suspend fun makeAsDir(): Boolean {
        return try {
            makeAsDirOrThrow()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("WebDav创建目录失败\n${e.localizedMessage}", e)
            false
        }
    }

    /**
     * 创建远端目录并保留原始 HTTP/网络异常：已存在直接返回；MKCOL 成功返回；
     * 405 表示已存在（再确认一次存在性）；其他失败抛分类后的异常。
     */
    @Throws(WebDavException::class)
    suspend fun makeAsDirOrThrow() {
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav地址无效")
        if (existsOrThrow()) return
        try {
            webDavClient.newCallResponse {
                url(url)
                method("MKCOL", null)
            }.use { response ->
                when {
                    response.isSuccessful -> return
                    // 部分服务端对已存在目录返回 405，此时以实际可访问为准。
                    response.code == 405 -> {
                        if (!existsOrThrow()) {
                            val errorType = webDavErrorTypeForStatus(405)
                            throw WebDavHttpException(
                                webDavHttpErrorMessage(405, errorType),
                                405,
                                errorType,
                            )
                        }
                    }
                    else -> checkResult(response)
                }
            }
        } catch (e: IOException) {
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        }
    }

    /**
     * 下载到本地
     * @param savedPath       本地的完整路径，包括最后的文件名
     * @param replaceExisting 是否替换本地的同名文件
     * @param onProgress      下载进度；bytesReceived/totalBytes 为真实字节（服务端未给长度时 totalBytes=0）
     */
    @Throws(WebDavException::class)
    suspend fun downloadTo(
        savedPath: String,
        replaceExisting: Boolean,
        onProgress: (WebDavRestoreProgress) -> Unit = {},
    ) {
        val file = File(savedPath)
        if (file.exists() && !replaceExisting) {
            return
        }
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav下载出错\nurl为空")
        var activeCall: Call? = null
        val response = webDavClient.newCallResponse(onCall = { activeCall = it }) {
            url(url)
        }
        // 读流期间的协程取消：cancel OkHttp Call 并关闭 response 让阻塞的 read 立即返回，
        // 而不是等读超时。
        val closeOnCancel = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                activeCall?.cancel()
                runCatching { response.close() }
            }
        }
        try {
            checkResult(response)
            val totalBytes = response.body.contentLength().let { if (it > 0L) it else 0L }
            onProgress(WebDavRestoreProgress(WebDavRestoreStage.Downloading, 0L, totalBytes))
            response.body.byteStream().use { input ->
                FileOutputStream(file).use { output ->
                    val buffer = ByteArray(PROGRESS_BUFFER_SIZE)
                    var received = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        onProgress(
                            WebDavRestoreProgress(
                                WebDavRestoreStage.Downloading,
                                received,
                                totalBytes,
                            )
                        )
                    }
                }
            }
        } catch (e: IOException) {
            // 协程取消时 close/cancel 会触发 IOException；此时必须继续抛 CancellationException。
            currentCoroutineContext().ensureActive()
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        } finally {
            closeOnCancel?.dispose()
            response.close()
        }
    }

    /**
     * 下载文件,返回ByteArray
     */
    @Throws(WebDavException::class)
    suspend fun download(): ByteArray {
        return downloadInputStream().use {
            it.readBytes()
        }
    }

    /**
     * 上传文件
     *
     * @param maxAttempts    最多尝试次数（含首次）；网络错误/429/5xx 会重试
     * @param retryDelayMillis 首次重试退避毫秒数，之后按 2 倍指数递增（上限 10s）
     * @param onProgress     真实字节进度与重试阶段（在 OkHttp 线程回调）
     */
    @Throws(WebDavException::class)
    suspend fun upload(
        localPath: String,
        contentType: String = DEFAULT_CONTENT_TYPE,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
        onProgress: (WebDavBackupProgress) -> Unit = {},
    ) {
        upload(File(localPath), contentType, maxAttempts, retryDelayMillis, onProgress)
    }

    @Throws(WebDavException::class)
    suspend fun upload(
        file: File,
        contentType: String = DEFAULT_CONTENT_TYPE,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
        onProgress: (WebDavBackupProgress) -> Unit = {},
    ) {
        if (!file.exists()) {
            throw WebDavException("文件不存在：${file.name}", errorType = WebDavErrorType.NOT_FOUND)
        }
        if (!file.isFile) {
            throw WebDavException("不是可上传的文件：${file.name}", errorType = WebDavErrorType.PROTOCOL)
        }
        val mediaType = contentType.toMediaType()
        val totalBytes = file.length()
        uploadWithRetry(totalBytes, maxAttempts, retryDelayMillis, onProgress) { onBytesSent ->
            ProgressRequestBody(file.asRequestBody(mediaType), onBytesSent)
        }
    }

    @Throws(WebDavException::class)
    suspend fun upload(
        byteArray: ByteArray,
        contentType: String = DEFAULT_CONTENT_TYPE,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
        onProgress: (WebDavBackupProgress) -> Unit = {},
    ) {
        val mediaType = contentType.toMediaType()
        uploadWithRetry(byteArray.size.toLong(), maxAttempts, retryDelayMillis, onProgress) { onBytesSent ->
            ProgressRequestBody(byteArray.toRequestBody(mediaType), onBytesSent)
        }
    }

    @Throws(WebDavException::class)
    suspend fun upload(
        uri: Uri,
        contentType: String = DEFAULT_CONTENT_TYPE,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
        onProgress: (WebDavBackupProgress) -> Unit = {},
    ) {
        val mediaType = contentType.toMediaType()
        uploadWithRetry(0L, maxAttempts, retryDelayMillis, onProgress) { onBytesSent ->
            ProgressRequestBody(uri.toRequestBody(mediaType), onBytesSent)
        }
    }

    /**
     * 所有上传入口共用的有限重试实现：网络 IO 与 HTTP 5xx 会指数退避重试；
     * HTTP 429 只有在服务器明确返回 Retry-After 时才按该间隔重试，没有 Retry-After 则立即抛出。
     * 这是为了避免 OpenList/AList 登录失败锁定期的 429：每次 429 请求都会把约 5 分钟锁定再延长，
     * 盲目重试只会让账号更久无法使用。401/403/404/409 等其余 4xx 同样立即抛出。
     * 每次重试前先回调 RETRYING 再退避，响应成功后回调一次最终 UPLOADING(bytesSent=totalBytes)。
     */
    private suspend fun uploadWithRetry(
        totalBytes: Long,
        maxAttempts: Int,
        retryDelayMillis: Long,
        onProgress: (WebDavBackupProgress) -> Unit,
        bodyFactory: (onBytesSent: (Long) -> Unit) -> RequestBody,
    ) {
        val url = httpUrl ?: throw WebDavInvalidUrlException("url不能为空")
        val attempts = maxAttempts.coerceAtLeast(1)
        val delayBaseMillis = retryDelayMillis.coerceAtLeast(0L)
        var lastError: WebDavException? = null
        for (attempt in 1..attempts) {
            currentCoroutineContext().ensureActive()
            onProgress(
                WebDavBackupProgress(
                    stage = WebDavBackupStage.UPLOADING,
                    bytesSent = 0L,
                    totalBytes = totalBytes,
                    attempt = attempt,
                    maxAttempts = attempts,
                )
            )
            var lastReportedBytes = -1L
            var sentBytes = 0L
            var retryAfterOverrideMillis: Long? = null
            try {
                val body = bodyFactory { rawSent ->
                    val sent = if (totalBytes > 0L) rawSent.coerceAtMost(totalBytes) else rawSent
                    sentBytes = sent
                    if (sent > lastReportedBytes) {
                        lastReportedBytes = sent
                        onProgress(
                            WebDavBackupProgress(
                                stage = WebDavBackupStage.UPLOADING,
                                bytesSent = sent,
                                totalBytes = totalBytes,
                                attempt = attempt,
                                maxAttempts = attempts,
                            )
                        )
                    }
                }
                webDavClient.newCallResponse {
                    url(url)
                    put(body)
                }.use { response ->
                    checkResult(response)
                }
                val finalSent = if (totalBytes > 0L) totalBytes else sentBytes
                onProgress(
                    WebDavBackupProgress(
                        stage = WebDavBackupStage.UPLOADING,
                        bytesSent = finalSent,
                        totalBytes = totalBytes,
                        attempt = attempt,
                        maxAttempts = attempts,
                    )
                )
                return
            } catch (e: CancellationException) {
                // 取消必须原样向上传播，既不能重试也不能包装成失败。
                throw e
            } catch (e: IOException) {
                val failure = WebDavNetworkException(
                    message = "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                    cause = e,
                )
                lastError = failure
                if (attempt >= attempts) throw failure
            } catch (e: WebDavException) {
                lastError = e
                if (e is WebDavHttpException && e.statusCode == 429) {
                    val retryAfter = e.retryAfterMillis
                    if (retryAfter == null || attempt >= attempts) throw e
                    retryAfterOverrideMillis = retryAfter.coerceIn(0L, MAX_RETRY_AFTER_MILLIS)
                } else if (attempt >= attempts || !e.errorType.isRetryable) {
                    throw e
                }
            } catch (e: Exception) {
                val failure = WebDavException(
                    msg = "WebDav上传失败：${e.localizedMessage ?: e.javaClass.simpleName}",
                    errorType = WebDavErrorType.UNKNOWN,
                    cause = e,
                )
                lastError = failure
                throw failure
            }
            onProgress(
                WebDavBackupProgress(
                    stage = WebDavBackupStage.RETRYING,
                    bytesSent = 0L,
                    totalBytes = totalBytes,
                    attempt = attempt + 1,
                    maxAttempts = attempts,
                )
            )
            val retryDelay = retryAfterOverrideMillis
            if (retryDelay != null) {
                if (retryDelay > 0L) delay(retryDelay)
            } else if (delayBaseMillis > 0L) {
                delay(backoffDelayMillis(delayBaseMillis, attempt))
            }
        }
        throw lastError ?: WebDavException("WebDav上传失败", errorType = WebDavErrorType.UNKNOWN)
    }

    private fun backoffDelayMillis(baseMillis: Long, failedAttempt: Int): Long {
        val boundedBase = baseMillis.coerceIn(0L, MAX_RETRY_DELAY_MILLIS)
        val shift = (failedAttempt - 1).coerceIn(0, 10)
        return (boundedBase * (1L shl shift)).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
    }

    @Throws(WebDavException::class)
    suspend fun downloadInputStream(): InputStream {
        val url = httpUrl ?: throw WebDavInvalidUrlException("WebDav下载出错\nurl为空")
        val response = try {
            webDavClient.newCallResponse {
                url(url)
            }
        } catch (e: IOException) {
            throw WebDavNetworkException(
                "WebDAV 网络错误：${e.localizedMessage ?: e.javaClass.simpleName}",
                e,
            )
        }
        try {
            checkResult(response)
        } catch (e: Throwable) {
            response.close()
            throw e
        }
        return response.body.byteStream()
    }

    /**
     * 移除文件/文件夹。幂等：远端原本不存在（404/410）也返回 true；
     * 401/403/网络/5xx 等返回 false。协程取消原样抛出。
     */
    suspend fun delete(): Boolean {
        val url = httpUrl ?: return false
        return try {
            webDavClient.newCallResponse {
                url(url)
                method("DELETE", null)
            }.use { response ->
                when {
                    response.isSuccessful -> true
                    response.code == 404 || response.code == 410 -> true
                    else -> {
                        AppLog.put("WebDav删除失败\n${response.code}:${response.message}")
                        false
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("WebDav删除失败\n${e.localizedMessage}", e)
            false
        }
    }

    /**
     * 检测返回结果是否正确
     */
    private fun checkResult(response: Response) {
        if (response.isSuccessful) return
        val code = response.code
        val body = runCatching { response.body.string() }.getOrDefault("")
        if (code == 401) {
            val headers = response.headers("WWW-Authenticate")
            val supportBasicAuth = headers.any {
                it.startsWith("Basic", ignoreCase = true)
            }
            if (headers.isNotEmpty() && !supportBasicAuth) {
                AppLog.put("服务器不支持BasicAuth认证")
            }
        }
        val (serverException, serverMessage) = parseServerErrorDocument(body)
        val errorType = webDavErrorTypeForStatus(code)
        val message = webDavHttpErrorMessage(code, errorType, serverMessage)
        // 只支持 Retry-After 的秒数形式；HTTP-date 等其他格式交给调用方按普通 429 处理。
        val retryAfterMillis = response.header("Retry-After")
            ?.trim()
            ?.toLongOrNull()
            ?.let { seconds -> (seconds * 1000L).coerceAtLeast(0L) }
        if (serverException == "ObjectNotFound" || errorType == WebDavErrorType.NOT_FOUND) {
            throw ObjectNotFoundException(message, code)
        }
        throw WebDavHttpException(message, code, errorType, retryAfterMillis)
    }

    private fun parseServerErrorDocument(body: String): Pair<String?, String?> {
        if (body.isBlank()) return null to null
        val document = runCatching { Jsoup.parse(body) }.getOrNull() ?: return null to null
        val exception = document.getElementsByTag("s:exception").firstOrNull()?.text()
            ?.takeIf { it.isNotBlank() }
        val message = document.getElementsByTag("s:message").firstOrNull()?.text()
            ?.takeIf { it.isNotBlank() }
        return exception to message
    }

    /**
     * 包装真实 [RequestBody]，在字节写入底层 sink 时统计进度。
     * contentLength/type 均委托原 body，不改变 PUT 内容，也不会生成 multipart 包装。
     */
    private class ProgressRequestBody(
        private val delegate: RequestBody,
        private val onProgress: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = delegate.contentType()
        override fun contentLength() = delegate.contentLength()
        override fun isOneShot() = delegate.isOneShot()

        override fun writeTo(sink: BufferedSink) {
            val countingSink = object : ForwardingSink(sink) {
                private var written = 0L

                override fun write(source: Buffer, byteCount: Long) {
                    super.write(source, byteCount)
                    written += byteCount
                    onProgress(written)
                }
            }
            val bufferedSink = countingSink.buffer()
            delegate.writeTo(bufferedSink)
            bufferedSink.flush()
        }
    }

}
