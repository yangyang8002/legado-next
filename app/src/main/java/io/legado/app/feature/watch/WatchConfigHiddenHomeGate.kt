package io.legado.app.feature.watch

/**
 * Watch Backup 首页「配置」按钮上的隐藏入口：短时间内连续点击达到阈值后进入完整 App 主页。
 *
 * 表端 Watch Backup 是独立任务，没有底部导航；主页入口在另一个桌面图标里。为了让用户在
 * 上传页也能直接回完整 App，同时不增加可见按钮，用配置按钮的多击手势作为隐藏开关：
 * - 单次点击由调用方在 [SINGLE_TAP_DELAY_MILLIS] 防抖后执行原「打开配置」动作；
 * - 连续 [DEFAULT_REQUIRED_TAPS] 次点击落在 [DEFAULT_WINDOW_MILLIS] 窗口内时，
 *   [onTap] 返回 true，调用方改为触发完整主页。
 *
 * 纯 JVM 状态机，时间由调用方注入，便于单测覆盖。
 */
internal class WatchConfigHiddenHomeGate(
    private val requiredTaps: Int = DEFAULT_REQUIRED_TAPS,
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {
    private var firstTapAt: Long? = null
    private var tapCount: Int = 0

    /** 记录一次点击；达到阈值返回 true 并清空计数，否则返回 false。 */
    @Synchronized
    fun onTap(nowMillis: Long): Boolean {
        val first = firstTapAt
        if (first == null || nowMillis - first > windowMillis || nowMillis < first) {
            firstTapAt = nowMillis
            tapCount = 0
        }
        tapCount++
        if (tapCount >= requiredTaps) {
            reset()
            return true
        }
        return false
    }

    @Synchronized
    fun hasPendingTaps(): Boolean = tapCount > 0

    @Synchronized
    fun reset() {
        firstTapAt = null
        tapCount = 0
    }

    companion object {
        const val DEFAULT_REQUIRED_TAPS = 5
        const val DEFAULT_WINDOW_MILLIS = 2_500L

        /** 单次点击打开配置前的防抖延迟，用于区分连击。 */
        const val SINGLE_TAP_DELAY_MILLIS = 350L
    }
}
