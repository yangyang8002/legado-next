package io.legado.app.ui.book.read

import io.legado.app.feature.reader.core.transition.ReaderTransitionMode
import kotlin.math.roundToInt

/**
 * 小圆屏阅读页的安全区与页脚策略。
 *
 * 华为 GLL-AL00 的 466×466 圆屏在全屏阅读时拿不到可用的系统栏/刘海 inset；若沿用手机
 * 配置，正文会贴近左右圆边、页脚会落在底部圆弧之外。这里只给表端补一圈安全边距，并把
 * 页脚收成单一的页码（原配置的“书名 + 页码”在圆屏底部会被左右裁掉）。
 */
internal object WatchReaderLayout {
    const val HORIZONTAL_SAFE_DP = 12f
    const val TOP_SAFE_DP = 6f
    const val BOTTOM_SAFE_DP = 24f

    fun safePadding(base: ReaderPadding, density: Float): ReaderPadding {
        val safeDensity = density.coerceAtLeast(1f)
        val horizontal = (HORIZONTAL_SAFE_DP * safeDensity).roundToInt()
        val top = (TOP_SAFE_DP * safeDensity).roundToInt()
        val bottom = (BOTTOM_SAFE_DP * safeDensity).roundToInt()
        return ReaderPadding(
            left = maxOf(base.left, horizontal),
            top = maxOf(base.top, top),
            right = maxOf(base.right, horizontal),
            bottom = maxOf(base.bottom, bottom),
        )
    }

    fun footerLabel(pageIndex: Int, chapterPageCount: Int): String {
        if (chapterPageCount <= 0) return ""
        return "${(pageIndex + 1).coerceAtLeast(1)}/$chapterPageCount"
    }

    /**
     * 表端把每帧重绘成本高的仿真/卷页/视差翻页降级为轻量覆盖翻页；滑动、淡入、滚动、
     * 无动画等原本就轻的模式保持不变。
     */
    fun lightweightTransitionMode(configured: ReaderTransitionMode): ReaderTransitionMode =
        when (configured) {
            ReaderTransitionMode.SIMULATION,
            ReaderTransitionMode.IOS_CURL,
            ReaderTransitionMode.GOOGLE_CURL,
            ReaderTransitionMode.PARALLAX -> ReaderTransitionMode.COVER
            else -> configured
        }
}
