package io.legado.app.domain.model

import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId

data class WebDavBackup(
    val name: String,
    val lastModify: Long,
    val size: Long = 0L,
    val deviceName: String? = null,
    val isLegacy: Boolean = false,
)

enum class WebDavBackupStage {
    PREPARING, COMPRESSING, UPLOADING, RETRYING, VERIFYING, FINALIZING,
}

data class WebDavBackupProgress(
    val stage: WebDavBackupStage,
    val bytesSent: Long = 0L,
    val totalBytes: Long = 0L,
    val attempt: Int = 1,
    val maxAttempts: Int = 3,
)

sealed interface WebDavConnectionState {
    data object Idle : WebDavConnectionState
    data object Unconfigured : WebDavConnectionState
    data object Checking : WebDavConnectionState
    data object Ready : WebDavConnectionState
    data class Failed(val message: String?) : WebDavConnectionState
}

sealed interface WebDavRestoreStage {
    data object Downloading : WebDavRestoreStage
    data object Restoring : WebDavRestoreStage
    data object Finishing : WebDavRestoreStage
}

data class WebDavRestoreProgress(
    val stage: WebDavRestoreStage,
    val bytesReceived: Long = 0L,
    val totalBytes: Long = 0L,
)

/**
 * 合并 WebDAV 传输过程中高频的字节进度回调。
 *
 * WebDav 的下载/上传每 8KB 回调一次；在 6MB 备份上就是数百次状态更新，低性能手表会因此
 * 持续重组备份中心并发热/掉帧。这里仍保留真实的阶段变化、重试次数变化、首字节、约每 1%
 * 的进度以及完成态，只跳过高频中间值。调用方每轮传输创建一个新实例。
 */
class WebDavProgressEmissionGate(
    private val stepFraction: Double = 0.01,
) {
    private var lastStage: Any? = null
    private var lastAttempt: Int = Int.MIN_VALUE
    private var lastProcessed: Long = -1L
    private var lastTotal: Long = -1L

    @Synchronized
    fun shouldEmit(
        stage: Any?,
        attempt: Int,
        processed: Long,
        total: Long,
    ): Boolean {
        val safeProcessed = processed.coerceAtLeast(0L)
        val safeTotal = total.coerceAtLeast(0L)
        val stageChanged = stage != lastStage || attempt != lastAttempt
        val totalChanged = safeTotal != lastTotal
        val completed = safeTotal > 0L && safeProcessed >= safeTotal
        val step = if (safeTotal > 0L) {
            maxOf(1L, (safeTotal * stepFraction).toLong())
        } else {
            UNKNOWN_TOTAL_STEP_BYTES
        }
        val shouldEmit = stageChanged || totalChanged || completed ||
            lastProcessed < 0L || safeProcessed - lastProcessed >= step
        if (shouldEmit) {
            lastStage = stage
            lastAttempt = attempt
            lastProcessed = safeProcessed
            lastTotal = safeTotal
        }
        return shouldEmit
    }

    private companion object {
        const val UNKNOWN_TOTAL_STEP_BYTES = 64L * 1024L
    }
}

/**
 * WebDAV 备份命名的纯规则：旧版 `backup.zip`、`backupYYYY-MM-DD.zip`、
 * `backupYYYY-MM-DD-<device>.zip` 以及其他 `backup*.zip` 都必须可列、可还原。
 *
 * 这里不访问网络/文件系统，方便 JVM 单测直接覆盖版本解析与保留策略。
 */
object WebDavBackupPolicy {

    private val DATED_BACKUP_NAME = Regex(
        pattern = """^backup(\d{4})-(\d{2})-(\d{2})(?:-(.+))?\.zip$""",
        option = RegexOption.IGNORE_CASE,
    )

    /** 只接受根目录下的 `backup*.zip`，拒绝任何路径分隔符/上级目录片段。 */
    fun isBackupFileName(name: String): Boolean {
        if (name.isEmpty()) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return name.startsWith("backup", ignoreCase = true) &&
            name.endsWith(".zip", ignoreCase = true)
    }

    /** 从 `backupYYYY-MM-DD[-device].zip` 解析本地日期（零点毫秒）；无日期或日期非法返回 null。 */
    fun parseDateMillis(name: String): Long? {
        val match = DATED_BACKUP_NAME.matchEntire(name) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return try {
            LocalDate.of(year, month, day)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }

    /** `backupYYYY-MM-DD-<device>.zip` 的设备名；没有设备段/旧命名返回 null。 */
    fun deviceNameOf(name: String): String? {
        val match = DATED_BACKUP_NAME.matchEntire(name) ?: return null
        return match.groupValues[4].trim().takeIf { it.isNotEmpty() }
    }

    /**
     * 把远端文件映射为版本模型；非 `backup*.zip` 返回 null。
     * `isLegacy` 标注 `backup.zip` 或无法解析日期的旧命名，不影响可恢复性。
     */
    fun toWebDavBackup(name: String, lastModify: Long, size: Long = 0L): WebDavBackup? {
        if (!isBackupFileName(name)) return null
        return WebDavBackup(
            name = name,
            lastModify = lastModify,
            size = size,
            deviceName = deviceNameOf(name),
            isLegacy = parseDateMillis(name) == null,
        )
    }

    /** 最新版本在前；PROPFIND 未给 lastModify 时回退到名字里的日期。 */
    fun sortNewestFirst(backups: List<WebDavBackup>): List<WebDavBackup> =
        backups.sortedWith(
            compareByDescending<WebDavBackup> { effectiveTime(it) }
                .thenByDescending { it.name.lowercase() }
        )

    /**
     * 计算超出保留数量时要删除的最旧版本；`limit <= 0` 表示不清理。
     *
     * `keepName` 是刚上传成功的文件名，永远不会出现在删除计划里；即使远端列表
     * 暂时还没列出它，也把它计入总数，避免多保留一份旧备份。
     */
    fun planRetention(
        backups: List<WebDavBackup>,
        limit: Int,
        keepName: String? = null,
    ): List<WebDavBackup> {
        if (limit <= 0) return emptyList()
        val candidates = backups
            .filter { isBackupFileName(it.name) }
            .distinctBy { it.name }
        val keepListed = keepName != null && candidates.any { it.name == keepName }
        val totalCount = candidates.size + if (keepName != null && !keepListed) 1 else 0
        val deleteCount = totalCount - limit
        if (deleteCount <= 0) return emptyList()
        return candidates.asSequence()
            .filter { it.name != keepName }
            .sortedWith(
                compareBy<WebDavBackup> { effectiveTime(it) }
                    .thenBy { it.name.lowercase() }
            )
            .take(deleteCount)
            .toList()
    }

    private fun effectiveTime(backup: WebDavBackup): Long =
        backup.lastModify.takeIf { it > 0L }
            ?: parseDateMillis(backup.name)
            ?: 0L
}
