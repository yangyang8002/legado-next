package io.legado.app.ui.book.read

import io.legado.app.feature.reader.core.transition.ReaderTransitionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class WatchReaderLayoutTest {

    @Test
    fun `watch safe padding keeps zero-style text column inside 466 circle`() {
        val padded = WatchReaderLayout.safePadding(
            base = ReaderPadding(),
            density = 1.5f,
            stylePaddingLeftDp = 0,
            stylePaddingRightDp = 0,
            stylePaddingTopDp = 0,
            stylePaddingBottomDp = 0,
        )

        assertEquals(84, padded.left)
        assertEquals(84, padded.right)
        assertEquals(60, padded.top)
        assertEquals(45, padded.bottom)

        // 466px 圆屏：顶部 y=60px 处圆弦半宽 sqrt(233^2 - (233-60)^2) ≈ 156px；
        // 298px 宽的文字区在顶部仍留有左右余量，不再被圆弧裁切。
        val radius = 233.0
        val topY = padded.top.toDouble()
        val halfChordAtTop = sqrt(radius * radius - (radius - topY) * (radius - topY))
        val halfTextWidth = (466 - padded.left - padded.right) / 2.0
        assertTrue(halfTextWidth < halfChordAtTop)
    }

    @Test
    fun `watch safe padding subtracts existing phone style padding from required margin`() {
        val padded = WatchReaderLayout.safePadding(
            base = ReaderPadding(),
            density = 1.5f,
            stylePaddingLeftDp = 20,
            stylePaddingRightDp = 20,
            stylePaddingTopDp = 30,
            stylePaddingBottomDp = 10,
        )

        // 总边距 = contentPadding + stylePadding：
        // side: 54 + 30 = 84px (56dp)；top: 15 + 45 = 60px (40dp)；bottom: 30 + 15 = 45px (30dp)
        assertEquals(54, padded.left)
        assertEquals(54, padded.right)
        assertEquals(15, padded.top)
        assertEquals(30, padded.bottom)
    }

    @Test
    fun `watch safe padding keeps larger system or cutout insets and ignores huge style padding`() {
        val base = ReaderPadding(left = 100, top = 70, right = 90, bottom = 50)

        val padded = WatchReaderLayout.safePadding(
            base = base,
            density = 1.5f,
            stylePaddingLeftDp = 60,
            stylePaddingRightDp = 0,
            stylePaddingTopDp = 0,
            stylePaddingBottomDp = 0,
        )

        assertEquals(100, padded.left)
        assertEquals(70, padded.top)
        assertEquals(90, padded.right)
        assertEquals(50, padded.bottom)

        val unset = WatchReaderLayout.safePadding(base = ReaderPadding(), density = 1.5f)
        assertEquals(84, unset.left)
        assertEquals(84, unset.right)
        assertEquals(60, unset.top)
        assertEquals(45, unset.bottom)
    }

    @Test
    fun `watch safe padding scales with mdpi density`() {
        val padded = WatchReaderLayout.safePadding(base = ReaderPadding(), density = 1.0f)

        assertEquals(56, padded.left)
        assertEquals(56, padded.right)
        assertEquals(40, padded.top)
        assertEquals(30, padded.bottom)
    }

    @Test
    fun `watch footer uses compact page label and tolerates unknown page count`() {
        assertEquals("3/12", WatchReaderLayout.footerLabel(pageIndex = 2, chapterPageCount = 12))
        assertEquals("1/1", WatchReaderLayout.footerLabel(pageIndex = -1, chapterPageCount = 1))
        assertEquals("", WatchReaderLayout.footerLabel(pageIndex = 0, chapterPageCount = 0))
    }

    @Test
    fun `watch downgrades only expensive page transitions`() {
        assertEquals(
            ReaderTransitionMode.COVER,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.SIMULATION),
        )
        assertEquals(
            ReaderTransitionMode.COVER,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.IOS_CURL),
        )
        assertEquals(
            ReaderTransitionMode.COVER,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.GOOGLE_CURL),
        )
        assertEquals(
            ReaderTransitionMode.COVER,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.PARALLAX),
        )
        assertEquals(
            ReaderTransitionMode.SCROLL,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.SCROLL),
        )
        assertEquals(
            ReaderTransitionMode.SLIDE,
            WatchReaderLayout.lightweightTransitionMode(ReaderTransitionMode.SLIDE),
        )
    }
}
