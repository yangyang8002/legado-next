package io.legado.app.feature.backup

import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.settings.BackupSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BackupCenterFormatTest {

    @Test
    fun `byte formatter hides missing sizes and keeps progress at zero bytes`() {
        assertNull(formatBackupBytes(0L))
        assertNull(formatBackupBytes(-1L))
        assertEquals("512 B", formatBackupBytes(512L))
        assertEquals("1.0 KB", formatBackupBytes(1024L))
        assertEquals("1.5 KB", formatBackupBytes(1536L))
        assertEquals("10.0 MB", formatBackupBytes(10L * 1024L * 1024L))
        assertEquals("100 MB", formatBackupBytes(100L * 1024L * 1024L))
        assertEquals("1.0 GB", formatBackupBytes(1024L * 1024L * 1024L))
        assertEquals("1.5 TB", formatBackupBytes(1536L * 1024L * 1024L * 1024L))

        assertEquals("0 B", formatBackupProgress(0L))
        assertEquals("512 B", formatBackupProgress(512L))
    }

    @Test
    fun `timestamp formatter formats in the supplied time zone and handles missing values`() {
        val instant = Instant.parse("2026-12-18T22:14:00Z").toEpochMilli()
        assertEquals("2026-12-18 22:14", formatBackupTimestamp(instant, ZoneId.of("UTC")))
        assertEquals("2026-12-19 06:14", formatBackupTimestamp(instant, ZoneId.of("Asia/Shanghai")))
        assertEquals("", formatBackupTimestamp(0L, ZoneId.of("UTC")))
        assertEquals("", formatBackupTimestamp(-5L, ZoneId.of("UTC")))
    }

    @Test
    fun `server label never exposes credentials query or fragment`() {
        assertEquals(
            "dav.example.com/dav",
            displayWebDavServer("https://alice:secret@dav.example.com/dav/?token=abc#frag"),
        )
        assertEquals("dav.example.com", displayWebDavServer("https://dav.example.com/"))
        assertEquals("dav.example.com/dav", displayWebDavServer("dav.example.com/dav"))
        assertEquals("dav.example.com", displayWebDavServer("alice:secret@dav.example.com"))
        assertEquals("host:5005/dav", displayWebDavServer("http://host:5005/dav"))
        assertEquals("", displayWebDavServer(""))
        assertEquals("", displayWebDavServer("   "))
    }

    @Test
    fun `url and directory normalization trims values and adds a missing https scheme`() {
        assertEquals("https://dav.example.com/dav", normalizeWebDavUrl("  dav.example.com/dav  "))
        assertEquals("http://host:5005/dav", normalizeWebDavUrl("http://host:5005/dav"))
        assertEquals("", normalizeWebDavUrl("   "))

        assertEquals("legado", normalizeWebDavDirectory(" /legado/ "))
        assertEquals("", normalizeWebDavDirectory("/"))
        assertEquals("", normalizeWebDavDirectory("   "))
        assertEquals("a/b", normalizeWebDavDirectory("a/b/"))

        assertEquals("/legado", backupDirectoryLabel("legado"))
        assertEquals("/legado", backupDirectoryLabel("/legado/"))
        assertEquals("/", backupDirectoryLabel(""))
    }

    @Test
    fun `progress percentage requires a known total and clamps to 0 through 100`() {
        assertNull(backupProgressPercent(0L, 0L))
        assertNull(backupProgressPercent(50L, 0L))
        assertNull(backupProgressPercent(50L, -10L))
        assertEquals(0, backupProgressPercent(0L, 100L))
        assertEquals(0, backupProgressPercent(-10L, 100L))
        assertEquals(25, backupProgressPercent(50L, 200L))
        assertEquals(33, backupProgressPercent(1L, 3L))
        assertEquals(100, backupProgressPercent(200L, 100L))
        assertEquals(100, backupProgressPercent(999L, 1000L))
    }

    @Test
    fun `retention options include the stored custom value and standard choices`() {
        assertEquals(listOf(0, 3, 5, 10), backupVersionLimitOptions(0))
        assertEquals(listOf(0, 3, 5, 10), backupVersionLimitOptions(5))
        assertEquals(listOf(0, 3, 5, 7, 10), backupVersionLimitOptions(7))
        assertEquals(listOf(0, 3, 5, 10), backupVersionLimitOptions(-3))
        assertEquals(listOf(0, 1, 3, 5, 10), backupVersionLimitOptions(1))
    }

    @Test
    fun `version mapper preserves order and marks newest and legacy rows`() {
        val newestAt = 1_800_000_000_000L
        val olderAt = 1_700_000_000_000L
        val backups = listOf(
            WebDavBackup(
                name = "backup2026-12-18-Pixel.zip",
                lastModify = newestAt,
                size = 2048L,
                deviceName = "  Pixel  ",
                isLegacy = false,
            ),
            WebDavBackup(
                name = "backup.zip",
                lastModify = olderAt,
                size = 0L,
                deviceName = null,
                isLegacy = true,
            ),
            WebDavBackup(
                name = "backup2026-12-01.zip",
                lastModify = olderAt,
                size = 1_048_576L,
                deviceName = null,
                isLegacy = false,
            ),
        )

        val items = backups.toBackupVersionUi()

        assertEquals(3, items.size)
        assertEquals(
            listOf(
                "backup2026-12-18-Pixel.zip",
                "backup.zip",
                "backup2026-12-01.zip",
            ),
            items.map { it.name },
        )
        assertTrue(items[0].isLatest)
        assertFalse(items[1].isLatest)
        assertFalse(items[2].isLatest)

        assertEquals("Pixel", items[0].deviceName)
        assertEquals("2.0 KB", items[0].displaySize)
        assertEquals(formatBackupTimestamp(newestAt), items[0].displayTime)
        assertFalse(items[0].isLegacy)

        assertTrue(items[1].isLegacy)
        assertEquals("", items[1].displaySize)
        assertNull(items[1].deviceName)

        assertFalse(items[2].isLegacy)
        assertEquals("1.0 MB", items[2].displaySize)
        assertNull(items[2].deviceName)
    }

    @Test
    fun `version mapper treats backup zip as legacy even when the engine flag is missing`() {
        val items = listOf(
            WebDavBackup(name = "backup.zip", lastModify = 0L, isLegacy = false),
            WebDavBackup(name = "backup2026-12-18.zip", lastModify = 0L, isLegacy = false),
        ).toBackupVersionUi()

        assertTrue(items[0].isLegacy)
        assertEquals("", items[0].displayTime)
        assertTrue(items[0].isLatest)
        assertFalse(items[1].isLegacy)
        assertFalse(items[1].isLatest)
    }

    @Test
    fun `configured requires account and password like the gateway`() {
        assertFalse(isBackupCenterConfigured(BackupSettings()))
        assertFalse(
            isBackupCenterConfigured(
                BackupSettings(webDavUrl = "https://dav.example.com", webDavAccount = "alice")
            )
        )
        assertFalse(
            isBackupCenterConfigured(
                BackupSettings(webDavUrl = "https://dav.example.com", webDavPassword = "secret")
            )
        )
        assertTrue(
            isBackupCenterConfigured(
                BackupSettings(webDavAccount = "alice", webDavPassword = "secret")
            )
        )
        assertTrue(
            isBackupCenterConfigured(
                BackupSettings(
                    webDavUrl = "https://dav.example.com",
                    webDavAccount = "alice",
                    webDavPassword = "secret",
                )
            )
        )
    }

    @Test
    fun `config draft maps settings and normalizes without touching the password`() {
        val settings = BackupSettings(
            webDavUrl = "dav.example.com/dav",
            webDavAccount = " alice ",
            webDavPassword = " p@ss word ",
            webDavDir = "/backups/",
            webDavDeviceName = "  Pixel  ",
            webDavVersionLimit = 5,
        )

        val draft = settings.toConfigDraft()
        assertEquals("dav.example.com/dav", draft.url)
        // Opening the sheet mirrors persisted values; trimming/normalization happens on save.
        assertEquals(" alice ", draft.account)
        assertEquals(" p@ss word ", draft.password)
        assertEquals("/backups/", draft.directory)
        assertEquals("  Pixel  ", draft.deviceName)
        assertFalse(draft.passwordVisible)
        assertTrue(draft.canSave)

        val normalized = draft.copy(
            url = "  dav.example.com/dav/ ",
            account = "  alice  ",
            deviceName = "  Pixel  ",
            directory = " /backups/ ",
        ).normalized()
        assertEquals("https://dav.example.com/dav/", normalized.url)
        assertEquals("alice", normalized.account)
        assertEquals("Pixel", normalized.deviceName)
        assertEquals("backups", normalized.directory)
        assertEquals(" p@ss word ", normalized.password)
        assertFalse(normalized.passwordVisible)

        assertFalse(BackupConfigDraft().canSave)
        assertFalse(BackupConfigDraft(url = "   ").canSave)
        // A blank URL is allowed when credentials are present: the gateway uses its default server.
        assertTrue(BackupConfigDraft(account = "alice", password = "secret").canSave)
        assertFalse(BackupConfigDraft(account = "alice").canSave)
        assertTrue(BackupConfigDraft(url = "dav.example.com").canSave)
    }
}
