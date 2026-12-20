package io.legado.app.ui.book.read

import io.legado.app.feature.reader.core.transition.ReaderTransitionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchReaderLayoutTest {

    @Test
    fun `watch safe padding adds round-screen horizontal top and bottom margins`() {
        val padded = WatchReaderLayout.safePadding(ReaderPadding(), density = 1.5f)

        assertEquals(18, padded.left)
        assertEquals(18, padded.right)
        assertEquals(9, padded.top)
        assertEquals(36, padded.bottom)
    }

    @Test
    fun `watch safe padding keeps larger system or cutout insets`() {
        val base = ReaderPadding(left = 40, top = 12, right = 30, bottom = 60)

        val padded = WatchReaderLayout.safePadding(base, density = 1.5f)

        assertEquals(40, padded.left)
        assertEquals(12, padded.top)
        assertEquals(30, padded.right)
        assertEquals(60, padded.bottom)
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
