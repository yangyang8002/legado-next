package io.legado.app.data.repository

import io.legado.app.domain.gateway.WebDavBackupGateway
import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.WebDavBackupProgress
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreProgress
import io.legado.app.help.AppWebDav
import io.legado.app.help.WebDavConfigState
import io.legado.app.help.storage.Backup
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import splitties.init.appCtx

class WebDavBackupRepository : WebDavBackupGateway {

    override val isJianGuoYun: Boolean
        get() = AppWebDav.isJianGuoYun

    /**
     * 把 AppWebDav 的初始化状态映射为领域连接状态：
     * 未配置时即使尚未初始化过也直接报告 Unconfigured；配置齐备但还没跑过初始化则是 Idle。
     */
    override val connectionState: Flow<WebDavConnectionState> = AppWebDav.configState.map { state ->
        when (state) {
            WebDavConfigState.Idle -> if (AppWebDav.isConfigured) {
                WebDavConnectionState.Idle
            } else {
                WebDavConnectionState.Unconfigured
            }

            WebDavConfigState.Unconfigured -> WebDavConnectionState.Unconfigured
            WebDavConfigState.Preparing -> WebDavConnectionState.Checking
            WebDavConfigState.Ready -> WebDavConnectionState.Ready
            is WebDavConfigState.Failed -> WebDavConnectionState.Failed(state.message)
        }
    }

    override suspend fun syncConfig() {
        withContext(IO) {
            AppWebDav.upConfig()
        }
    }

    override suspend fun test(): Boolean {
        return withContext(IO) {
            AppWebDav.testWebDav()
        }
    }

    override suspend fun testConnection(): Result<Unit> {
        return withContext(IO) {
            AppWebDav.testConnection()
        }
    }

    override suspend fun backup(onProgress: (WebDavBackupProgress) -> Unit) {
        withContext(IO) {
            // 使用已同步过的连接状态：未配置或之前初始化失败时直接抛出真实原因，
            // 不再重复发起一次注定失败的初始化。后续上传/校验错误也会原样向上抛。
            AppWebDav.requireReady()
            Backup.backupLocked(
                context = appCtx,
                path = null,
                mode = "webdav",
                onProgress = onProgress,
            )
        }
    }

    override suspend fun getBackupNames(): List<String> {
        return withContext(IO) {
            AppWebDav.getBackupNames()
        }
    }

    override suspend fun getLatestBackup(): WebDavBackup? {
        return withContext(IO) {
            // 与旧 lastBackUp() 语义一致：未初始化/未配置时返回 null，而不是让首页报加载错误。
            if (!AppWebDav.isOk) return@withContext null
            AppWebDav.getBackups().firstOrNull()
        }
    }

    override suspend fun getBackups(): List<WebDavBackup> {
        return withContext(IO) {
            AppWebDav.getBackups()
        }
    }

    override suspend fun restore(name: String) {
        withContext(IO) {
            AppWebDav.restoreWebDav(name)
        }
    }

    override suspend fun restoreWithProgress(
        name: String,
        onProgress: (WebDavRestoreProgress) -> Unit,
    ) {
        withContext(IO) {
            AppWebDav.restoreWebDav(name, onProgress)
        }
    }

    override suspend fun deleteBackup(name: String): Boolean {
        return withContext(IO) {
            AppWebDav.deleteBackup(name)
        }
    }
}
