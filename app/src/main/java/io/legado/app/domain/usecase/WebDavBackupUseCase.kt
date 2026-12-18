package io.legado.app.domain.usecase

import io.legado.app.domain.gateway.WebDavBackupGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import kotlinx.coroutines.flow.Flow

class WebDavBackupUseCase(
    private val webDavBackupGateway: WebDavBackupGateway
) {

    val isJianGuoYun: Boolean
        get() = webDavBackupGateway.isJianGuoYun

    /** 当前连接/初始化状态（直接转发 Gateway 的 Flow）。 */
    val connectionState: Flow<WebDavConnectionState>
        get() = webDavBackupGateway.connectionState

    suspend fun refreshConfig() {
        webDavBackupGateway.syncConfig()
    }

    /** 旧版测试入口（带 toast）；新 UI 优先用 [testConnection] 获取失败原因。 */
    suspend fun test(): Boolean {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.test()
    }

    /** 先同步配置，再真正访问网络测试连接；失败在 Result 中，取消原样抛出。 */
    suspend fun testConnection(): Result<Unit> {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.testConnection()
    }

    /**
     * 先同步配置，再备份并上传。保留旧 `backup()` 调用方式（默认空进度回调）；
     * 失败抛异常，取消抛出 CancellationException。
     */
    suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit = {}) {
        webDavBackupGateway.syncConfig()
        webDavBackupGateway.backup(onProgress)
    }

    suspend fun getBackupNames(): List<String> {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.getBackupNames()
    }

    suspend fun getLatestBackup(): WebDavBackup? {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.getLatestBackup()
    }

    /** 先同步配置，再列出云端版本（最新在前，含旧命名）。 */
    suspend fun getBackups(): List<WebDavBackup> {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.getBackups()
    }

    suspend fun restore(name: String) {
        webDavBackupGateway.syncConfig()
        webDavBackupGateway.restore(name)
    }

    /** 先同步配置，再带进度恢复；失败抛异常，取消原样抛出。 */
    suspend fun restoreWithProgress(
        name: String,
        onProgress: (WebDavRestoreProgress) -> Unit = {},
    ) {
        webDavBackupGateway.syncConfig()
        webDavBackupGateway.restoreWithProgress(name, onProgress)
    }

    /** 先同步配置，再删除远端备份；true=远端已不存在，false=请求失败。 */
    suspend fun deleteBackup(name: String): Boolean {
        webDavBackupGateway.syncConfig()
        return webDavBackupGateway.deleteBackup(name)
    }
}
