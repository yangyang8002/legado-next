package io.legado.app.feature.watch

import android.content.Context
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * 手表端完整手机界面的显示密度适配。
 *
 * 华为 GLL-AL00 等小圆屏设备物理分辨率为 466×466 @320dpi，逻辑宽度只有 233dp；手机端布局按
 * 360dp 设计，直接显示会出现标题换行、卡片/按钮被圆角裁掉。仅对完整的 [MainActivity] 把密度
 * 降到 240dpi（466px → 311dp），保留全部手机功能与布局结构、整体等比缩小约 25%，再配合手表
 * 紧凑底栏即可在圆屏内操作。
 *
 * 只包裹 MainActivity：WatchUploadActivity 仍使用系统密度，保持其 3.27.x 已验收的小屏排版；
 * 手机端 [isWatch] 为 false，完全不改配置。
 */
internal object WatchDisplayScale {
    /** 与 320dpi 的华为手表搭配时相当于 75% 缩放（466px → 311dp）。 */
    const val WATCH_DENSITY_DPI = 240

    internal fun targetDensityDpi(systemDensityDpi: Int, isWatch: Boolean): Int {
        if (!isWatch) return systemDensityDpi
        return WATCH_DENSITY_DPI.coerceAtMost(systemDensityDpi)
    }

    internal fun scaledDimensionDp(dp: Int, fromDensityDpi: Int, toDensityDpi: Int): Int {
        if (fromDensityDpi <= 0 || toDensityDpi <= 0 || dp <= 0) return dp
        return (dp * fromDensityDpi / toDensityDpi.toFloat()).roundToInt()
    }

    fun wrapIfNeeded(base: Context): Context {
        if (!WatchLauncherController.isWatchDevice(base)) return base
        val config = base.resources.configuration
        val targetDpi = targetDensityDpi(config.densityDpi, isWatch = true)
        if (targetDpi == config.densityDpi) return base
        val scaled = Configuration(config).apply {
            densityDpi = targetDpi
            screenWidthDp = scaledDimensionDp(
                config.screenWidthDp,
                config.densityDpi,
                targetDpi,
            )
            screenHeightDp = scaledDimensionDp(
                config.screenHeightDp,
                config.densityDpi,
                targetDpi,
            )
            smallestScreenWidthDp = scaledDimensionDp(
                config.smallestScreenWidthDp,
                config.densityDpi,
                targetDpi,
            )
        }
        return base.createConfigurationContext(scaled)
    }
}
