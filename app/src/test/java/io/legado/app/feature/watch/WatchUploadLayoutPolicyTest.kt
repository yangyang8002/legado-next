package io.legado.app.feature.watch

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchUploadLayoutPolicyTest {

    private fun policy(
        width: Float = 192f,
        height: Float = width,
        round: Boolean = true,
    ) = computeWatchLayoutPolicy(width, height, round)

    @Test
    fun roundSafeZoneIsAboutEightyToEightyFourPercentOfShortSide() {
        for (size in listOf(192f, 200f, 227f, 240f)) {
            val p = policy(size, size, round = true)
            assertEquals(WatchScreenShape.Round, p.shape)
            val ratio = p.safeZoneDiameterDp / size
            assertTrue("ratio=$ratio at $size", ratio in 0.80f..0.84f)
            assertEquals(WatchLayoutDefaults.ROUND_SAFE_ZONE_RATIO, ratio, 0.0001f)
            assertTrue("content $p", p.contentWidthDp > 0f)
            assertTrue("content $p", p.contentWidthDp <= p.safeZoneDiameterDp)
            assertEquals(p.safeZoneDiameterDp * WatchLayoutDefaults.ROUND_CONTENT_WIDTH_RATIO, p.contentWidthDp, 0.001f)
        }
    }

    @Test
    fun roundContentIsHorizontallyCenteredWithSymmetricPadding() {
        for (size in listOf(192f, 227f, 240f)) {
            val p = policy(size, size, round = true)
            assertEquals((size - p.contentWidthDp) / 2f, p.horizontalPaddingDp, 0.0001f)
            assertTrue(p.horizontalPaddingDp > 0f)
            assertEquals(size, p.contentWidthDp + p.horizontalPaddingDp * 2f, 0.001f)
            assertTrue("round needs top/bottom breathing room", p.verticalPaddingDp >= 8f)
        }
    }

    @Test
    fun roundTopRowAtRestFitsInsidePhysicalCircle() {
        // 首行从安全视口顶部向下偏移 verticalPadding；检查它的上边缘在物理圆内仍有
        // 至少 contentWidth 的弦宽，避免 192dp 圆屏上首行文字两角被圆弧裁切。
        for (size in listOf(192f, 200f, 204f, 207f, 227f, 240f)) {
            val p = policy(size, size, round = true)
            val radius = size / 2f
            val y = p.safeZoneDiameterDp / 2f - p.verticalPaddingDp
            val chordAtTopRow = 2f * sqrt(radius * radius - y * y)
            assertTrue(
                "size=$size chord=$chordAtTopRow content=${p.contentWidthDp}",
                chordAtTopRow >= p.contentWidthDp,
            )
        }
    }

    @Test
    fun squareUsesCompactFullWidthLayout() {
        val compact = policy(192f, 192f, round = false)
        assertEquals(WatchScreenShape.Square, compact.shape)
        assertTrue(compact.isCompact)
        assertEquals(8f, compact.horizontalPaddingDp, 0.0001f)
        assertEquals(176f, compact.contentWidthDp, 0.0001f)
        assertEquals(8f, compact.verticalPaddingDp, 0.0001f)
        assertEquals(192f, compact.contentWidthDp + compact.horizontalPaddingDp * 2f, 0.0001f)

        val regular = policy(240f, 240f, round = false)
        assertFalse(regular.isCompact)
        assertEquals(12f, regular.horizontalPaddingDp, 0.0001f)
        assertEquals(216f, regular.contentWidthDp, 0.0001f)
        assertEquals(10f, regular.verticalPaddingDp, 0.0001f)
        assertEquals(240f, regular.contentWidthDp + regular.horizontalPaddingDp * 2f, 0.0001f)
    }

    @Test
    fun compactThresholdSplitsSmallAndRegularWatches() {
        assertTrue(policy(192f, 192f, true).isCompact)
        assertTrue(policy(200f, 200f, true).isCompact)
        assertTrue(policy(207f, 207f, true).isCompact)
        assertFalse(policy(208f, 208f, true).isCompact)
        assertFalse(policy(240f, 240f, true).isCompact)
        assertTrue(policy(192f, 192f, true).itemSpacingDp < policy(240f, 240f, true).itemSpacingDp)
    }

    @Test
    fun homeWithoutVersionStillFitsSafeViewportOnCompactRoundScreens() {
        // 首页在 192/200dp 圆屏上不放版本行时：状态行 + 上次备份 + 主按钮 + 次按钮 + 间距 + 上下留白，
        // 必须不超过 82% 安全区高度，首屏无需滚动；240dp 圆屏则放得下版本行。
        for (size in listOf(192f, 200f, 204f, 207f)) {
            val p = policy(size, size, round = true)
            val homeHeight = 15f + 17f + p.primaryButtonHeightDp + p.secondaryButtonHeightDp +
                p.itemSpacingDp * 3f + p.verticalPaddingDp * 2f
            assertTrue("size=$size home=$homeHeight safe=${p.safeZoneDiameterDp}", homeHeight <= p.safeZoneDiameterDp)
            assertFalse("size=$size should omit optional version line", p.showVersionCountOnHome)
            val withVersion = homeHeight + 14f
            assertTrue("size=$size would overflow with version", withVersion > p.safeZoneDiameterDp)
        }
        assertTrue(policy(227f, 227f, true).showVersionCountOnHome)
        assertTrue(policy(240f, 240f, true).showVersionCountOnHome)
        assertTrue("square has enough height", policy(192f, 192f, false).showVersionCountOnHome)
    }

    @Test
    fun primaryAndSecondaryTouchTargetsAreAtLeast48DpAtEverySize() {
        val sizes = listOf(96f, 120f, 160f, 192f, 200f, 227f, 240f, 320f)
        for (size in sizes) {
            for (round in listOf(true, false)) {
                val p = policy(size, size, round)
                assertTrue("size=$size round=$round primary=${p.primaryButtonHeightDp}", p.primaryButtonHeightDp >= 48f)
                assertTrue("size=$size round=$round secondary=${p.secondaryButtonHeightDp}", p.secondaryButtonHeightDp >= 48f)
                assertTrue("size=$size round=$round primary=${p.primaryButtonHeightDp}", p.primaryButtonHeightDp <= 56f)
            }
        }
        assertEquals(48f, policy(192f, 192f, true).primaryButtonHeightDp, 0.0001f)
        assertEquals(56f, policy(240f, 240f, true).primaryButtonHeightDp, 0.0001f)
    }

    @Test
    fun tinyScreensNeverProduceNegativeOrOverflowingContent() {
        val sizes = listOf(1f, 8f, 16f, 24f, 64f, 96f, 120f, 160f, 191f)
        for (size in sizes) {
            for (round in listOf(true, false)) {
                val p = policy(size, size, round)
                val label = "size=$size round=$round p=$p"
                assertTrue(label, p.contentWidthDp >= 0f)
                assertTrue(label, p.horizontalPaddingDp >= 0f)
                assertTrue(label, p.verticalPaddingDp >= 0f)
                assertTrue(label, p.itemSpacingDp >= 0f)
                assertTrue(label, p.screenWidthDp == size)
                assertTrue(
                    "$label total=${p.contentWidthDp + p.horizontalPaddingDp * 2f}",
                    p.contentWidthDp + p.horizontalPaddingDp * 2f <= size + 0.001f,
                )
                assertTrue(label, p.primaryButtonHeightDp >= 48f)
            }
        }
    }

    @Test
    fun invalidDimensionsFallBackWithoutCrashingOrReturningNonFiniteValues() {
        val cases = listOf(
            Triple(0f, 0f, true),
            Triple(-100f, 0f, true),
            Triple(Float.NaN, Float.POSITIVE_INFINITY, false),
            Triple(Float.POSITIVE_INFINITY, Float.NaN, true),
        )
        for ((width, height, round) in cases) {
            val p = policy(width, height, round)
            assertTrue(p.screenWidthDp.isFinite() && p.screenWidthDp > 0f)
            assertTrue(p.screenHeightDp.isFinite() && p.screenHeightDp > 0f)
            assertTrue(p.safeZoneDiameterDp.isFinite() && p.safeZoneDiameterDp >= 0f)
            assertTrue(p.contentWidthDp.isFinite() && p.contentWidthDp >= 0f)
            assertTrue(p.horizontalPaddingDp.isFinite() && p.horizontalPaddingDp >= 0f)
            assertTrue(p.verticalPaddingDp.isFinite() && p.verticalPaddingDp >= 0f)
            assertTrue(p.primaryButtonHeightDp >= 48f)
            assertTrue(
                p.contentWidthDp + p.horizontalPaddingDp * 2f <= p.screenWidthDp + 0.001f,
            )
        }
    }

    @Test
    fun roundPolicyUsesShortSideForNonSquareWindows() {
        val p = policy(width = 240f, height = 192f, round = true)
        assertEquals(192f * WatchLayoutDefaults.ROUND_SAFE_ZONE_RATIO, p.safeZoneDiameterDp, 0.0001f)
        assertEquals((240f - p.contentWidthDp) / 2f, p.horizontalPaddingDp, 0.0001f)
        assertEquals(240f, p.contentWidthDp + p.horizontalPaddingDp * 2f, 0.001f)

        val square = policy(width = 320f, height = 192f, round = false)
        assertEquals(WatchScreenShape.Square, square.shape)
        assertEquals(320f, square.contentWidthDp + square.horizontalPaddingDp * 2f, 0.0001f)
    }
}
