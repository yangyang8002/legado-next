package io.legado.app.feature.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchUploadFormatTest {

    @Test
    fun relativeTimeReturnsNullForMissingOrInvalidTimestamps() {
        assertNull(relativeBackupTime(nowMillis = 1_000_000L, timestampMillis = null))
        assertNull(relativeBackupTime(nowMillis = 1_000_000L, timestampMillis = 0L))
        assertNull(relativeBackupTime(nowMillis = 1_000_000L, timestampMillis = -5L))
    }

    @Test
    fun relativeTimeUsesJustNowUnderOneMinuteAndForFutureTimestamps() {
        val now = 10_000_000L
        assertEquals(
            WatchRelativeTime(0, WatchRelativeTimeUnit.JustNow),
            relativeBackupTime(now, now),
        )
        assertEquals(
            WatchRelativeTime(0, WatchRelativeTimeUnit.JustNow),
            relativeBackupTime(now, now - 30_000L),
        )
        assertEquals(
            WatchRelativeTime(0, WatchRelativeTimeUnit.JustNow),
            relativeBackupTime(now, now - 59_999L),
        )
        // 设备时钟回拨导致的未来时间戳也按“刚刚”处理，不显示负数。
        assertEquals(
            WatchRelativeTime(0, WatchRelativeTimeUnit.JustNow),
            relativeBackupTime(now, now + 120_000L),
        )
    }

    @Test
    fun relativeTimeBoundariesForMinutesHoursAndDays() {
        val now = 10 * 86_400_000L
        assertEquals(
            WatchRelativeTime(1, WatchRelativeTimeUnit.Minutes),
            relativeBackupTime(now, now - 60_000L),
        )
        assertEquals(
            WatchRelativeTime(59, WatchRelativeTimeUnit.Minutes),
            relativeBackupTime(now, now - (59 * 60_000L + 59_000L)),
        )
        assertEquals(
            WatchRelativeTime(1, WatchRelativeTimeUnit.Hours),
            relativeBackupTime(now, now - 3_600_000L),
        )
        assertEquals(
            WatchRelativeTime(23, WatchRelativeTimeUnit.Hours),
            relativeBackupTime(now, now - (23 * 3_600_000L + 59 * 60_000L)),
        )
        assertEquals(
            WatchRelativeTime(1, WatchRelativeTimeUnit.Days),
            relativeBackupTime(now, now - 86_400_000L),
        )
        assertEquals(
            WatchRelativeTime(7, WatchRelativeTimeUnit.Days),
            relativeBackupTime(now, now - 7 * 86_400_000L - 1L),
        )
    }

    @Test
    fun uploadFractionIsNullWithoutRealByteTotalAndClampedOtherwise() {
        assertNull(uploadFraction(bytesSent = 0L, totalBytes = 0L))
        assertNull(uploadFraction(bytesSent = 128L, totalBytes = 0L))
        assertNull(uploadFraction(bytesSent = 128L, totalBytes = -1L))

        assertEquals(0f, uploadFraction(0L, 100L)!!, 0.0001f)
        assertEquals(0.5f, uploadFraction(50L, 100L)!!, 0.0001f)
        assertEquals(1f, uploadFraction(100L, 100L)!!, 0.0001f)
        assertEquals(1f, uploadFraction(130L, 100L)!!, 0.0001f)
        assertEquals(0f, uploadFraction(-10L, 100L)!!, 0.0001f)
    }

    @Test
    fun uploadPercentRoundsAndClampsToZeroThroughOneHundred() {
        assertNull(uploadPercent(0L, 0L))
        assertEquals(0, uploadPercent(0L, 100L))
        assertEquals(50, uploadPercent(50L, 100L))
        assertEquals(33, uploadPercent(1L, 3L))
        assertEquals(100, uploadPercent(100L, 100L))
        assertEquals(100, uploadPercent(150L, 100L))
    }

    @Test
    fun byteCountUsesReadableBinaryUnits() {
        assertEquals("0 B", formatByteCount(0L))
        assertEquals("512 B", formatByteCount(512L))
        assertEquals("1023 B", formatByteCount(1023L))
        assertEquals("1.0 KB", formatByteCount(1024L))
        assertEquals("1.5 KB", formatByteCount(1536L))
        assertEquals("1.0 MB", formatByteCount(1024L * 1024L))
        assertEquals("5.5 MB", formatByteCount(5L * 1024L * 1024L + 512L * 1024L))
        assertEquals("1.5 GB", formatByteCount(3L * 512L * 1024L * 1024L))
        assertEquals("0 B", formatByteCount(-7L))
    }
}
