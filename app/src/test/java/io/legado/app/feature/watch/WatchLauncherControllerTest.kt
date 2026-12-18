package io.legado.app.feature.watch

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯 JVM 测试：不依赖真实 PackageManager / Robolectric，验证运行时 launcher 切换的
 * component 名称、packageName 传递、alias 优先与失败容错；真实 PackageManager 调用由
 * Wear OS 模拟器安装验证覆盖。
 */
class WatchLauncherControllerTest {

    private val debugPackage = "io.legato.kazusa.debug"

    private val expectedLegacyClasses = listOf(
        "io.legado.app.ui.main.MainActivity",
        "io.legado.app.ui.main.LauncherW",
        "io.legado.app.ui.main.Launcher0",
        "io.legado.app.ui.main.Launcher1",
        "io.legado.app.ui.main.Launcher2",
        "io.legado.app.ui.main.Launcher3",
        "io.legado.app.ui.main.Launcher4",
        "io.legado.app.ui.main.Launcher5",
        "io.legado.app.ui.main.Launcher6",
    )

    @Test
    fun componentPlanUsesDebugApplicationIdAndManifestFullClassNames() {
        val plan = WatchLauncherController.buildComponentPlan("  $debugPackage  ")
        assertEquals(debugPackage, plan.packageName)
        assertEquals("io.legado.app.feature.watch.WatchUploadLauncher", plan.aliasClass)
        assertEquals(expectedLegacyClasses, plan.disableClasses)
        assertEquals(9, plan.disableClasses.size)
        assertEquals(9, plan.disableClasses.toSet().size)
        // 旧入口必须覆盖 MainActivity、LauncherW 与 Launcher0..6，防止手表桌面残留第二个图标。
        assertTrue(plan.disableClasses.contains("io.legado.app.ui.main.MainActivity"))
        assertTrue(plan.disableClasses.contains("io.legado.app.ui.main.LauncherW"))
        (0..6).forEach { index ->
            assertTrue(plan.disableClasses.contains("io.legado.app.ui.main.Launcher$index"))
        }
    }

    @Test
    fun phoneDoesNotTouchAnyComponent() {
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        val warnings = mutableListOf<String>()
        val result = WatchLauncherController.promoteWatchLauncherIfNeeded(
            packageName = debugPackage,
            isWatch = false,
            setEnabled = { pkg, cls, enabled -> calls += Triple(pkg, cls, enabled) },
            onWarning = { message, _ -> warnings += message },
        )
        assertFalse(result)
        assertTrue(calls.isEmpty())
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun watchEnablesAliasFirstThenDisablesMainAndAllLaunchIcons() {
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        val warnings = mutableListOf<String>()
        val result = WatchLauncherController.promoteWatchLauncherIfNeeded(
            packageName = debugPackage,
            isWatch = true,
            setEnabled = { pkg, cls, enabled -> calls += Triple(pkg, cls, enabled) },
            onWarning = { message, _ -> warnings += message },
        )

        assertTrue(result)
        assertTrue(warnings.isEmpty())
        assertEquals(10, calls.size)
        // alias 必须最先启用；后续才会禁用旧入口。
        assertEquals(
            Triple(debugPackage, "io.legado.app.feature.watch.WatchUploadLauncher", true),
            calls.first(),
        )
        val disableCalls = calls.drop(1)
        assertTrue(disableCalls.all { !it.third })
        assertTrue(disableCalls.all { it.first == debugPackage })
        assertEquals(expectedLegacyClasses, disableCalls.map { it.second })
    }

    @Test
    fun aliasEnableFailureAbortsWithoutDisablingLegacyEntries() {
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        val warnings = mutableListOf<String>()
        val result = WatchLauncherController.promoteWatchLauncherIfNeeded(
            packageName = debugPackage,
            isWatch = true,
            setEnabled = { pkg, cls, enabled ->
                calls += Triple(pkg, cls, enabled)
                if (cls == WatchLauncherController.WATCH_UPLOAD_LAUNCHER_CLASS) {
                    throw SecurityException("alias denied")
                }
            },
            onWarning = { message, _ -> warnings += message },
        )
        assertFalse(result)
        assertEquals(1, calls.size)
        assertEquals("io.legado.app.feature.watch.WatchUploadLauncher", calls.single().second)
        assertTrue(calls.single().third)
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("Failed to enable"))
    }

    @Test
    fun oneLegacyDisableFailureStillAttemptsRemainingComponents() {
        val calls = mutableListOf<Triple<String, String, Boolean>>()
        val warnings = mutableListOf<String>()
        val result = WatchLauncherController.promoteWatchLauncherIfNeeded(
            packageName = debugPackage,
            isWatch = true,
            setEnabled = { pkg, cls, enabled ->
                calls += Triple(pkg, cls, enabled)
                if (cls == "io.legado.app.ui.main.MainActivity") {
                    throw IllegalArgumentException("component missing")
                }
            },
            onWarning = { message, _ -> warnings += message },
        )
        assertFalse(result)
        assertEquals(10, calls.size)
        val disabledClasses = calls.filter { !it.third }.map { it.second }
        assertEquals(expectedLegacyClasses, disabledClasses)
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().contains("MainActivity"))
    }

    @Test
    fun watchFeatureDetectionIsSafeWhenPredicateThrows() {
        assertTrue(WatchLauncherController.isWatchDevice { true })
        assertFalse(WatchLauncherController.isWatchDevice { false })
        // 探测异常时保守当作手机，绝不能在手机上误禁用 MainActivity。
        assertFalse(
            WatchLauncherController.isWatchDevice {
                throw SecurityException("package manager unavailable")
            }
        )
    }

    @Test
    fun watchFeatureOrUiModeWatchIsDetected() {
        assertTrue(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = true,
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                smallestScreenWidthDp = 411,
                isScreenRound = false,
            )
        )
        assertTrue(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = false,
                uiModeType = Configuration.UI_MODE_TYPE_WATCH,
                smallestScreenWidthDp = 411,
                isScreenRound = false,
            )
        )
    }

    @Test
    fun smallOrRoundWatchWithoutFeatureStillUsesWatchUploader() {
        // 个别国产/旧圆屏手表不声明 FEATURE_WATCH：192dp 圆屏仍必须进入手表上传页。
        assertTrue(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = false,
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                smallestScreenWidthDp = 192,
                isScreenRound = true,
            )
        )
        // 圆屏兜底允许到 320dp；再大且非圆屏则按手机处理。
        assertTrue(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = false,
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                smallestScreenWidthDp = 300,
                isScreenRound = true,
            )
        )
    }

    @Test
    fun normalPhoneIsNotMistakenForWatch() {
        assertFalse(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = false,
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                smallestScreenWidthDp = 360,
                isScreenRound = false,
            )
        )
        assertFalse(
            WatchLauncherController.isWatchDevice(
                hasWatchFeature = false,
                uiModeType = Configuration.UI_MODE_TYPE_NORMAL,
                smallestScreenWidthDp = 411,
                isScreenRound = false,
            )
        )
    }
}
