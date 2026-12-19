package io.legado.app.feature

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.settings.BackupSettings
import io.legado.app.feature.backup.BackupCenterScreen
import io.legado.app.feature.backup.BackupCenterUiState
import io.legado.app.feature.backup.BackupUploadStatus
import io.legado.app.feature.backup.BackupUploadUi
import io.legado.app.feature.backup.BackupVersionUi
import io.legado.app.feature.watch.WatchScreenShape
import io.legado.app.feature.watch.WatchUploadScreen
import io.legado.app.feature.watch.WatchUploadStatus
import io.legado.app.feature.watch.WatchUploadUiState
import io.legado.app.ui.theme.AppTheme
import io.legado.app.domain.model.settings.AppUiConfiguration
import kotlinx.collections.immutable.persistentListOf
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import splitties.init.injectAsAppCtx
import java.io.File

/**
 * 设计验收截图：输出到 `app/build/outputs/next-screenshots/`，不参与断言布局细节（语义/行为测试见
 * BackupCenterViewModelTest、WatchUploadViewModelTest 等）。手动运行：
 * `.\gradlew.bat :app:testAppCoreDebugUnitTest --tests "io.legado.app.feature.NextUiScreenshotTest"`
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w412dp-h915dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NextUiScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private val outputDir: File by lazy {
        File("build/outputs/next-screenshots").absoluteFile
    }

    @Before
    fun setUp() {
        RuntimeEnvironment.getApplication().injectAsAppCtx()
        outputDir.mkdirs()
    }

    @Test
    fun backupCenterHome() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration()) {
                    Box(Modifier.fillMaxSize().testTag("shot-root")) {
                        BackupCenterScreen(
                            state = readyState(),
                            onIntent = {},
                            onBackClick = {},
                            snackbarHostState = remember { SnackbarHostState() },
                        )
                    }
                }
            }
        }
        capture("backup-center-phone-home")
    }

    @Test
    fun backupCenterUploadingAndLegacyVersion() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration()) {
                    Box(Modifier.fillMaxSize().testTag("shot-root")) {
                        BackupCenterScreen(
                            state = readyState().copy(
                                upload = BackupUploadUi(
                                    status = BackupUploadStatus.RUNNING,
                                    stage = WebDavBackupStage.UPLOADING,
                                    bytesSent = 1_671_168L,
                                    totalBytes = 2_621_440L,
                                    attempt = 2,
                                    maxAttempts = 3,
                                )
                            ),
                            onIntent = {},
                            onBackClick = {},
                            snackbarHostState = remember { SnackbarHostState() },
                        )
                    }
                }
            }
        }
        capture("backup-center-phone-uploading")
    }

    @Test
    fun backupCenterLegacyVersionsScrolled() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration()) {
                    Box(Modifier.fillMaxSize().testTag("shot-root")) {
                        BackupCenterScreen(
                            state = readyState(),
                            onIntent = {},
                            onBackClick = {},
                            snackbarHostState = remember { SnackbarHostState() },
                        )
                    }
                }
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("backup2024-05-01.zip"))
        capture("backup-center-phone-legacy-version")
    }

    @Test
    fun watchRoundHome() {
        setWatchContent(shape = WatchScreenShape.Round, sizeDp = 192f, state = watchReadyState())
        capture("watch-round-home")
    }

    @Test
    fun watchRoundUnconfiguredHome() {
        setWatchContent(
            shape = WatchScreenShape.Round,
            sizeDp = 192f,
            state = WatchUploadUiState(
                configured = false,
                connection = WebDavConnectionState.Unconfigured,
            ),
        )
        capture("watch-round-unconfigured-home")
    }

    @Test
    fun watchRoundUploading() {
        setWatchContent(
            shape = WatchScreenShape.Round,
            sizeDp = 192f,
            state = watchReadyState().copy(
                upload = WatchUploadStatus.Uploading(
                    stage = WebDavBackupStage.UPLOADING,
                    bytesSent = 1_671_168L,
                    totalBytes = 2_621_440L,
                    attempt = 1,
                    maxAttempts = 3,
                )
            ),
        )
        capture("watch-round-uploading")
    }

    @Test
    fun watchSquareHome() {
        setWatchContent(shape = WatchScreenShape.Square, sizeDp = 192f, state = watchReadyState())
        capture("watch-square-home")
    }

    @Test
    fun watchSquareConfig() {
        setWatchContent(
            shape = WatchScreenShape.Square,
            sizeDp = 192f,
            state = watchReadyState().copy(
                editingConfig = true,
                configDraft = io.legado.app.feature.watch.WatchConfigDraft(
                    url = "https://dav.jianguoyun.com/dav/",
                    account = "reader@example.com",
                    password = "app-password",
                    deviceName = "Watch",
                ),
            ),
        )
        capture("watch-square-config")
    }

    private fun setWatchContent(
        shape: WatchScreenShape,
        sizeDp: Float,
        state: WatchUploadUiState,
    ) {
        compose.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xFF05070A))
                    .testTag("shot-root")
            ) {
                WatchUploadScreen(
                    state = state,
                    onIntent = {},
                    previewShape = shape,
                    previewSizeDp = sizeDp,
                )
            }
        }
    }

    private fun readyState() = BackupCenterUiState(
        settings = BackupSettings(
            webDavUrl = "https://dav.jianguoyun.com/dav/",
            webDavAccount = "reader@example.com",
            webDavPassword = "app-password",
            webDavDir = "legado",
            webDavDeviceName = "Mate 60 Pro",
            webDavVersionLimit = 5,
        ),
        connection = WebDavConnectionState.Ready,
        versions = persistentListOf(
            BackupVersionUi(
                name = "backup2026-12-18-Mate-60-Pro.zip",
                displayTime = "2026-12-18 22:10",
                displaySize = "2.4 MB",
                deviceName = "Mate 60 Pro",
                isLatest = true,
            ),
            BackupVersionUi(
                name = "backup2026-12-15-Pixel-9-Pro.zip",
                displayTime = "2026-12-15 08:30",
                displaySize = "2.2 MB",
                deviceName = "Pixel 9 Pro",
            ),
            BackupVersionUi(
                name = "backup2024-05-01.zip",
                displayTime = "2024-05-01 09:00",
                displaySize = "1.8 MB",
                isLegacy = true,
            ),
            BackupVersionUi(
                name = "backup.zip",
                displayTime = "",
                displaySize = "",
                isLegacy = true,
            ),
        ),
        versionsLoaded = true,
    )

    private fun watchReadyState() = WatchUploadUiState(
        configured = true,
        connection = WebDavConnectionState.Ready,
        lastBackupAt = System.currentTimeMillis() - 42 * 60_000L,
        versionCount = 4,
    )

    private fun capture(name: String) {
        compose.waitForIdle()
        val file = File(outputDir, "$name.png")
        file.outputStream().use { output ->
            compose.onNodeWithTag("shot-root").captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        println("SCREENSHOT ${file.absolutePath} (${file.length()} bytes)")
    }
}
