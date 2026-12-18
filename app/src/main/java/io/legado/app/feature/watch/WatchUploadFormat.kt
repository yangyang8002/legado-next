package io.legado.app.feature.watch

import java.util.Locale
import kotlin.math.roundToInt

enum class WatchRelativeTimeUnit {
    JustNow,
    Minutes,
    Hours,
    Days,
}

/**
 * 可直接映射到本地化字符串的相对时间。UI 层根据 [unit] 选择文案，
 * 避免把 Android 资源读取带进 JVM 单测。
 */
data class WatchRelativeTime(
    val value: Int,
    val unit: WatchRelativeTimeUnit,
)

/**
 * 计算“上次备份”的可读相对时间：
 * < 1 分钟 → JustNow；< 1 小时 → Minutes；< 1 天 → Hours；否则 Days。
 * 缺失/非法时间戳返回 null；未来时间按“刚刚”处理。
 */
fun relativeBackupTime(nowMillis: Long, timestampMillis: Long?): WatchRelativeTime? {
    if (timestampMillis == null || timestampMillis <= 0L) return null
    val delta = (nowMillis - timestampMillis).coerceAtLeast(0L)
    return when {
        delta < 60_000L -> WatchRelativeTime(0, WatchRelativeTimeUnit.JustNow)
        delta < 3_600_000L -> WatchRelativeTime(
            (delta / 60_000L).toInt().coerceAtLeast(1),
            WatchRelativeTimeUnit.Minutes,
        )
        delta < 86_400_000L -> WatchRelativeTime(
            (delta / 3_600_000L).toInt().coerceAtLeast(1),
            WatchRelativeTimeUnit.Hours,
        )
        else -> WatchRelativeTime(
            (delta / 86_400_000L).toInt().coerceAtLeast(1),
            WatchRelativeTimeUnit.Days,
        )
    }
}

/**
 * 上传进度 = bytesSent / totalBytes，钳制在 0f..1f。
 * totalBytes <= 0 时表示当前阶段没有真实字节总数（如压缩中），返回 null → 不确定进度。
 */
fun uploadFraction(bytesSent: Long, totalBytes: Long): Float? {
    if (totalBytes <= 0L) return null
    return (bytesSent.coerceAtLeast(0L).toDouble() / totalBytes.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)
}

/** 进度百分比（0..100 的整数）；没有真实字节总数时返回 null。 */
fun uploadPercent(bytesSent: Long, totalBytes: Long): Int? =
    uploadFraction(bytesSent, totalBytes)?.let { (it * 100f).roundToInt().coerceIn(0, 100) }

/** 小屏字节展示：B / KB / MB / GB，保留一位小数；使用 Locale.US 保证测试与展示稳定。 */
fun formatByteCount(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    if (safe < 1024L) return "$safe B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = safe / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
