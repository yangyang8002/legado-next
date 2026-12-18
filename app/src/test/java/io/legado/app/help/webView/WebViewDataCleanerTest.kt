package io.legado.app.help.webView

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WebViewDataCleanerTest {

    private lateinit var testDirectory: File

    @Before
    fun setUp() {
        testDirectory = Files.createTempDirectory("webview-data-cleaner").toFile()
    }

    @After
    fun tearDown() {
        testDirectory.deleteRecursively()
    }

    @Test
    fun clearDataDirectories_clearsStandardAndHuaweiWebViewData() {
        val webViewDirectory = File(testDirectory, "app_webview").apply {
            File(this, "Default/Local Storage/data").createFileWithParents()
        }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview").apply {
            File(this, "Default/Cookies").createFileWithParents()
        }

        assertTrue(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
        assertTrue(webViewDirectory.isDirectory)
        assertTrue(webViewDirectory.listFiles().isNullOrEmpty())
        assertFalse(huaweiWebViewDirectory.exists())
    }

    @Test
    fun clearDataDirectories_acceptsAlreadyEmptyDirectories() {
        val webViewDirectory = File(testDirectory, "app_webview").apply { mkdirs() }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview").apply { mkdirs() }

        assertTrue(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
        assertTrue(webViewDirectory.isDirectory)
        assertFalse(huaweiWebViewDirectory.exists())
    }

    @Test
    fun clearDataDirectories_reportsFailureWhenHuaweiDirectoryCannotBeDeleted() {
        val webViewDirectory = File(testDirectory, "app_webview").apply { mkdirs() }
        val huaweiWebViewDirectory = object : File(testDirectory, "app_hws_webview") {
            override fun exists() = true
            override fun isDirectory() = true
            override fun listFiles(): Array<File> = emptyArray()
            override fun delete() = false
        }

        assertFalse(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
    }

    @Test
    fun clearDataDirectories_clearsNestedContentAndIsRepeatable() {
        val webViewDirectory = File(testDirectory, "app_webview").apply {
            File(this, "Default/Local Storage/leveldb/000001.log").createFileWithParents()
            File(this, "Default/IndexedDB/https_example_0.indexeddb.leveldb/data").createFileWithParents()
        }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview").apply {
            File(this, "Default/Cookies").createFileWithParents()
            File(this, "Default/Local Storage/data").createFileWithParents()
        }

        assertTrue(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
        assertTrue(webViewDirectory.isDirectory)
        assertTrue(webViewDirectory.listFiles().isNullOrEmpty())
        assertFalse(huaweiWebViewDirectory.exists())

        // 第二次清理时华为目录已不存在、标准目录为空，仍应视为成功（保留原有幂等行为）。
        assertTrue(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
    }

    @Test
    fun clearDataDirectories_reportsFailureWhenStandardDirectoryIsARegularFile() {
        val webViewDirectory = File(testDirectory, "app_webview").apply {
            parentFile?.mkdirs()
            writeText("not a directory")
        }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview").apply {
            File(this, "Default/Cookies").createFileWithParents()
        }

        assertFalse(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
        // 标准目录失败不应阻止继续清理华为目录
        assertFalse(huaweiWebViewDirectory.exists())
        assertEquals(
            listOf(webViewDirectory),
            clearDataDirectoriesWithFailures(webViewDirectory, File(testDirectory, "missing_hws")),
        )
    }

    @Test
    fun clearDataDirectoriesWithFailures_reportsEveryFailedDirectory() {
        val webViewDirectory = object : File(testDirectory, "app_webview") {
            override fun exists() = true
            override fun isDirectory() = true
            override fun listFiles(): Array<File> = arrayOf(File(this, "locked"))
        }
        val huaweiWebViewDirectory = object : File(testDirectory, "app_hws_webview") {
            override fun exists() = true
            override fun isDirectory() = true
            override fun listFiles(): Array<File> = emptyArray()
            override fun delete() = false
        }

        val failures = clearDataDirectoriesWithFailures(webViewDirectory, huaweiWebViewDirectory)
        assertEquals(listOf(webViewDirectory, huaweiWebViewDirectory), failures)
        assertFalse(clearDataDirectories(webViewDirectory, huaweiWebViewDirectory))
    }

    @Test
    fun webViewDirectoryNames_matchStandardAndHuaweiDataDirs() {
        assertEquals("app_webview", WebViewDataCleaner.STANDARD_WEBVIEW_DIRECTORY)
        assertEquals("app_hws_webview", WebViewDataCleaner.HUAWEI_WEBVIEW_DIRECTORY)
    }

    private fun File.createFileWithParents() {
        parentFile?.mkdirs()
        createNewFile()
    }
}
