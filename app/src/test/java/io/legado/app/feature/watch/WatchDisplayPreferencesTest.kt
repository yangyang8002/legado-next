package io.legado.app.feature.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 纯 JVM：验证手表首次选择的圆/方屏存储值可往返，损坏值不会崩溃。 */
class WatchDisplayPreferencesTest {

    @Test
    fun shapeStorageRoundTrips() {
        assertEquals("round", WatchScreenShape.Round.toStorageValue())
        assertEquals("square", WatchScreenShape.Square.toStorageValue())
        assertEquals(WatchScreenShape.Round, watchScreenShapeFromStorage("round"))
        assertEquals(WatchScreenShape.Square, watchScreenShapeFromStorage("square"))
    }

    @Test
    fun shapeStorageIsCaseAndWhitespaceTolerant() {
        assertEquals(WatchScreenShape.Round, watchScreenShapeFromStorage("  ROUND "))
        assertEquals(WatchScreenShape.Square, watchScreenShapeFromStorage("\tsquare\n"))
    }

    @Test
    fun unknownOrMissingShapeFallsBackToNull() {
        assertNull(watchScreenShapeFromStorage(null))
        assertNull(watchScreenShapeFromStorage(""))
        assertNull(watchScreenShapeFromStorage("circle"))
        assertNull(watchScreenShapeFromStorage("auto"))
    }
}
