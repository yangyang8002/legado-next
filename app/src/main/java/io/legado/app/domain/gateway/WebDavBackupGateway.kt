package io.legado.app.domain.gateway

import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import kotlinx.coroutines.flow.Flow

interface WebDavBackupGateway {
    val isJianGuoYun: Boolean

    /** 当前 WebDAV 连接/初始化状态，供备份中心与手表界面观测。 */
    val connectionState: Flow<WebDavConnectionState>

    suspend fun syncConfig()

    /** 旧版测试入口：true=服务可用；新代码优先用 [testConnection] 获取失败原因。 */
    suspend fun test(): Boolean

    /** 真正访问网络测试连接；失败信息在 Result 中，取消仍原样抛出。 */
    suspend fun testConnection(): Result<Unit>

    /**
     * 备份并上传；失败抛异常（含分类的 WebDavException 或压缩/校验/恢复异常），
     * 协程取消原样抛出 CancellationException。保留旧 `backup()` 调用方式（默认空回调）。
     */
    suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit = {})

    suspend fun getBackupNames(): List<String>

    suspend fun getLatestBackup(): WebDavBackup?

    /** 云端备份版本列表（最新在前，含旧命名）；网络/鉴权失败抛异常。 */
    suspend fun getBackups(): List<WebDavBackup>

    suspend fun restore(name: String)

    /** 带下载/恢复/收尾阶段进度的恢复；失败抛异常，取消原样抛出。 */
    suspend fun restoreWithProgress(
        name: String,
        onProgress: (WebDavRestoreProgress) -> Unit = {},
    )

    /**
     * 删除远端备份。true=远端确认已不存在（删除成功或本来就没有），
     * false=请求失败。
     */
    suspend fun deleteBackup(name: String): Boolean
}
