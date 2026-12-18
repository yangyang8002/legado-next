package io.legado.app.domain.model.settings

data class BackupSettings(
    val webDavUrl: String = "",
    val webDavAccount: String = "",
    val webDavPassword: String = "",
    val webDavDir: String = "legado",
    val webDavDeviceName: String = "",
    val syncBookProgress: Boolean = true,
    val syncBookProgressPlus: Boolean = false,
    val autoCheckNewBackup: Boolean = true,
    val onlyLatestBackup: Boolean = true,
    val backupSyncMode: String = "both",
    val backupPath: String? = null,
    /** 云端备份保留数量；0 表示保留全部版本，正整数时上传成功后清理最旧的 backup*.zip。 */
    val webDavVersionLimit: Int = 0,
)
