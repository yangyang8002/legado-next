package io.legado.app.feature.watch

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.usecase.WebDavBackupUseCase
import io.legado.app.ui.main.MainActivity
import org.koin.core.context.GlobalContext

/**
 * 手表端 WebDAV 上传独立入口（Compose）。
 *
 * 入口形态：
 * - Wear OS：由 [WatchLauncherController] 在运行时启用 `WatchUploadLauncher` activity-alias，
 *   并禁用 `MainActivity` / `LauncherW` / `Launcher0..6` 旧桌面入口，因此手表桌面只有这一个合适入口。
 *   首次安装或 OTA 重装后若用户仍从旧图标进入，`MainActivity.onCreate` 会兜底跳转到本页，
 *   本页 `onCreate` 在 `setContent` 前完成组件切换。
 * - 手机：alias 默认 `enabled=false`，[WatchLauncherController] 什么都不做，不产生第二个桌面图标；
 *   但 Activity 本身 `exported=true`，可用显式 Intent 在手机模拟器调试圆/方布局：
 *   `adb shell am start -n io.legato.kazusa.debug/io.legado.app.feature.watch.WatchUploadActivity \
 *      --es watch_preview_shape round --ei watch_preview_size_dp 192`
 *
 * 使用轻量 [ComponentActivity] + 自带深色 Material 主题，不继承手机端 BaseComposeActivity
 * （后者会绑定 AppCompat/LegadoTheme/启动图，不适合 192dp 圆屏且无必要）。
 */
class WatchUploadActivity : ComponentActivity() {

    private val viewModel: WatchUploadViewModel by viewModels {
        WatchUploadViewModel.factory(
            backupSettingsGateway = GlobalContext.get().get<BackupSettingsGateway>(),
            webDavBackupUseCase = GlobalContext.get().get<WebDavBackupUseCase>(),
        )
    }

    private var hasResumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 仅在 Wear OS 生效：先启用 WatchUploadLauncher alias，再禁用 MainActivity/Launcher* 旧入口。
        // 此时本 Activity 已由系统启动；禁用组件使用 PackageManager.DONT_KILL_APP，不会切断本次启动。
        WatchLauncherController.promoteWatchLauncher(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val previewShape = parsePreviewShape(intent.getStringExtra(EXTRA_PREVIEW_SHAPE))
        val previewSizeDp = readPreviewSizeDp()
        val initialSavedShape = if (previewShape == null) {
            WatchDisplayPreferences.readShape(applicationContext)
        } else {
            null
        }
        val initialShowShapeSetup =
            previewShape == null && !WatchDisplayPreferences.isShapeSetupComplete(applicationContext)
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            var savedShapeName by rememberSaveable {
                mutableStateOf(initialSavedShape?.name)
            }
            var showShapeSetup by rememberSaveable { mutableStateOf(initialShowShapeSetup) }
            val savedShape = savedShapeName?.let { name ->
                runCatching { WatchScreenShape.valueOf(name) }.getOrNull()
            }
            fun applyShape(shape: WatchScreenShape, completeSetup: Boolean = false) {
                savedShapeName = shape.name
                if (previewShape == null) {
                    WatchDisplayPreferences.saveShape(applicationContext, shape)
                    if (completeSetup) {
                        WatchDisplayPreferences.markShapeSetupComplete(applicationContext)
                    }
                }
            }
            WatchUploadScreen(
                state = state,
                onIntent = viewModel::onIntent,
                effects = viewModel.effects,
                previewShape = previewShape,
                previewSizeDp = previewSizeDp,
                savedShape = savedShape,
                showShapeSetup = showShapeSetup,
                onShapeChange = { shape -> applyShape(shape) },
                onShapeSetupNext = { shape ->
                    applyShape(shape, completeSetup = true)
                    showShapeSetup = false
                    // 形状选择完成后直接进入手表首页；未配置 WebDAV 时不再强制跳到配置表单，
                    // 首页会提示未配置，用户可点「立即上传」时再配置，也可点「稍后」退出。
                },
                onExit = { finish() },
                onOpenFullApp = { openFullApp() },
            )
        }
    }

    /**
     * 「配置」按钮隐藏入口：启动完整 Legado 主页并结束独立的 Watch Backup 任务。
     * 与桌面点「Legado Next」相同的 MainActivity；若完整 App 任务仍在，会将其带回前台。
     */
    private fun openFullApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        startActivity(intent)
        finish()
    }

    override fun onResume() {
        super.onResume()
        // 首次进入由 ViewModel.init 检查；之后从后台回来时刷新连接与云端版本。
        if (!hasResumedOnce) {
            hasResumedOnce = true
        } else {
            viewModel.onIntent(WatchUploadIntent.Refresh)
        }
    }

    private fun parsePreviewShape(raw: String?): WatchScreenShape? = when (raw?.trim()?.lowercase()) {
        PREVIEW_SHAPE_ROUND -> WatchScreenShape.Round
        PREVIEW_SHAPE_SQUARE -> WatchScreenShape.Square
        else -> null
    }

    private fun readPreviewSizeDp(): Float? {
        val raw = intent.extras?.get(EXTRA_PREVIEW_SIZE_DP) ?: return null
        val value = when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull()
            else -> null
        } ?: return null
        if (!value.isFinite() || value <= 0f) return null
        return value.coerceIn(MIN_PREVIEW_SIZE_DP, MAX_PREVIEW_SIZE_DP)
    }

    companion object {
        /** 调试 extra：`round` / `square`；缺省时跟随 `Configuration.isScreenRound`。 */
        const val EXTRA_PREVIEW_SHAPE = "watch_preview_shape"

        /** 调试 extra：模拟手表短边 dp（120–320，常用 192/240）；配合 shape 在手机上看真实小屏画框。 */
        const val EXTRA_PREVIEW_SIZE_DP = "watch_preview_size_dp"
        const val PREVIEW_SHAPE_ROUND = "round"
        const val PREVIEW_SHAPE_SQUARE = "square"
        private const val MIN_PREVIEW_SIZE_DP = 120f
        private const val MAX_PREVIEW_SIZE_DP = 320f
    }
}
