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
    /**
     * 圆屏安全文字区：含用户阅读样式 padding 在内的「总边距」至少为
     * 左右 56dp、顶部 40dp、底部 30dp。466px 圆屏上得到约 298px 宽的文字列：
     * 顶部 y=60px 的圆弦宽约 312px，可容纳该列而不被圆弧裁切。
     */
    const val MIN_TOTAL_SIDE_DP = 56f
    const val MIN_TOTAL_TOP_DP = 40f
    const val MIN_TOTAL_BOTTOM_DP = 30f

    /**
     * 计算表端需要补充到 ReaderContentAvoidancePolicy 的 contentPadding（px）。
     *
     * 手机端阅读样式自带的 padding（[stylePadding*Dp]，单位 dp）会与 contentPadding 叠加；
     * 恢复自手机备份后这些值可能很小甚至为 0，之前只补固定 12/6/24dp 仍会让正文贴到顶部
     * 圆弧外。因此这里按「总边距」倒推：contentPadding = max(base, 安全总边距 - 样式 padding)，
     * 无论用户字号/边距如何，最终文字区都落在圆内。
     */
    fun safePadding(
        base: ReaderPadding,
        density: Float,
        stylePaddingLeftDp: Int = 0,
        stylePaddingRightDp: Int = 0,
        stylePaddingTopDp: Int = 0,
        stylePaddingBottomDp: Int = 0,
    ): ReaderPadding {
        val safeDensity = density.coerceAtLeast(1f)
        fun required(dp: Float): Int = (dp * safeDensity).roundToInt()
        fun stylePx(dp: Int): Int = (dp.coerceAtLeast(0) * safeDensity).roundToInt()
        fun extra(total: Int, stylePx: Int): Int = (total - stylePx).coerceAtLeast(0)

        val side = required(MIN_TOTAL_SIDE_DP)
        val top = required(MIN_TOTAL_TOP_DP)
        val bottom = required(MIN_TOTAL_BOTTOM_DP)
        return ReaderPadding(
            left = maxOf(base.left, extra(side, stylePx(stylePaddingLeftDp))),
            top = maxOf(base.top, extra(top, stylePx(stylePaddingTopDp))),
            right = maxOf(base.right, extra(side, stylePx(stylePaddingRightDp))),
            bottom = maxOf(base.bottom, extra(bottom, stylePx(stylePaddingBottomDp))),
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
