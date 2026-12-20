package io.legado.app.feature.watch

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchDisplayScaleTest {

    @Test
    fun phoneKeepsSystemDensity() {
        assertEquals(320, WatchDisplayScale.targetDensityDpi(320, isWatch = false))
        assertEquals(480, WatchDisplayScale.targetDensityDpi(480, isWatch = false))
        assertEquals(240, WatchDisplayScale.targetDensityDpi(240, isWatch = false))
    }

    @Test
    fun watchDensityIsCappedAt240WithoutUpscalingLowDensityDevices() {
        // 华为 GLL-AL00：466×466 @320dpi → 240dpi 后约 311dp 宽，接近小屏手机布局。
        assertEquals(240, WatchDisplayScale.targetDensityDpi(320, isWatch = true))
        assertEquals(240, WatchDisplayScale.targetDensityDpi(480, isWatch = true))
        assertEquals(213, WatchDisplayScale.targetDensityDpi(213, isWatch = true))
    }

    @Test
    fun watchLogicalDimensionsGrowWithLowerDensity() {
        assertEquals(311, WatchDisplayScale.scaledDimensionDp(233, 320, 240))
        assertEquals(256, WatchDisplayScale.scaledDimensionDp(192, 320, 240))
        assertEquals(240, WatchDisplayScale.scaledDimensionDp(180, 320, 240))
        assertEquals(233, WatchDisplayScale.scaledDimensionDp(233, 240, 240))
        assertEquals(0, WatchDisplayScale.scaledDimensionDp(0, 320, 240))
        assertEquals(19, WatchDisplayScale.scaledDimensionDp(19, 0, 240))
    }
}
