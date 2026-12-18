package io.legado.app.help.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.constant.PreferKey
import io.legado.app.data.appDb
import io.legado.app.help.config.AppConfigStore
import io.legado.app.help.config.compatDsString
import io.legado.app.utils.compress.ZipUtils
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 真实恢复入口的旧备份兼容测试（在 API 29 模拟器运行）：
 *
 * 1. 生成一个仅有旧版条目的 `backup2024-05-01.zip`：`config.xml` 写入唯一标记的
 *    webDavDir/webDavUrl（webDavDeviceName 按设计属于设备专属设置，不入备份，这里顺带验证
 *    它不会被旧备份覆盖），`servers.json` 用旧版明文 JSON 数组格式写入唯一服务器；
 * 2. 用 `ZipUtils.unZipToPath` 解压到临时目录（与 AppWebDav.restoreWebDav 相同）；
 * 3. 调用 `Restore.restoreLocked` —— 它是 `Restore.restoreUnzipped` 的公开入口，
 *    内部直接执行同一恢复逻辑（并持有 BackupRestoreLock）；
 * 4. 断言配置项与旧服务器确实落地到应用设置/数据库。
 *
 * 测试只使用随机标记与高位随机 server id，并在 @After 恢复原设置、删除测试服务器与临时文件，
 * 因此不会覆盖模拟器上已有的配置或用户服务器。
 */
@RunWith(AndroidJUnit4::class)
class LegacyBackupRestoreTest {

    private lateinit var testDir: File
    private var originalWebDavDir: String = "legado"
    private var originalWebDavUrl: String = ""
    private var originalWebDavDeviceName: String = ""
    private var serverId: Long = 0L

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = AppConfigStore.preferences
        originalWebDavDir = preferences.compatDsString(PreferKey.webDavDir) ?: "legado"
        originalWebDavUrl = preferences.compatDsString(PreferKey.webDavUrl).orEmpty()
        originalWebDavDeviceName = preferences.compatDsString(PreferKey.webDavDeviceName).orEmpty()
        testDir = File(context.cacheDir, "legacy-backup-restore-${UUID.randomUUID()}")
            .apply { mkdirs() }
        // 远高于默认服务器 id 的空间，碰撞概率可以忽略。
        serverId = 6_100_000_000_000L + (System.nanoTime() and 0x0FFF_FFFFL)
    }

    @After
    fun tearDown() {
        if (serverId != 0L) {
            runCatching { appDb.serverDao.delete(serverId) }
        }
        runCatching {
            runBlocking {
                AppConfigStore.putAllAndAwait(
                    mapOf(
                        PreferKey.webDavDir to originalWebDavDir,
                        PreferKey.webDavUrl to originalWebDavUrl,
                        PreferKey.webDavDeviceName to originalWebDavDeviceName,
                    )
                )
            }
        }
        runCatching { testDir.deleteRecursively() }
    }

    @Test
    fun legacyBackupZipRestoresConfigXmlAndPlainServersJsonThroughRealRestore() {
        val markerDir = "legacy-probe-dir-${UUID.randomUUID()}"
        val markerUrl = "https://legacy-probe-${UUID.randomUUID()}.example.test/dav/"
        val markerDevice = "legacy-probe-device-${UUID.randomUUID()}"
        val serverName = "legacy-probe-server-${UUID.randomUUID()}"
        val configXml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n" +
            "<map>\n" +
            "    <string name=\"webDavDir\">$markerDir</string>\n" +
            "    <string name=\"web_dav_url\">$markerUrl</string>\n" +
            "    <string name=\"webDavDeviceName\">$markerDevice</string>\n" +
            "</map>"
        // 旧版 Legado 备份中的 servers.json 是明文 JSON 数组；新版本加密格式是
        // 无法被 JSON 解析的单个字符串（由 BackupAES 产生），两者在 Restore 中都能识别。
        val serversJson = """[{"id":$serverId,"name":"$serverName","type":"WEBDAV","config":"{\"url\":\"https://legacy.example.test/dav/\",\"username\":\"legacy-user\",\"password\":\"legacy-pass\"}","sortNumber":0}]"""

        val legacyZip = File(testDir, "backup2024-05-01.zip")
        val unzipped = File(testDir, "unzipped").apply { mkdirs() }
        ZipOutputStream(legacyZip.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("config.xml"))
            zip.write(configXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("servers.json"))
            zip.write(serversJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        val extracted = ZipUtils.unZipToPath(legacyZip, unzipped)
        assertEquals(
            setOf("config.xml", "servers.json"),
            extracted.map { it.name }.toSet(),
        )
        assertFalse("旧版 zip 不含 bubblePackages/ 目录", File(unzipped, "bubblePackages").exists())
        assertFalse("旧版 zip 不含 bubblePackages.zip", File(unzipped, "bubblePackages.zip").exists())

        // 与 AppWebDav.restoreWebDav 相同：解压后进入 Restore.restoreUnzipped。
        // restoreLocked 是 Restore 的公开入口，内部直接调用 restoreUnzipped 并持有恢复锁。
        runBlocking {
            Restore.restoreLocked(unzipped.absolutePath)
        }

        val restoredServer = appDb.serverDao.get(serverId)
        assertNotNull("旧版 servers.json 的服务器应被恢复进数据库", restoredServer)
        val server = restoredServer!!
        assertEquals(serverName, server.name)
        val webDavConfig = server.getWebDavConfig()
        assertNotNull("旧服务器里的 WebDAV 配置应能解析", webDavConfig)
        val config = webDavConfig!!
        assertEquals("https://legacy.example.test/dav/", config.url)
        assertEquals("legacy-user", config.username)
        assertEquals("legacy-pass", config.password)

        val restoredPreferences = AppConfigStore.preferences
        assertEquals(
            "config.xml 中的 webDavDir 应恢复到设置",
            markerDir,
            restoredPreferences.compatDsString(PreferKey.webDavDir),
        )
        assertEquals(
            "config.xml 中的 webDavUrl 应恢复到设置",
            markerUrl,
            restoredPreferences.compatDsString(PreferKey.webDavUrl),
        )
        // webDavDeviceName 属于 alwaysIgnoredPreferenceKeys（设备专属，不能从别的设备覆盖），
        // 所以旧备份里即使出现这个键，恢复后也必须保持本机原值。
        assertEquals(
            "设备专属的 webDavDeviceName 不应被旧备份覆盖",
            originalWebDavDeviceName.orEmpty(),
            restoredPreferences.compatDsString(PreferKey.webDavDeviceName).orEmpty(),
        )
    }
}
