package io.legado.app.feature.watch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * 手表上传界面（圆屏 / 方屏共用一套状态与内容，仅布局策略不同）。
 *
 * - 圆屏：`LocalConfiguration.isScreenRound` 为 true → 内容列居中于安全圆内，宽度与上下留白
 *   来自 [computeWatchLayoutPolicy]，内容可纵向滚动，避免顶/底行被圆弧裁切。
 * - 方屏：紧凑整宽布局，左右仅 8/12dp 边距。
 * - 无手机端 top bar / sheet：所有反馈都是当前页内的紧凑面板；返回键在配置/上传中分别表示
 *   关闭配置 / 取消上传，其余情况交给系统退出。
 *
 * @param previewShape 调试用：在手机模拟器上强制圆/方形态；为 null 时跟随用户选择或配置。
 * @param previewSizeDp 调试用：把内容放进 192/240dp 的模拟手表画框里预览；为 null 时铺满窗口。
 * @param savedShape 用户在手表中明确选择的屏幕形态；为 null 且无 previewShape 时退回自动识别。
 * @param showShapeSetup 首次进入时显示圆屏 / 方屏选择页（带「下一步」）。
 * @param onShapeChange 用户在配置页切换屏幕形态时回调。
 * @param onShapeSetupNext 首次选择页点击「下一步」时回调，参数为最终选择的形态。
 */
@Composable
fun WatchUploadScreen(
    state: WatchUploadUiState,
    onIntent: (WatchUploadIntent) -> Unit,
    effects: Flow<WatchUploadEffect> = emptyFlow(),
    previewShape: WatchScreenShape? = null,
    previewSizeDp: Float? = null,
    savedShape: WatchScreenShape? = null,
    showShapeSetup: Boolean = false,
    onShapeChange: ((WatchScreenShape) -> Unit)? = null,
    onShapeSetupNext: ((WatchScreenShape) -> Unit)? = null,
    onExit: () -> Unit = {},
    onOpenFullApp: () -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val autoShape = if (configuration.isScreenRound) WatchScreenShape.Round else WatchScreenShape.Square
    // 首次选择页的本地草稿：点击圆屏/方屏立即重排，点「下一步」才由宿主持久化。
    var setupDraft by remember(showShapeSetup) {
        mutableStateOf(previewShape ?: savedShape ?: autoShape)
    }
    val shape = if (showShapeSetup) {
        setupDraft
    } else {
        previewShape ?: savedShape ?: autoShape
    }
    val actualWidth = configuration.screenWidthDp.toFloat().coerceAtLeast(1f)
    val actualHeight = configuration.screenHeightDp.toFloat().coerceAtLeast(1f)
    val policy = remember(shape, actualWidth, actualHeight, previewSizeDp) {
        val width = previewSizeDp ?: actualWidth
        val height = previewSizeDp ?: actualHeight
        computeWatchLayoutPolicy(width, height, shape == WatchScreenShape.Round)
    }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(effects) {
        effects.collect { effect ->
            when (effect) {
                WatchUploadEffect.HideKeyboard -> focusManager.clearFocus()
                WatchUploadEffect.OpenFullApp -> onOpenFullApp()
            }
        }
    }

    WatchUploadTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
                contentAlignment = Alignment.Center,
            ) {
                if (previewSizeDp != null) {
                    val frameShape = if (shape == WatchScreenShape.Round) {
                        CircleShape
                    } else {
                        RoundedCornerShape(28.dp)
                    }
                    Box(
                        modifier = Modifier
                            .size(previewSizeDp.dp)
                            .clip(frameShape)
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        WatchUploadContent(
                            state = state,
                            onIntent = onIntent,
                            policy = policy,
                            shape = shape,
                            showShapeSetup = showShapeSetup,
                            onShapeChange = { newShape ->
                                if (showShapeSetup) setupDraft = newShape else onShapeChange?.invoke(newShape)
                            },
                            onShapeSetupNext = { onShapeSetupNext?.invoke(shape) },
                            onExit = onExit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    WatchUploadContent(
                        state = state,
                        onIntent = onIntent,
                        policy = policy,
                        shape = shape,
                        showShapeSetup = showShapeSetup,
                        onShapeChange = { newShape ->
                            if (showShapeSetup) setupDraft = newShape else onShapeChange?.invoke(newShape)
                        },
                        onShapeSetupNext = { onShapeSetupNext?.invoke(shape) },
                        onExit = onExit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchUploadContent(
    state: WatchUploadUiState,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
    shape: WatchScreenShape,
    showShapeSetup: Boolean,
    onShapeChange: (WatchScreenShape) -> Unit,
    onShapeSetupNext: () -> Unit,
    onExit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // 配置页返回 = 放弃编辑；上传中返回 = 取消上传并留在首页提示。其余交给系统返回/退出。
    BackHandler(enabled = state.editingConfig || state.uploading) {
        if (state.editingConfig) {
            onIntent(WatchUploadIntent.CloseConfig)
        } else {
            onIntent(WatchUploadIntent.CancelUpload)
        }
    }

    // 首次选择页不依赖自动识别的形状：始终使用圆屏安全区布局，保证即使设备误报为方屏，
    // 「圆屏 / 方屏」与「下一步」也完整落在可见、可点击的中央区域内。
    val contentPolicy = if (showShapeSetup) {
        remember(policy.screenWidthDp, policy.screenHeightDp) {
            computeWatchLayoutPolicy(policy.screenWidthDp, policy.screenHeightDp, isRound = true)
        }
    } else {
        policy
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            showShapeSetup -> ShapeSetupPanel(
                shape = shape,
                onShapeChange = onShapeChange,
                onNext = onShapeSetupNext,
                policy = contentPolicy,
            )
            state.editingConfig -> ConfigPanel(
                state = state,
                onIntent = onIntent,
                policy = contentPolicy,
                shape = shape,
                onShapeChange = onShapeChange,
            )
            state.upload is WatchUploadStatus.Uploading ->
                UploadProgressPanel(state.upload, onIntent, contentPolicy)
            state.upload is WatchUploadStatus.Success ->
                UploadSuccessPanel(state.upload, state.lastBackupAt, onIntent, contentPolicy)
            state.upload is WatchUploadStatus.Failed ->
                UploadFailedPanel(state.upload, onIntent, contentPolicy)
            else -> HomePanel(state, onIntent, contentPolicy, onExit)
        }
    }
}

/**
 * 两种形态的统一内容容器：
 * - 圆屏：限定列宽在安全圆内居中，纵向可滚动；内容不足一屏时垂直居中，超出时从顶部开始滚动，
 *   上下留白避免首/尾行贴到圆弧。
 * - 方屏：整宽紧凑布局，纵向可滚动，顶部对齐。
 */
@Composable
private fun WatchPanel(
    policy: WatchLayoutPolicy,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (policy.shape == WatchScreenShape.Round) {
        BoxWithConstraints(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val viewportHeight = maxOf(1.dp, minOf(policy.safeZoneDiameterDp.dp, maxHeight))
            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .width(policy.contentWidthDp.dp)
                    .height(viewportHeight)
                    .verticalScroll(scrollState),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .padding(vertical = policy.verticalPaddingDp.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(
                        policy.itemSpacingDp.dp,
                        Alignment.CenterVertically,
                    ),
                    content = content,
                )
            }
        }
    } else {
        val scrollState = rememberScrollState()
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    horizontal = policy.horizontalPaddingDp.dp,
                    vertical = policy.verticalPaddingDp.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(policy.itemSpacingDp.dp),
            content = content,
        )
    }
}

/**
 * 首次进入的「圆屏 / 方屏」选择页：只保留一个标题、两个形态选项和一个「下一步」，
 * 保证 192dp 圆屏首屏无需滚动即可点击。选择会立即按对应策略重排预览，点下一步后持久化。
 */
@Composable
private fun ShapeSetupPanel(
    shape: WatchScreenShape,
    onShapeChange: (WatchScreenShape) -> Unit,
    onNext: () -> Unit,
    policy: WatchLayoutPolicy,
) {
    WatchPanel(policy) {
        Text(
            text = stringResource(R.string.watch_upload_shape_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WatchShapeOption(
                text = stringResource(R.string.watch_upload_shape_round),
                selected = shape == WatchScreenShape.Round,
                onClick = { onShapeChange(WatchScreenShape.Round) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
            WatchShapeOption(
                text = stringResource(R.string.watch_upload_shape_square),
                selected = shape == WatchScreenShape.Square,
                onClick = { onShapeChange(WatchScreenShape.Square) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
        }
        WatchPrimaryButton(
            text = stringResource(R.string.watch_upload_shape_next),
            onClick = onNext,
            policy = policy,
        )
    }
}

@Composable
private fun WatchShapeOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    policy: WatchLayoutPolicy,
    modifier: Modifier = Modifier,
) {
    val content: @Composable () -> Unit = {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val shapeModifier = modifier
        .height(policy.secondaryButtonHeightDp.dp)
        .semantics { this.selected = selected }
    if (selected) {
        Button(
            onClick = onClick,
            modifier = shapeModifier,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            content = { content() },
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            modifier = shapeModifier,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            content = { content() },
        )
    }
}

@Composable
private fun HomePanel(
    state: WatchUploadUiState,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
    onExit: () -> Unit,
) {
    when {
        !state.configured -> UnconfiguredPanel(policy, onIntent, onExit)
        state.connection is WebDavConnectionState.Failed ->
            ConnectionFailedPanel(state.connection, policy, onIntent)
        state.connection is WebDavConnectionState.Ready -> ReadyPanel(state, policy, onIntent)
        else -> ConnectionPendingPanel(state.connection, policy, onIntent)
    }
}

@Composable
private fun UnconfiguredPanel(
    policy: WatchLayoutPolicy,
    onIntent: (WatchUploadIntent) -> Unit,
    onExit: () -> Unit,
) {
    WatchPanel(policy) {
        ConnectionStatusRow(
            text = stringResource(R.string.watch_upload_unconfigured_title),
            color = WatchUploadColors.Warning,
        )
        Text(
            text = stringResource(R.string.watch_upload_unconfigured_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        WatchPrimaryButton(
            text = stringResource(R.string.watch_upload_backup_now),
            // 未配置时「立即上传」即配置入口：同样支持连续 5 次点击进入完整主页。
            onClick = { onIntent(WatchUploadIntent.TapConfig) },
            policy = policy,
        )
        WatchSecondaryButton(
            text = stringResource(R.string.watch_upload_later),
            onClick = onExit,
            policy = policy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ReadyPanel(
    state: WatchUploadUiState,
    policy: WatchLayoutPolicy,
    onIntent: (WatchUploadIntent) -> Unit,
) {
    val relative = relativeBackupTime(System.currentTimeMillis(), state.lastBackupAt)
    val lastBackupText = if (relative != null) {
        stringResource(R.string.watch_upload_last_backup, watchRelativeTimeText(relative))
    } else {
        stringResource(R.string.watch_upload_no_backup)
    }
    WatchPanel(policy) {
        ConnectionStatusRow(
            text = stringResource(R.string.watch_upload_status_connected),
            color = WatchUploadColors.Success,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = lastBackupText,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (state.versionCount != null && policy.showVersionCountOnHome) {
                Text(
                    text = stringResource(R.string.watch_upload_version_count, state.versionCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.notice == WatchUploadNotice.UploadCancelled) {
                Text(
                    text = stringResource(R.string.watch_upload_cancelled),
                    style = MaterialTheme.typography.bodySmall,
                    color = WatchUploadColors.Warning,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        WatchPrimaryButton(
            text = stringResource(R.string.watch_upload_backup_now),
            onClick = { onIntent(WatchUploadIntent.BackupNow) },
            policy = policy,
            enabled = state.upload is WatchUploadStatus.Idle,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(policy.itemSpacingDp.dp),
        ) {
            WatchSecondaryButton(
                text = stringResource(R.string.watch_upload_refresh),
                onClick = { onIntent(WatchUploadIntent.Refresh) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
            WatchSecondaryButton(
                text = stringResource(R.string.watch_upload_config_action),
                onClick = { onIntent(WatchUploadIntent.TapConfig) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConnectionPendingPanel(
    connection: WebDavConnectionState,
    policy: WatchLayoutPolicy,
    onIntent: (WatchUploadIntent) -> Unit,
) {
    val checking = connection is WebDavConnectionState.Checking
    WatchPanel(policy) {
        ConnectionStatusRow(
            text = stringResource(
                if (checking) R.string.watch_upload_status_checking
                else R.string.watch_upload_status_idle
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (checking) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
            )
        }
        // 即使处于 Checking（例如极端情况下检查 Job 已丢失）也给出刷新入口，避免停转无操作。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(policy.itemSpacingDp.dp),
        ) {
            WatchPrimaryButton(
                text = stringResource(R.string.watch_upload_refresh),
                onClick = { onIntent(WatchUploadIntent.Refresh) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
            WatchSecondaryButton(
                text = stringResource(R.string.watch_upload_config_action),
                onClick = { onIntent(WatchUploadIntent.TapConfig) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConnectionFailedPanel(
    connection: WebDavConnectionState,
    policy: WatchLayoutPolicy,
    onIntent: (WatchUploadIntent) -> Unit,
) {
    val message = (connection as? WebDavConnectionState.Failed)?.message?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.watch_upload_connection_failed_unknown)
    WatchPanel(policy) {
        ConnectionStatusRow(
            text = stringResource(R.string.watch_upload_status_failed),
            color = WatchUploadColors.Error,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = if (policy.isCompact) 4 else 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        // 小屏上把“重试”和“配置”并排，保证失败原因较长时主操作仍在首屏内。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(policy.itemSpacingDp.dp),
        ) {
            WatchPrimaryButton(
                text = stringResource(R.string.watch_upload_retry),
                onClick = { onIntent(WatchUploadIntent.Refresh) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
            WatchSecondaryButton(
                text = stringResource(R.string.watch_upload_config_action),
                onClick = { onIntent(WatchUploadIntent.TapConfig) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UploadProgressPanel(
    status: WatchUploadStatus.Uploading,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
) {
    val fraction = status.fraction
    val percent = status.percent
    val progressDescription = if (percent != null) {
        stringResource(R.string.watch_upload_progress_content_description, percent)
    } else {
        stringResource(R.string.watch_upload_progress_content_description_indeterminate)
    }
    val ringSize = if (policy.isCompact) 48.dp else 78.dp
    val ringStroke = if (policy.isCompact) 4.dp else 5.dp
    val indeterminateSize = if (policy.isCompact) 26.dp else 42.dp
    WatchPanel(policy) {
        Text(
            text = watchStageLabel(status.stage),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Box(
            modifier = Modifier
                .size(ringSize)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (fraction != null) {
                CircularProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .size(ringSize)
                        .semantics { contentDescription = progressDescription },
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = ringStroke,
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(indeterminateSize)
                        .semantics { contentDescription = progressDescription },
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = if (policy.isCompact) 3.dp else 4.dp,
                )
            }
            if (percent != null) {
                Text(
                    text = stringResource(R.string.watch_upload_progress_percent, percent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        // 小屏只留一行辅助信息（重试时优先显示次数，否则显示真实字节数），
        // 保证 192dp 圆屏上阶段、环形进度与“取消上传”按钮都在首屏可见。
        val retrying = status.attempt > 1 || status.stage == WebDavBackupStage.RETRYING
        if (retrying) {
            Text(
                text = stringResource(
                    R.string.watch_upload_progress_attempt,
                    status.attempt,
                    status.maxAttempts,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = WatchUploadColors.Warning,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (status.totalBytes > 0L) {
            Text(
                text = stringResource(
                    R.string.watch_upload_progress_bytes,
                    formatByteCount(status.bytesSent),
                    formatByteCount(status.totalBytes),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        WatchSecondaryButton(
            text = stringResource(R.string.watch_upload_cancel_upload),
            onClick = { onIntent(WatchUploadIntent.CancelUpload) },
            policy = policy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun UploadSuccessPanel(
    status: WatchUploadStatus.Success,
    lastBackupAt: Long?,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
) {
    val detail = when {
        status.versionCount != null ->
            stringResource(R.string.watch_upload_success_versions, status.versionCount)
        lastBackupAt != null -> {
            val relative = relativeBackupTime(System.currentTimeMillis(), lastBackupAt)
            if (relative != null) {
                stringResource(R.string.watch_upload_last_backup, watchRelativeTimeText(relative))
            } else {
                null
            }
        }
        else -> null
    }
    WatchPanel(policy) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(WatchUploadColors.Success.copy(alpha = 0.16f), CircleShape)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "✓",
                style = TextStyle(
                    fontSize = 23.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = WatchUploadColors.Success,
                ),
            )
        }
        Text(
            text = stringResource(R.string.watch_upload_success_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        WatchPrimaryButton(
            text = stringResource(R.string.watch_upload_done),
            onClick = { onIntent(WatchUploadIntent.DismissResult) },
            policy = policy,
        )
    }
}

@Composable
private fun UploadFailedPanel(
    status: WatchUploadStatus.Failed,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
) {
    WatchPanel(policy) {
        // 紧凑圆屏上省去 46dp 图标，让失败原因、重试与返回都在首屏内；240dp/方屏保留图标。
        if (!policy.isCompact) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(WatchUploadColors.ErrorContainer, CircleShape)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "!",
                    style = TextStyle(
                        fontSize = 23.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = WatchUploadColors.Error,
                    ),
                )
            }
        }
        Text(
            text = stringResource(R.string.watch_upload_failure_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            text = status.message ?: stringResource(R.string.watch_upload_failure_unknown),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = if (policy.isCompact) 4 else 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(policy.itemSpacingDp.dp),
        ) {
            WatchPrimaryButton(
                text = stringResource(R.string.watch_upload_retry),
                onClick = { onIntent(WatchUploadIntent.RetryUpload) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
            WatchSecondaryButton(
                text = stringResource(R.string.watch_upload_back),
                onClick = { onIntent(WatchUploadIntent.DismissResult) },
                policy = policy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConfigPanel(
    state: WatchUploadUiState,
    onIntent: (WatchUploadIntent) -> Unit,
    policy: WatchLayoutPolicy,
    shape: WatchScreenShape,
    onShapeChange: (WatchScreenShape) -> Unit,
) {
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    WatchPanel(policy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WatchTextAction(
                text = stringResource(R.string.watch_upload_back),
                onClick = { onIntent(WatchUploadIntent.CloseConfig) },
                enabled = !state.configSaving,
                modifier = Modifier.heightIn(min = policy.secondaryButtonHeightDp.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.watch_upload_config_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        // 首次引导/日常配置都可跳过：不填写 WebDAV 也能进入首页，之后从「配置」再补。
        WatchSecondaryButton(
            text = stringResource(R.string.watch_upload_config_skip),
            onClick = { onIntent(WatchUploadIntent.CloseConfig) },
            policy = policy,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.configSaving,
        )
        // 用户可随时在这里修改屏幕形态；首次选择页已经选对时保持原值即可。
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.watch_upload_shape_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WatchShapeOption(
                    text = stringResource(R.string.watch_upload_shape_round),
                    selected = shape == WatchScreenShape.Round,
                    onClick = { onShapeChange(WatchScreenShape.Round) },
                    policy = policy,
                    modifier = Modifier.weight(1f),
                )
                WatchShapeOption(
                    text = stringResource(R.string.watch_upload_shape_square),
                    selected = shape == WatchScreenShape.Square,
                    onClick = { onShapeChange(WatchScreenShape.Square) },
                    policy = policy,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        WatchConfigField(
            label = stringResource(R.string.watch_upload_config_url_label),
            value = state.configDraft.url,
            onValueChange = { onIntent(WatchUploadIntent.UpdateUrl(it)) },
            hint = stringResource(R.string.watch_upload_config_url_hint),
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Next,
            enabled = !state.configSaving,
        )
        WatchConfigField(
            label = stringResource(R.string.watch_upload_config_account_label),
            value = state.configDraft.account,
            onValueChange = { onIntent(WatchUploadIntent.UpdateAccount(it)) },
            hint = stringResource(R.string.watch_upload_config_account_hint),
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Next,
            enabled = !state.configSaving,
        )
        WatchConfigField(
            label = stringResource(R.string.watch_upload_config_password_label),
            value = state.configDraft.password,
            onValueChange = { onIntent(WatchUploadIntent.UpdatePassword(it)) },
            hint = stringResource(R.string.watch_upload_config_password_hint),
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Next,
            enabled = !state.configSaving,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailing = {
                WatchTextAction(
                    text = stringResource(
                        if (passwordVisible) R.string.watch_upload_config_hide_password
                        else R.string.watch_upload_config_show_password
                    ),
                    onClick = { passwordVisible = !passwordVisible },
                    enabled = !state.configSaving,
                    modifier = Modifier.heightIn(min = policy.secondaryButtonHeightDp.dp),
                )
            },
        )
        WatchConfigField(
            label = stringResource(R.string.watch_upload_config_device_label),
            value = state.configDraft.deviceName,
            onValueChange = { onIntent(WatchUploadIntent.UpdateDeviceName(it)) },
            hint = stringResource(R.string.watch_upload_config_device_hint),
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Done,
            enabled = !state.configSaving,
            onDone = { onIntent(WatchUploadIntent.SaveConfig) },
        )
        state.configError?.let { error ->
            Text(
                text = watchConfigErrorText(error),
                style = MaterialTheme.typography.bodySmall,
                color = WatchUploadColors.Error,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        WatchPrimaryButton(
            text = stringResource(
                if (state.configSaving) R.string.watch_upload_config_saving
                else R.string.watch_upload_config_save_and_test
            ),
            onClick = {
                focusManager.clearFocus()
                onIntent(WatchUploadIntent.SaveConfig)
            },
            policy = policy,
            enabled = !state.configSaving,
        )
    }
}

@Composable
private fun WatchConfigField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    enabled: Boolean,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = if (enabled) WatchUploadColors.OnSurface else WatchUploadColors.OnSurfaceMuted,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) },
                onDone = {
                    focusManager.clearFocus()
                    onDone?.invoke()
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                // 给 TalkBack 一个稳定、可本地化的字段名称（上方 label 只是视觉文本）。
                .semantics { contentDescription = label },
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(WatchUploadColors.SurfaceHigh)
                        .padding(start = 10.dp, end = if (trailing != null) 2.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = WatchUploadColors.OnSurfaceMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (trailing != null) {
                        trailing()
                    }
                }
            },
        )
    }
}

@Composable
private fun ConnectionStatusRow(
    text: String,
    color: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun WatchPrimaryButton(
    text: String,
    onClick: () -> Unit,
    policy: WatchLayoutPolicy,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(policy.primaryButtonHeightDp.dp),
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WatchSecondaryButton(
    text: String,
    onClick: () -> Unit,
    policy: WatchLayoutPolicy,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(policy.secondaryButtonHeightDp.dp),
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WatchTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun watchStageLabel(stage: WebDavBackupStage): String = stringResource(
    when (stage) {
        WebDavBackupStage.PREPARING -> R.string.watch_upload_stage_preparing
        WebDavBackupStage.COMPRESSING -> R.string.watch_upload_stage_compressing
        WebDavBackupStage.UPLOADING -> R.string.watch_upload_stage_uploading
        WebDavBackupStage.RETRYING -> R.string.watch_upload_stage_retrying
        WebDavBackupStage.VERIFYING -> R.string.watch_upload_stage_verifying
        WebDavBackupStage.FINALIZING -> R.string.watch_upload_stage_finalizing
    }
)

@Composable
private fun watchRelativeTimeText(value: WatchRelativeTime): String = when (value.unit) {
    WatchRelativeTimeUnit.JustNow -> stringResource(R.string.watch_upload_relative_just_now)
    WatchRelativeTimeUnit.Minutes -> stringResource(R.string.watch_upload_relative_minutes, value.value)
    WatchRelativeTimeUnit.Hours -> stringResource(R.string.watch_upload_relative_hours, value.value)
    WatchRelativeTimeUnit.Days -> stringResource(R.string.watch_upload_relative_days, value.value)
}

@Composable
private fun watchConfigErrorText(error: WatchConfigError): String = when (error) {
    WatchConfigError.AccountRequired ->
        stringResource(R.string.watch_upload_config_error_account_required)
    WatchConfigError.PasswordRequired ->
        stringResource(R.string.watch_upload_config_error_password_required)
    WatchConfigError.InvalidUrl ->
        stringResource(R.string.watch_upload_config_error_url_invalid)
    is WatchConfigError.SaveFailed -> if (error.message != null) {
        stringResource(R.string.watch_upload_config_error_save_failed, error.message)
    } else {
        stringResource(R.string.watch_upload_config_error_save_failed_unknown)
    }
}
