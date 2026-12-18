package io.legado.app.help.storage

import io.legado.app.domain.model.WebDavBackupPolicy
import io.legado.app.utils.compress.ZipUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import splitties.init.injectAsAppCtx
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 旧备份档案兼容性：用真实 zip 字节验证旧版 `backup.zip` 内容布局仍可解包，
 * 以及旧版 `bubblePackages.zip` 分支仍能识别。本轮没有修改 Backup 的文件清单，
 * 也不允许新增任何恢复必需条目。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class WebDavBackupArchiveCompatibilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
    }

    @Test
    fun `legacy backup zip extracts old json xml and bubblePackages archive without new entries`() {
        val nestedLegacyBubblePackages = zipBytes(
            "bubblePackages/demo/bubble.json" to LEGACY_BUBBLE_JSON,
            "bubblePackages/demo/assets/star.svg" to "<svg xmlns=\"http://www.w3.org/2000/svg\"/>",
        )
        val legacyEntries: Map<String, ByteArray> = linkedMapOf(
            "bookshelf.json" to """[{"name":"旧书","author":"作者"}]""".toByteArray(),
            "bookmark.json" to "[]".toByteArray(),
            "bookMarking.json" to "[]".toByteArray(),
            "bookSource.json" to "[]".toByteArray(),
            "servers.json" to "encrypted-servers-blob".toByteArray(),
            "config.xml" to LEGACY_CONFIG_XML.toByteArray(),
            // 旧版只有 bubblePackages.zip，没有 bubblePackages/ 目录。
            Backup.legacyBubblePackagesFileName to nestedLegacyBubblePackages,
        )
        val backupZip = tempFolder.newFile("backup-2024-05-01.zip")
        backupZip.writeBytes(zipBytes(legacyEntries))

        val extracted = File(tempFolder.root, "restore-legacy")
        val files = ZipUtils.unZipToPath(backupZip, extracted)
        val extractedNames = files.map { it.relativeTo(extracted).invariantSeparatorsPath }.toSet()

        assertEquals(legacyEntries.keys, extractedNames)
        assertFalse("旧恢复流程不依赖 bubblePackages/ 目录", File(extracted, Backup.bubblePackagesDirName).exists())
        assertEquals(LEGACY_CONFIG_XML, File(extracted, "config.xml").readText())
        assertEquals(
            """[{"name":"旧书","author":"作者"}]""",
            File(extracted, "bookshelf.json").readText(),
        )

        // 旧版 bubblePackages.zip 分支：解压后按 bubblePackages/<pkg>/bubble.json 识别包。
        val legacyBubbleFile = File(extracted, Backup.legacyBubblePackagesFileName)
        assertTrue(legacyBubbleFile.isFile)
        val bubbleStaging = File(tempFolder.root, "restore-bubble-legacy")
        ZipUtils.unZipToPath(legacyBubbleFile, bubbleStaging)
        val container = File(bubbleStaging, "bubblePackages").takeIf { it.isDirectory } ?: bubbleStaging
        val packageDir = File(container, "demo")
        assertTrue("旧 bubblePackages.zip 内应能识别出包目录", packageDir.isDirectory)
        assertEquals(LEGACY_BUBBLE_JSON, File(packageDir, "bubble.json").readText())
        assertTrue(File(packageDir, "assets/star.svg").isFile)
    }

    @Test
    fun `new backup zip still uses the same legacy-compatible entry layout`() {
        val source = File(tempFolder.root, "backup-source").apply { mkdirs() }
        File(source, "bookshelf.json").writeText("""[{"name":"新书","author":"作者二"}]""")
        File(source, "config.xml").writeText(LEGACY_CONFIG_XML)
        File(source, "bookMarking.json").writeText("[]")
        File(source, "servers.json").writeText("encrypted-servers-blob")
        val bubbleDir = File(source, Backup.bubblePackagesDirName)
        File(bubbleDir, "demo").apply { mkdirs() }
        File(bubbleDir, "demo/bubble.json").writeText(LEGACY_BUBBLE_JSON)

        val files = source.listFiles().orEmpty().toList()
        val zipFile = File(tempFolder.root, "new-backup.zip")
        // 与 Backup.backup 相同的 ZipUtils.zipFiles(Collection<File>, File, comment) 路径。
        assertTrue(ZipUtils.zipFiles(files, zipFile, null))

        val restored = File(tempFolder.root, "restore-new")
        ZipUtils.unZipToPath(zipFile, restored)

        val topLevel = restored.listFiles().orEmpty().map { it.name }.toSet()
        assertEquals(
            setOf("bookshelf.json", "config.xml", "bookMarking.json", "servers.json", Backup.bubblePackagesDirName),
            topLevel,
        )
        assertTrue(File(restored, "config.xml").isFile)
        assertTrue(File(restored, "${Backup.bubblePackagesDirName}/demo/bubble.json").isFile)
        assertFalse("新版备份不应包含旧版 bubblePackages.zip", File(restored, Backup.legacyBubblePackagesFileName).exists())
        // 没有新增任何恢复必需的顶层条目（备份 zip 的顶层仍是原有 json/xml + 可选 bubblePackages/）。
        assertEquals(5, topLevel.size)
    }

    @Test
    fun `legacy and dated remote backup names remain restorable and marked correctly`() {
        val names = listOf(
            "backup.zip",
            "backup2024-05-01.zip",
            "backup2024-05-01-Pixel-7.zip",
            "backup-old.zip",
        )
        val backups = names.map { name ->
            assertNotNull(name, WebDavBackupPolicy.toWebDavBackup(name, lastModify = 1L))
            WebDavBackupPolicy.toWebDavBackup(name, lastModify = 1L)!!
        }

        assertTrue(backups.all { WebDavBackupPolicy.isBackupFileName(it.name) })
        assertTrue(backups.first { it.name == "backup.zip" }.isLegacy)
        assertTrue(backups.first { it.name == "backup-old.zip" }.isLegacy)
        assertFalse(backups.first { it.name == "backup2024-05-01.zip" }.isLegacy)
        assertEquals("Pixel-7", backups.first { it.name == "backup2024-05-01-Pixel-7.zip" }.deviceName)
    }

    private fun zipBytes(vararg entries: Pair<String, String>): ByteArray =
        zipBytes(entries.associate { it.first to it.second.toByteArray(Charsets.UTF_8) })

    private fun zipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private companion object {
        const val LEGACY_BUBBLE_JSON =
            """{"name":"demo","dirName":"demo","svgTemplate":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\"><path d=\"M0 0h24v24H0z\"/></svg>","formatVersion":1}"""

        const val LEGACY_CONFIG_XML =
            """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <string name="webDavDir">legado</string>
                <string name="web_dav_url">https://dav.example.test/dav/</string>
                <boolean name="onlyLatestBackup" value="true" />
            </map>"""
    }
}
