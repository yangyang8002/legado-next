package io.legado.app.feature.watch

import androidx.compose.runtime.Immutable
import kotlin.math.min

/** 手表屏幕形态；值由 `Configuration.isScreenRound` 或调试用 Intent extra 决定。 */
enum class WatchScreenShape {
    Round,
    Square,
}

/**
 * 手表上传界面的纯布局策略，不依赖 Android / Compose 测量即可在 JVM 单测里验证。
 *
 * 设计约束（192dp–240dp 级小屏）：
 * - 圆屏：安全区直径 = 屏幕短边 × [ROUND_SAFE_ZONE_RATIO]（82%），内容列居中，
 *   列宽取安全区直径 × [ROUND_CONTENT_WIDTH_RATIO]（82%，约为屏幕短边的 67%）。
 *   这个宽度 + 上下留白让首页内容在 192dp 圆屏上无需滚动即可完整显示，且首行与
 *   次级按钮的角都落在物理圆内；更高的配置表单纵向滚动，不会被圆弧永久裁切。
 * - 方屏：没有圆形裁切风险，使用整宽紧凑布局，左右仅留 8dp（紧凑）/ 12dp 边距。
 * - 主按钮高度始终 >= 48dp（可触控下限），并随屏幕短边在 48dp–56dp 之间增长。
 * - 极小/非法尺寸下所有边距与内容宽度仍非负、横向总宽度不超过可用宽度，纵向靠滚动兜底。
 */
@Immutable
data class WatchLayoutPolicy(
    val shape: WatchScreenShape,
    val screenWidthDp: Float,
    val screenHeightDp: Float,
    /** 圆屏为居中安全圆直径；方屏取短边长度，仅用于统一诊断。 */
    val safeZoneDiameterDp: Float,
    /** 内容列宽度；圆屏居中，方屏为去掉左右边距后的整宽。 */
    val contentWidthDp: Float,
    /** 内容列左右两侧的留白（圆屏用于居中，方屏为紧凑边距）。 */
    val horizontalPaddingDp: Float,
    /** 内容列顶部/底部留白，避免贴边与圆弧裁切。 */
    val verticalPaddingDp: Float,
    /** 主按钮高度，>= 48dp。 */
    val primaryButtonHeightDp: Float,
    /** 次级按钮/文字按钮最小高度，>= 48dp。 */
    val secondaryButtonHeightDp: Float,
    /** 面板内元素的基础间距。 */
    val itemSpacingDp: Float,
    /** 短边 < 208dp（如 192dp/200dp 级手表）时使用更紧凑的间距。 */
    val isCompact: Boolean,
    /**
     * 首页是否放得下“云端版本数”一行。192dp 紧凑圆屏的 82% 安全区只有约 157dp 高，
     * 首页连接状态 + 上次备份 + 主按钮 + 刷新/配置已经占满；此时省略可选的版本数，
     * 避免首屏即出现滚动截断。上传成功页仍会显示版本数；240dp 圆屏与方屏正常展示。
     */
    val showVersionCountOnHome: Boolean,
)

object WatchLayoutDefaults {
    const val ROUND_SAFE_ZONE_RATIO = 0.82f
    const val ROUND_CONTENT_WIDTH_RATIO = 0.82f
    const val MIN_TOUCH_TARGET_DP = 48f
    const val PRIMARY_BUTTON_MAX_HEIGHT_DP = 56f
    const val COMPACT_SCREEN_THRESHOLD_DP = 208f
    const val SQUARE_COMPACT_HORIZONTAL_PADDING_DP = 8f
    const val SQUARE_REGULAR_HORIZONTAL_PADDING_DP = 12f
    const val COMPACT_ITEM_SPACING_DP = 3f
    const val REGULAR_ITEM_SPACING_DP = 5f
    const val COMPACT_ROUND_VERTICAL_PADDING_DP = 9f
    const val STATUS_LINE_DP = 15f
    const val LAST_BACKUP_LINE_DP = 17f
    const val VERSION_LINE_DP = 14f
}

private fun sanitizeDimension(value: Float): Float =
    if (value.isFinite() && value > 0f) value else 1f

fun computeWatchLayoutPolicy(
    widthDp: Float,
    heightDp: Float,
    isRound: Boolean,
): WatchLayoutPolicy {
    val width = sanitizeDimension(widthDp)
    val height = sanitizeDimension(heightDp)
    val minDim = min(width, height)
    val compact = minDim < WatchLayoutDefaults.COMPACT_SCREEN_THRESHOLD_DP
    val primaryButtonHeight =
        (minDim * 0.25f).coerceIn(WatchLayoutDefaults.MIN_TOUCH_TARGET_DP, WatchLayoutDefaults.PRIMARY_BUTTON_MAX_HEIGHT_DP)
    val secondaryButtonHeight = WatchLayoutDefaults.MIN_TOUCH_TARGET_DP
    val itemSpacing = if (compact) {
        WatchLayoutDefaults.COMPACT_ITEM_SPACING_DP
    } else {
        WatchLayoutDefaults.REGULAR_ITEM_SPACING_DP
    }

    return if (isRound) {
        val safeDiameter = minDim * WatchLayoutDefaults.ROUND_SAFE_ZONE_RATIO
        val contentWidth = safeDiameter * WatchLayoutDefaults.ROUND_CONTENT_WIDTH_RATIO
        val verticalPadding = if (compact) {
            WatchLayoutDefaults.COMPACT_ROUND_VERTICAL_PADDING_DP
        } else {
            (minDim * 0.045f).coerceIn(10f, 12f)
        }
        // 首页 4 个可见块：连接状态行、上次备份行（+可选版本行）、主按钮、刷新/配置行。
        val homeWithoutVersion = WatchLayoutDefaults.STATUS_LINE_DP +
            WatchLayoutDefaults.LAST_BACKUP_LINE_DP +
            primaryButtonHeight +
            secondaryButtonHeight +
            itemSpacing * 3f +
            verticalPadding * 2f
        val showVersionOnHome =
            homeWithoutVersion + WatchLayoutDefaults.VERSION_LINE_DP <= safeDiameter
        WatchLayoutPolicy(
            shape = WatchScreenShape.Round,
            screenWidthDp = width,
            screenHeightDp = height,
            safeZoneDiameterDp = safeDiameter,
            contentWidthDp = contentWidth,
            horizontalPaddingDp = ((width - contentWidth) / 2f).coerceAtLeast(0f),
            verticalPaddingDp = verticalPadding,
            primaryButtonHeightDp = primaryButtonHeight,
            secondaryButtonHeightDp = secondaryButtonHeight,
            itemSpacingDp = itemSpacing,
            isCompact = compact,
            showVersionCountOnHome = showVersionOnHome,
        )
    } else {
        // 极小宽度下边距也跟着收缩，保证 horizontalPadding * 2 + contentWidth <= width。
        val horizontalPadding = min(
            if (compact) WatchLayoutDefaults.SQUARE_COMPACT_HORIZONTAL_PADDING_DP
            else WatchLayoutDefaults.SQUARE_REGULAR_HORIZONTAL_PADDING_DP,
            width / 2f,
        ).coerceAtLeast(0f)
        WatchLayoutPolicy(
            shape = WatchScreenShape.Square,
            screenWidthDp = width,
            screenHeightDp = height,
            safeZoneDiameterDp = minDim,
            contentWidthDp = (width - horizontalPadding * 2f).coerceAtLeast(0f),
            horizontalPaddingDp = horizontalPadding,
            verticalPaddingDp = if (compact) 8f else 10f,
            primaryButtonHeightDp = primaryButtonHeight,
            secondaryButtonHeightDp = secondaryButtonHeight,
            itemSpacingDp = itemSpacing,
            isCompact = compact,
            showVersionCountOnHome = true,
        )
    }
}
