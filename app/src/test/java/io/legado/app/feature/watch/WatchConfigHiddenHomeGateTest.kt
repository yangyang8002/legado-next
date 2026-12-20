package io.legado.app.feature.watch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchConfigHiddenHomeGateTest {

    @Test
    fun `five taps within window trigger hidden home once and reset`() {
        val gate = WatchConfigHiddenHomeGate()
        assertFalse(gate.onTap(1_000L))
        assertFalse(gate.onTap(1_100L))
        assertFalse(gate.onTap(1_200L))
        assertFalse(gate.onTap(1_300L))
        assertTrue(gate.hasPendingTaps())
        assertTrue(gate.onTap(1_400L))
        assertFalse(gate.hasPendingTaps())
        // 计数已清空，再点一次回到普通单击。
        assertFalse(gate.onTap(1_500L))
    }

    @Test
    fun `taps spread beyond the window start over`() {
        val gate = WatchConfigHiddenHomeGate(requiredTaps = 5, windowMillis = 2_500L)
        assertFalse(gate.onTap(0L))
        assertFalse(gate.onTap(600L))
        assertFalse(gate.onTap(1_200L))
        assertFalse(gate.onTap(1_800L))
        // 第 5 次距第一次 2600ms，超过窗口，从这次重新计数，不触发。
        assertFalse(gate.onTap(2_600L))
        assertFalse(gate.onTap(2_700L))
        assertFalse(gate.onTap(2_800L))
        assertFalse(gate.onTap(2_900L))
        assertTrue(gate.onTap(3_000L))
    }

    @Test
    fun `clock moving backwards also resets the window`() {
        val gate = WatchConfigHiddenHomeGate()
        assertFalse(gate.onTap(5_000L))
        assertFalse(gate.onTap(5_100L))
        // 时钟回退：以 100 重新开始计数，100..500 共 5 次才触发。
        assertFalse(gate.onTap(100L))
        assertFalse(gate.onTap(200L))
        assertFalse(gate.onTap(300L))
        assertFalse(gate.onTap(400L))
        assertTrue(gate.onTap(500L))
    }
}
