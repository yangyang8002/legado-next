package io.legado.app.help

import android.net.Uri
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupPolicy
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.domain.model.WebDavRestoreStage
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.storage.Backup
import io.legado.app.help.storage.BackupRestoreLock
import io.legado.app.help.storage.Restore
import io.legado.app.lib.webdav.Authorization
import io.legado.app.lib.webdav.WebDav
import io.legado.app.lib.webdav.WebDavErrorType
import io.legado.app.lib.webdav.WebDavException
import io.legado.app.lib.webdav.WebDavFile
import io.legado.app.model.remote.RemoteBookWebDav
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.UrlUtil
import io.legado.app.utils.compress.ZipUtils
import io.legado.app.utils.fromJsonObject
import io.legado.app.utils.isJson
import io.legado.app.utils.normalizeFileName
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import splitties.init.appCtx
import org.koin.core.context.GlobalContext
import java.io.File

/**
 * WebDAV 配置就绪状态（本地配置 + 本次进程的网络初始化结果）。
 *
 * UI 只消费这个状态来开关「拉取/覆盖云端进度」这类入口，
 * 不再直接读一次性的 [AppWebDav.authorization]。
 */
sealed interface WebDavConfigState {
    /** 尚未取得过状态（App 刚启动，[AppWebDav.upConfig] 还没跑）。 */
    data object Idle : WebDavConfigState

    /** 本地没有账号或密码。 */
    data object Unconfigured : WebDavConfigState

    /** 有配置，正在做网络初始化（校验授权 + 建目录）。 */
    data object Preparing : WebDavConfigState

    /** 本次进程内初始化成功，可真正读写云端。 */
    data object Ready : WebDavConfigState

    /** 网络初始化失败（账号密码错、服务不支持 MKCOL、无网络等）。 */
    data class Failed(val message: String?) : WebDavConfigState
}

/**
 * webDav初始化会访问网络,不要放到主线程
 */
object AppWebDav {
    private val backupGateway by lazy { GlobalContext.get().get<BackupSettingsGateway>() }

    private const val defaultWebDavUrl = "https://dav.jianguoyun.com/dav/"
    private val bookProgressUrl get() = "${rootWebDavUrl}bookProgress/"
    private val exportsWebDavUrl get() = "${rootWebDavUrl}books/"
    private val bgWebDavUrl get() = "${rootWebDavUrl}background/"

    private val configMutex = Mutex()
    private var appliedConfig: AppliedWebDavConfig? = null

    /**
     * 云端配置（本地账号密码）的就绪状态，供 UI 观测。
     *
     * [upConfig] 会访问网络，成功与否不能靠「读一次 [isOk]」来判断：UI 的取值是快照，
     * 初始化晚到或失败时菜单会永远消失。故把状态建模成 flow，由 UI 订阅。
     */
    private val _configState = MutableStateFlow<WebDavConfigState>(WebDavConfigState.Idle)
    val configState: StateFlow<WebDavConfigState> = _configState.asStateFlow()

    @Volatile
    var authorization: Authorization? = null
        private set

    @Volatile
    var defaultBookWebDav: RemoteBookWebDav? = null

    /**
     * 是否已配置 WebDAV 账号（纯本地判断，不触发网络）。
     *
     * 与上游一致：菜单可见性只看「配置了没」，网络校验属于 [upConfig] 的职责。
     * 此前这里返回 `authorization != null`，等于要求本次进程内已经完成过一次
     * 成功的网络初始化 + 目录创建，初始化失败就会让整个进度同步入口永久消失。
     */
    val isConfigured: Boolean
        get() = with(backupGateway.currentSettings) {
            webDavAccount.trim().isNotEmpty() && webDavPassword.isNotEmpty()
        }

    /** 本次进程内初始化是否已成功（能真正读写云端）。 */
    val isOk get() = authorization != null

    val isJianGuoYun get() = rootWebDavUrl.startsWith(defaultWebDavUrl, true)

    private val rootWebDavUrl: String
        get() {
            val configUrl = backupGateway.currentSettings.webDavUrl.trim()
            var url = if (configUrl.isEmpty()) defaultWebDavUrl else configUrl
            if (!url.endsWith("/")) url = "${url}/"
            backupGateway.currentSettings.webDavDir.trim().let {
                if (it.isNotEmpty()) {
                    url = "${url}${it}/"
                }
            }
            return url
        }

    suspend fun upConfig() {
        configMutex.withLock {
            val config = AppliedWebDavConfig(
                url = backupGateway.currentSettings.webDavUrl,
                account = backupGateway.currentSettings.webDavAccount,
                password = backupGateway.currentSettings.webDavPassword,
                dir = backupGateway.currentSettings.webDavDir,
            )
            // 配置没变时状态只会是 Ready 或 Unconfigured，两者都无需重新网络初始化。
            if (appliedConfig == config) return

            if (config.account.isBlank() || config.password.isEmpty()) {
                appliedConfig = config
                authorization = null
                defaultBookWebDav = null
                _configState.value = WebDavConfigState.Unconfigured
                return
            }

            _configState.value = WebDavConfigState.Preparing
            try {
                val mAuthorization = Authorization(config.account, config.password)
                applyAuthorization(mAuthorization)
                _configState.value = WebDavConfigState.Ready
                // appliedConfig 只在成功时推进，失败留白以便下次设置变化或显式调用时重试。
                appliedConfig = config
            } catch (e: CancellationException) {
                resetAfterFailedConfig()
                _configState.value = WebDavConfigState.Idle
                throw e
            } catch (e: Exception) {
                // 不再静默：此前异常被吞掉，UI 上表现为进度同步入口无声消失。
                resetAfterFailedConfig()
                _configState.value = WebDavConfigState.Failed(e.localizedMessage)
                AppLog.put("webDav初始化失败\n${e.localizedMessage}", e)
            }
        }
    }

    private fun resetAfterFailedConfig() {
        appliedConfig = null
        authorization = null
        defaultBookWebDav = null
    }

    /**
     * 进度同步等入口在打开菜单时调用：配置齐备但本次进程尚未初始化成功时补一次。
     *
     * 等价于上游 `onPrepareOptionsMenu` 每次开菜单都重算 `AppWebDav.isOk` 的效果，
     * 但把网络动作留在 IO，UI 只读 [configState]。
     */
    suspend fun ensureConfigured() {
        if (isOk) return
        if (!isConfigured) {
            _configState.value = WebDavConfigState.Unconfigured
            return
        }
        upConfig()
    }

    /**
     * 备份/恢复等写操作前的就绪检查：未配置或此前初始化失败时抛出带原因的
     * [WebDavException]，不重复触发已失败的初始化（由用户显式测试连接或配置变化重试）。
     */
    @Throws(WebDavException::class)
    suspend fun requireReady() {
        if (isOk) return
        if (!isConfigured) {
            _configState.value = WebDavConfigState.Unconfigured
            throw WebDavException("WebDAV 未配置：请先在备份设置中填写账号和密码")
        }
        if (_configState.value == WebDavConfigState.Idle) {
            upConfig()
        }
        if (isOk) return
        val message = (configState.value as? WebDavConfigState.Failed)?.message
        throw WebDavException(message ?: "WebDAV 初始化失败：请检查网络与账号设置")
    }

    private data class AppliedWebDavConfig(
        val url: String,
        val account: String,
        val password: String,
        val dir: String,
    )

    @Throws(WebDavException::class)
    private suspend fun checkAuthorization(authorization: Authorization) {
        try {
            WebDav(rootWebDavUrl, authorization).checkOrThrow()
        } catch (e: WebDavException) {
            // 鉴权/权限失败沿用既有可本地化文案，同时保留状态码与分类供 UI/日志区分；
            // 网络/5xx/429 等失败保留各自消息与分类，不再一律伪装成「授权错误」。
            if (e.errorType == WebDavErrorType.AUTHENTICATION ||
                e.errorType == WebDavErrorType.ACCESS_DENIED
            ) {
                throw WebDavException(
                    msg = appCtx.getString(R.string.webdav_application_authorization_error),
                    statusCode = e.statusCode,
                    errorType = e.errorType,
                    cause = e,
                )
            }
            throw e
        }
    }

    @Throws(WebDavException::class)
    private suspend fun applyAuthorization(authorization: Authorization) {
        checkAuthorization(authorization)
        // 目录可能尚未创建：checkOrThrow() 对 404 放行，这里必须确认每个目录真实可用，
        // 否则会把 MKCOL 失败误当成初始化成功；makeAsDirOrThrow 保留 401/403/5xx/网络分类。
        listOf(rootWebDavUrl, bookProgressUrl, exportsWebDavUrl, bgWebDavUrl).forEach { url ->
            WebDav(url, authorization).makeAsDirOrThrow()
        }
        defaultBookWebDav = RemoteBookWebDav("${rootWebDavUrl}books/", authorization)
        this.authorization = authorization
    }

    /**
     * 真正访问网络的连接测试：校验账号、确保目录可创建、更新 [configState]。
     * 失败不抛（取消除外），由 [Result] 交给调用方展示。
     */
    suspend fun testConnection(): Result<Unit> {
        return configMutex.withLock {
            val settings = backupGateway.currentSettings
            if (settings.webDavAccount.isBlank() || settings.webDavPassword.isEmpty()) {
                resetAfterFailedConfig()
                _configState.value = WebDavConfigState.Unconfigured
                return@withLock Result.failure<Unit>(
                    WebDavException("WebDAV 未配置：请先填写账号和密码")
                )
            }
            _configState.value = WebDavConfigState.Preparing
            try {
                val mAuthorization = Authorization(
                    settings.webDavAccount,
                    settings.webDavPassword,
                )
                applyAuthorization(mAuthorization)
                _configState.value = WebDavConfigState.Ready
                appliedConfig = AppliedWebDavConfig(
                    url = settings.webDavUrl,
                    account = settings.webDavAccount,
                    password = settings.webDavPassword,
                    dir = settings.webDavDir,
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                resetAfterFailedConfig()
                _configState.value = WebDavConfigState.Idle
                throw e
            } catch (e: Exception) {
                resetAfterFailedConfig()
                _configState.value = WebDavConfigState.Failed(e.localizedMessage)
                AppLog.put("WebDAV 连接测试失败\n${e.localizedMessage}", e)
                Result.failure<Unit>(e)
            }
        }
    }

    /** 列出云端备份版本（最新在前，含旧版命名；仅文件）。 */
    @Throws(Exception::class)
    suspend fun getBackups(): List<WebDavBackup> {
        requireReady()
        val auth = authorization
            ?: throw WebDavException("WebDAV 未配置：请先填写账号和密码")
        return WebDav(rootWebDavUrl, auth).listFiles()
            .asSequence()
            .filterNot { it.isDir }
            .mapNotNull {
                WebDavBackupPolicy.toWebDavBackup(
                    name = it.displayName,
                    lastModify = it.lastModify,
                    size = it.size,
                )
            }
            .toList()
            .let(WebDavBackupPolicy::sortNewestFirst)
    }

    /** 删除指定远端备份：true=远端确认已不存在（含 404），false=请求失败。 */
    suspend fun deleteBackup(name: String): Boolean {
        if (!WebDavBackupPolicy.isBackupFileName(name)) return false
        val auth = authorization ?: return false
        return WebDav(rootWebDavUrl + name, auth).delete()
    }

    /**
     * 上传成功后校验远端文件确实存在且大小一致（服务端未返回大小时只校验存在）。
     * 校验失败抛 [WebDavException]，避免把未落盘的 PUT 当成功。
     */
    @Throws(WebDavException::class)
    suspend fun verifyBackUp(name: String, expectedSize: Long = 0L) {
        val auth = authorization
            ?: throw WebDavException("WebDAV 未配置：请先填写账号和密码")
        val remote = WebDav(rootWebDavUrl + name, auth).getWebDavFile()
            ?: throw WebDavException(
                "上传校验失败：云端未找到 $name",
                errorType = WebDavErrorType.NOT_FOUND,
            )
        if (remote.isDir) {
            throw WebDavException(
                "上传校验失败：$name 不是文件",
                errorType = WebDavErrorType.PROTOCOL,
            )
        }
        if (expectedSize > 0L && remote.size > 0L && remote.size != expectedSize) {
            throw WebDavException(
                "上传校验失败：云端文件大小不一致（本地 $expectedSize，云端 ${remote.size}）",
                errorType = WebDavErrorType.PROTOCOL,
            )
        }
    }

    /**
     * 按 `webDavVersionLimit` 清理最旧的远端备份；0/负数表示保留全部。
     * 永不删除 [keepName]（刚上传成功的文件）。清理失败只记录日志，不影响已成功的上传。
     */
    suspend fun cleanupOldBackups(keepName: String) {
        val limit = backupGateway.currentSettings.webDavVersionLimit
        if (limit <= 0) return
        val auth = authorization ?: return
        try {
            val backups = getBackups()
            WebDavBackupPolicy.planRetention(backups, limit, keepName).forEach { old ->
                currentCoroutineContext().ensureActive()
                if (!WebDav(rootWebDavUrl + old.name, auth).delete()) {
                    AppLog.put("WebDav清理旧备份失败：${old.name}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("WebDav清理旧备份失败\n${e.localizedMessage}", e)
        }
    }

    @Throws(Exception::class)
    suspend fun getBackupNames(): ArrayList<String> {
        return ArrayList(getBackups().map { it.name })
    }

    @Throws(WebDavException::class)
    suspend fun restoreWebDav(
        name: String,
        onProgress: (WebDavRestoreProgress) -> Unit = {},
    ) {
        if (!WebDavBackupPolicy.isBackupFileName(name)) {
            throw WebDavException("无效的备份文件名：$name")
        }
        requireReady()
        val auth = authorization
            ?: throw WebDavException("WebDAV 未配置：请先填写账号和密码")
        val webDav = WebDav(rootWebDavUrl + name, auth)
        BackupRestoreLock.withLock {
            onProgress(WebDavRestoreProgress(WebDavRestoreStage.Downloading))
            webDav.downloadTo(Backup.zipFilePath, true) { progress ->
                onProgress(progress)
            }
            onProgress(WebDavRestoreProgress(WebDavRestoreStage.Restoring))
            FileUtils.delete(Backup.backupPath)
            ZipUtils.unZipToPath(File(Backup.zipFilePath), Backup.backupPath)
            Restore.restoreUnzipped(Backup.backupPath)
            onProgress(WebDavRestoreProgress(WebDavRestoreStage.Finishing))
            LocalConfig.lastBackup = System.currentTimeMillis()
        }
    }

    suspend fun hasBackUp(backUpName: String): Boolean {
        authorization?.let {
            val url = "$rootWebDavUrl${backUpName}"
            return WebDav(url, it).exists()
        }
        return false
    }

    suspend fun lastBackUp(): Result<WebDavFile?> {
        return kotlin.runCatching {
            val auth = authorization ?: return@runCatching null
            WebDav(rootWebDavUrl, auth).listFiles()
                .filter {
                    !it.isDir && WebDavBackupPolicy.isBackupFileName(it.displayName)
                }
                .maxByOrNull { it.lastModify }
        }
    }

    suspend fun testWebDav(): Boolean {
        val settings = backupGateway.currentSettings
        if (settings.webDavAccount.isBlank() || settings.webDavPassword.isEmpty()) {
            appCtx.toastOnUi("账号或密码为空")
            return false
        }
        return testConnection().fold(
            onSuccess = {
                appCtx.toastOnUi("WebDAV 服务可用")
                true
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                AppLog.put("WebDAV 测试失败\n${error.localizedMessage}", error)
                appCtx.toastOnUi(error.localizedMessage ?: "未知错误")
                false
            },
        )
    }



    /**
     * webDav备份
     * @param fileName 备份文件名
     * @param onProgress 真实上传字节进度与重试阶段
     */
    @Throws(Exception::class)
    suspend fun backUpWebDav(
        fileName: String,
        onProgress: (WebDavBackupProgress) -> Unit = {},
    ) {
        val auth = authorization
            ?: throw WebDavException("WebDAV 未配置：请先填写账号和密码")
        val putUrl = "$rootWebDavUrl$fileName"
        WebDav(putUrl, auth).upload(
            localPath = Backup.zipFilePath,
            onProgress = onProgress,
        )
    }

    /**
     * 获取云端所有背景名称
     */
    private suspend fun getAllBgWebDavFiles(): Result<List<WebDavFile>> {
        return kotlin.runCatching {
            if (!NetworkUtils.isAvailable())
                throw NoStackTraceException("网络未连接")
            authorization.let {
                it ?: throw NoStackTraceException("webDav未配置")
                WebDav(bgWebDavUrl, it).listFiles()
            }
        }
    }

    /**
     * 上传背景图片
     */
    suspend fun upBgs(files: Array<File>) {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
        files.forEach {
            if (!bgWebDavFiles.contains(it.name) && it.exists()) {
                WebDav("$bgWebDavUrl${it.name}", authorization)
                    .upload(it)
            }
        }
    }

    /**
     * 下载背景图片
     */
    suspend fun downBgs() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bgWebDavFiles = getAllBgWebDavFiles().getOrThrow()
            .map { it.displayName }
            .toSet()
    }

    @Suppress("unused")
    suspend fun exportWebDav(byteArray: ByteArray, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + fileName
                WebDav(putUrl, it).upload(byteArray, "text/plain")
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun exportWebDav(uri: Uri, fileName: String) {
        if (!NetworkUtils.isAvailable()) return
        try {
            authorization?.let {
                // 如果导出的本地文件存在,开始上传
                val putUrl = exportsWebDavUrl + fileName
                WebDav(putUrl, it).upload(uri, "text/plain")
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("WebDav导出失败\n${e.localizedMessage}", e, true)
        }
    }

    suspend fun uploadBookProgress(
        book: Book,
        toast: Boolean = false,
        onSuccess: (() -> Unit)? = null
    ) {
        val authorization = authorization ?: return
        if (!backupGateway.currentSettings.syncBookProgress) return
        if (!NetworkUtils.isAvailable()) return
        try {
            val bookProgress = BookProgress(book)
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(book.name, book.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            book.syncTime = System.currentTimeMillis()
            onSuccess?.invoke()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e, toast)
        }
    }

    suspend fun uploadBookProgress(
        bookProgress: BookProgress,
        onSuccess: (() -> Unit)? = null
    ): Boolean {
        try {
            val authorization = authorization ?: return false
            if (!backupGateway.currentSettings.syncBookProgress) return false
            if (!NetworkUtils.isAvailable()) return false
            val json = GSON.toJson(bookProgress)
            val url = getProgressUrl(bookProgress.name, bookProgress.author)
            WebDav(url, authorization).upload(json.toByteArray(), "application/json")
            onSuccess?.invoke()
            return true
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            AppLog.put("上传进度失败\n${e.localizedMessage}", e)
            return false
        }
    }

    private fun getProgressUrl(name: String, author: String): String {
        return bookProgressUrl + getProgressFileName(name, author)
    }

    private fun getProgressFileName(name: String, author: String): String {
        return UrlUtil.replaceReservedChar("${name}_${author}".normalizeFileName()) + ".json"
    }

    /**
     * 获取书籍进度
     */
    suspend fun getBookProgress(book: Book): BookProgress? {
        return getBookProgress(book.name, book.author)
    }

    /**
     * 获取书籍进度
     */
    suspend fun getBookProgress(name: String, author: String): BookProgress? {
        val url = getProgressUrl(name, author)
        kotlin.runCatching {
            val authorization = authorization ?: return null
            WebDav(url, authorization).download().let { byteArray ->
                val json = String(byteArray)
                if (json.isJson()) {
                    return GSON.fromJsonObject<BookProgress>(json).getOrNull()

                }



            }
        }.onFailure {
            currentCoroutineContext().ensureActive()
            AppLog.put("获取书籍进度失败\n${it.localizedMessage}", it)
        }
        return null
    }

    suspend fun downloadAllBookProgress() {
        val authorization = authorization ?: return
        if (!NetworkUtils.isAvailable()) return
        val bookProgressFiles = WebDav(bookProgressUrl, authorization).listFiles()
        val map = hashMapOf<String, WebDavFile>()
        bookProgressFiles.forEach {
            map[it.displayName] = it
        }
        appDb.bookDao.all.forEach { book ->
            val progressFileName = getProgressFileName(book.name, book.author)
            val webDavFile = map[progressFileName]
            webDavFile ?: return@forEach
            if (webDavFile.lastModify <= book.syncTime) {
                //本地同步时间大于上传时间不用同步
                return@forEach
            }
            getBookProgress(book)?.let { bookProgress ->
                if (bookProgress.durChapterIndex > book.durChapterIndex
                    || (bookProgress.durChapterIndex == book.durChapterIndex
                            && bookProgress.durChapterPos > book.durChapterPos)
                ) {
                    book.durChapterIndex = bookProgress.durChapterIndex
                    book.durChapterPos = bookProgress.durChapterPos
                    book.durChapterTitle = bookProgress.durChapterTitle
                    book.durChapterTime = bookProgress.durChapterTime
                    book.syncTime = System.currentTimeMillis()
                    appDb.bookDao.update(book)
                }
            }
        }
    }

}
