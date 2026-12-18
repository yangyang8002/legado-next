package io.legado.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 旧备份命名解析、版本排序与保留策略的纯 JVM 测试。
 * 约束：backup.zip / backupYYYY-MM-DD.zip / backupYYYY-MM-DD-<device>.zip 都必须是可列可还原的版本。
 */
class WebDavBackupPolicyTest {

    @Test
    fun `legacy and dated backup names are all recognized as restorable backups`() {
        assertTrue(WebDavBackupPolicy.isBackupFileName("backup.zip"))
        assertTrue(WebDavBackupPolicy.isBackupFileName("backup2024-05-01.zip"))
        assertTrue(WebDavBackupPolicy.isBackupFileName("backup2024-05-01-Pixel-7.zip"))
        assertTrue(WebDavBackupPolicy.isBackupFileName("backup-old.zip"))
        assertTrue(WebDavBackupPolicy.isBackupFileName("backup20240501.zip"))

        assertFalse(WebDavBackupPolicy.isBackupFileName("books.zip"))
        assertFalse(WebDavBackupPolicy.isBackupFileName("backup"))
        assertFalse(WebDavBackupPolicy.isBackupFileName("backup2024-05-01.zip.tmp"))
        // 防止用伪造文件名把删除/恢复指向备份目录之外。
        assertFalse(WebDavBackupPolicy.isBackupFileName("backup/../other.zip"))
        assertFalse(WebDavBackupPolicy.isBackupFileName("../backup.zip"))
        assertFalse(WebDavBackupPolicy.isBackupFileName("backup\\other.zip"))
    }

    @Test
    fun `dated names expose device and legacy marker without affecting restorability`() {
        val plain = WebDavBackupPolicy.toWebDavBackup(
            "backup2024-05-01.zip",
            lastModify = 1000L,
            size = 42L,
        )!!
        assertEquals("backup2024-05-01.zip", plain.name)
        assertEquals(1000L, plain.lastModify)
        assertEquals(42L, plain.size)
        assertNull(plain.deviceName)
        assertFalse(plain.isLegacy)
        assertEquals(expectedDateMillis(2024, 5, 1), WebDavBackupPolicy.parseDateMillis(plain.name))

        val withDevice = WebDavBackupPolicy.toWebDavBackup(
            "backup2024-05-01-Pixel-7.zip",
            lastModify = 2000L,
            size = 84L,
        )!!
        assertEquals("Pixel-7", withDevice.deviceName)
        assertFalse(withDevice.isLegacy)

        val unicodeDevice = WebDavBackupPolicy.toWebDavBackup("backup2024-05-01-我的平板.zip", 0L)!!
        assertEquals("我的平板", unicodeDevice.deviceName)
        assertFalse(unicodeDevice.isLegacy)

        val latestOnly = WebDavBackupPolicy.toWebDavBackup("backup.zip", lastModify = 3000L, size = 10L)!!
        assertTrue(latestOnly.isLegacy)
        assertNull(latestOnly.deviceName)
        assertNull(WebDavBackupPolicy.parseDateMillis(latestOnly.name))

        val oldStyle = WebDavBackupPolicy.toWebDavBackup("backup-legacy.zip", 0L)!!
        assertTrue(oldStyle.isLegacy)
        assertNull(oldStyle.deviceName)

        val invalidDate = WebDavBackupPolicy.toWebDavBackup("backup2024-13-40.zip", 0L)!!
        assertTrue("非法日期不能被当成新格式", invalidDate.isLegacy)
        assertNull(WebDavBackupPolicy.parseDateMillis(invalidDate.name))

        val trailingDash = WebDavBackupPolicy.toWebDavBackup("backup2024-05-01-.zip", 0L)!!
        assertTrue(trailingDash.isLegacy)
        assertNull(trailingDash.deviceName)

        assertNull(WebDavBackupPolicy.toWebDavBackup("other.zip", 0L))
        assertNull(WebDavBackupPolicy.toWebDavBackup("backup-folder/", 0L))
    }

    @Test
    fun `sortNewestFirst uses lastModify and falls back to date in name`() {
        val backups = listOf(
            WebDavBackup("backup.zip", lastModify = 0L, isLegacy = true),
            WebDavBackup("backup2024-05-01.zip", lastModify = 0L),
            WebDavBackup("backup2024-05-02.zip", lastModify = 0L),
            WebDavBackup("backup2024-04-01.zip", lastModify = expectedDateMillis(2024, 4, 1)),
        )

        val ordered = WebDavBackupPolicy.sortNewestFirst(backups).map { it.name }

        assertEquals(
            listOf(
                "backup2024-05-02.zip",
                "backup2024-05-01.zip",
                "backup2024-04-01.zip",
                "backup.zip",
            ),
            ordered,
        )
    }

    @Test
    fun `retention keeps everything when limit is zero or negative`() {
        val backups = (1..5).map { WebDavBackup("backup2024-05-0$it.zip", lastModify = it * 100L) }

        assertTrue(WebDavBackupPolicy.planRetention(backups, limit = 0, keepName = backups.last().name).isEmpty())
        assertTrue(WebDavBackupPolicy.planRetention(backups, limit = -1, keepName = backups.last().name).isEmpty())
        assertTrue(WebDavBackupPolicy.planRetention(backups, limit = 5, keepName = backups.last().name).isEmpty())
        assertTrue(WebDavBackupPolicy.planRetention(backups, limit = 10, keepName = backups.last().name).isEmpty())
    }

    @Test
    fun `retention deletes oldest backups beyond limit and never the just uploaded file`() {
        val backups = listOf(
            WebDavBackup("backup2024-05-05.zip", lastModify = 500L),
            WebDavBackup("backup2024-05-01.zip", lastModify = 100L),
            WebDavBackup("backup2024-05-03.zip", lastModify = 300L),
            WebDavBackup("backup2024-05-02.zip", lastModify = 200L),
            WebDavBackup("backup2024-05-04.zip", lastModify = 400L),
        )

        val toDelete = WebDavBackupPolicy.planRetention(
            backups = backups,
            limit = 2,
            keepName = "backup2024-05-05.zip",
        )

        assertEquals(
            listOf("backup2024-05-01.zip", "backup2024-05-02.zip", "backup2024-05-03.zip"),
            toDelete.map { it.name },
        )
        assertTrue(toDelete.none { it.name == "backup2024-05-05.zip" })
    }

    @Test
    fun `retention never deletes keepName even when server reports oldest modification`() {
        val backups = listOf(
            WebDavBackup("backup2024-05-01.zip", lastModify = 1L),
            WebDavBackup("backup2024-05-02.zip", lastModify = 2L),
            WebDavBackup("backup2024-05-03.zip", lastModify = 3L),
        )

        val toDelete = WebDavBackupPolicy.planRetention(
            backups = backups,
            limit = 1,
            keepName = "backup2024-05-01.zip",
        )

        assertEquals(
            setOf("backup2024-05-02.zip", "backup2024-05-03.zip"),
            toDelete.map { it.name }.toSet(),
        )
    }

    @Test
    fun `uploaded name counts toward limit even when listing has not caught up`() {
        val listed = listOf(
            WebDavBackup("backup2024-05-01.zip", lastModify = 100L),
            WebDavBackup("backup2024-05-02.zip", lastModify = 200L),
            WebDavBackup("backup2024-05-03.zip", lastModify = 300L),
        )

        val toDelete = WebDavBackupPolicy.planRetention(
            backups = listed,
            limit = 2,
            keepName = "backup2024-05-04.zip",
        )

        assertEquals(
            listOf("backup2024-05-01.zip", "backup2024-05-02.zip"),
            toDelete.map { it.name },
        )
    }

    @Test
    fun `retention ignores non-backup remote files and falls back to dated names when mtime is missing`() {
        val backups = listOf(
            WebDavBackup("other.zip", lastModify = 1L),
            WebDavBackup("backup.zip", lastModify = 0L, isLegacy = true),
            WebDavBackup("backup2024-01-01.zip", lastModify = 0L),
            WebDavBackup("backup2024-02-01.zip", lastModify = 0L),
            WebDavBackup("backup2024-02-01.zip", lastModify = 0L),
        )

        val toDelete = WebDavBackupPolicy.planRetention(
            backups = backups,
            limit = 1,
            keepName = "backup2024-02-01.zip",
        )

        assertEquals(
            listOf("backup.zip", "backup2024-01-01.zip"),
            toDelete.map { it.name },
        )
        assertTrue(toDelete.none { it.name == "other.zip" })
    }

    private fun expectedDateMillis(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
}
