package io.legado.app.lib.webdav

/**
 * WebDAV 失败分类，供调用方区分鉴权、限流、服务端/网络等错误；
 * 是否值得自动重试也由分类决定（网络、429、5xx 才重试；429 最终是否重试由上传循环按 Retry-After 判断）。
 */
enum class WebDavErrorType {
    AUTHENTICATION,
    ACCESS_DENIED,
    NOT_FOUND,
    CONFLICT,
    RATE_LIMITED,
    CLIENT,
    SERVER,
    NETWORK,
    PROTOCOL,
    UNKNOWN;

    val isRetryable: Boolean
        get() = this == NETWORK || this == RATE_LIMITED || this == SERVER
}

open class WebDavException(
    msg: String,
    val statusCode: Int? = null,
    val errorType: WebDavErrorType = WebDavErrorType.UNKNOWN,
    cause: Throwable? = null,
) : Exception(msg, cause) {

    override fun fillInStackTrace(): Throwable {
        return this
    }

}

/** 服务端返回了非 2xx 的 HTTP 状态码。 */
class WebDavHttpException(
    message: String,
    statusCode: Int,
    errorType: WebDavErrorType = webDavErrorTypeForStatus(statusCode),
    /** 服务器通过 Retry-After 明确给出的等待毫秒数；没有该头时为 null。 */
    val retryAfterMillis: Long? = null,
) : WebDavException(message, statusCode, errorType) {
    /** 与参考实现一致的短别名；等价于 [statusCode]。 */
    val code: Int get() = statusCode ?: 0

    /** 兼容 `WebDavHttpException(code, message)` 的构造习惯。 */
    constructor(statusCode: Int, message: String) : this(
        message = message,
        statusCode = statusCode,
        errorType = webDavErrorTypeForStatus(statusCode),
    )
}

/** 连接/读写超时、DNS、连接被拒等 IO 失败。 */
class WebDavNetworkException(
    message: String,
    cause: Throwable,
) : WebDavException(message, null, WebDavErrorType.NETWORK, cause)

class ObjectNotFoundException(
    msg: String,
    statusCode: Int? = 404,
) : WebDavException(msg, statusCode, WebDavErrorType.NOT_FOUND)

/** URL 缺失/无法解析成 HTTP(S) 地址。 */
class WebDavInvalidUrlException(msg: String) :
    WebDavException(msg, null, WebDavErrorType.PROTOCOL)

internal fun webDavErrorTypeForStatus(statusCode: Int): WebDavErrorType = when {
    statusCode == 401 -> WebDavErrorType.AUTHENTICATION
    statusCode == 403 -> WebDavErrorType.ACCESS_DENIED
    statusCode == 404 || statusCode == 410 -> WebDavErrorType.NOT_FOUND
    statusCode == 409 -> WebDavErrorType.CONFLICT
    statusCode == 429 -> WebDavErrorType.RATE_LIMITED
    statusCode in 500..599 -> WebDavErrorType.SERVER
    statusCode in 400..499 -> WebDavErrorType.CLIENT
    else -> WebDavErrorType.PROTOCOL
}

internal fun webDavHttpErrorMessage(
    statusCode: Int,
    errorType: WebDavErrorType,
    detail: String? = null,
): String {
    val base = when (errorType) {
        WebDavErrorType.AUTHENTICATION -> "WebDAV 鉴权失败($statusCode)：账号或密码无效"
        WebDavErrorType.ACCESS_DENIED -> "WebDAV 拒绝访问($statusCode)：账号无此路径权限"
        WebDavErrorType.NOT_FOUND ->
            "WebDAV 路径不存在($statusCode)：请检查地址/目录；OpenList/AList 还需检查用户「基础路径」" +
                "与存储挂载路径是否一致"
        WebDavErrorType.CONFLICT -> "WebDAV 路径冲突($statusCode)：上级目录可能不存在"
        WebDavErrorType.RATE_LIMITED ->
            "WebDAV 请求受限($statusCode)：请求过于频繁，或账号密码连续错误触发临时锁定。" +
                "请先确认账号密码正确，等待约 5 分钟后重试；期间不要反复测试，否则可能延长锁定"
        WebDavErrorType.SERVER -> "WebDAV 服务器错误($statusCode)，请稍后重试"
        WebDavErrorType.CLIENT -> "WebDAV 请求被拒绝($statusCode)"
        WebDavErrorType.NETWORK -> "WebDAV 网络错误"
        WebDavErrorType.PROTOCOL -> "WebDAV 响应异常($statusCode)"
        WebDavErrorType.UNKNOWN -> "WebDAV 请求失败($statusCode)"
    }
    return if (detail.isNullOrBlank()) base else "$base：$detail"
}
