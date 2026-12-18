@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package io.legado.app.feature.backup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.model.WebDavBackupStage
import io.legado.app.domain.model.WebDavConnectionState
import io.legado.app.domain.model.WebDavRestoreStage
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.modalBottomSheet.MochiSheetLayout
import io.legado.app.ui.widget.components.progressIndicator.AppCircularProgressIndicator
import io.legado.app.ui.widget.components.progressIndicator.AppLinearProgressIndicator
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun BackupCenterRouteScreen(
    onBackClick: () -> Unit,
    viewModel: BackupCenterViewModel = koinViewModel(),
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is BackupCenterEffect.ShowMessage -> {
                    val argument = effect.argument
                    val message = if (argument != null) {
                        context.getString(effect.messageRes, argument)
                    } else {
                        context.getString(effect.messageRes)
                    }
                    snackbarHostState.showSnackbar(message)
                }
            }
        }
    }
    BackupCenterScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
fun BackupCenterScreen(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
    onBackClick: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val colorScheme = LegadoTheme.colorScheme
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = RoundedCornerShape(20.dp),
                    containerColor = colorScheme.inverseSurface,
                    contentColor = colorScheme.inverseOnSurface,
                )
            }
        },
        topBar = {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.backup_center_title),
                scrollBehavior = scrollBehavior,
                navigationIcon = { TopBarNavigationButton(onClick = onBackClick) },
            )
        },
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = paddingValues.calculateTopPadding() + 8.dp,
                    bottom = paddingValues.calculateBottomPadding() + 40.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "hero") {
                    CloudHeroCard(state = state, onIntent = onIntent)
                }
                if (state.upload.status != BackupUploadStatus.IDLE) {
                    item(key = "upload") {
                        UploadStatusCard(state = state, onIntent = onIntent)
                    }
                }
                if (state.restore.status != BackupRestoreStatus.IDLE) {
                    item(key = "restore") {
                        RestoreStatusCard(state = state, onIntent = onIntent)
                    }
                }
                item(key = "versions-header") {
                    SectionHeader(
                        title = stringResource(R.string.backup_center_versions_title),
                        count = state.versions.size.takeIf { it > 0 },
                        loading = state.versionsLoading,
                        refreshEnabled = state.isConfigured && !state.isBusy,
                        onRefresh = { onIntent(BackupCenterIntent.Refresh) },
                    )
                }
                when {
                    !state.isConfigured -> item(key = "versions-unconfigured") {
                        VersionsUnconfiguredCard(
                            enabled = !state.isBusy,
                            onConfigure = { onIntent(BackupCenterIntent.OpenConfig) },
                        )
                    }

                    state.versionsLoading -> item(key = "versions-loading") {
                        VersionsLoadingCard()
                    }

                    state.versionsError != null -> item(key = "versions-error") {
                        VersionsErrorCard(
                            error = state.versionsError.orEmpty(),
                            retryEnabled = !state.isBusy,
                            onRetry = { onIntent(BackupCenterIntent.Refresh) },
                        )
                    }

                    state.versions.isNotEmpty() -> items(
                        items = state.versions,
                        key = { it.name },
                        contentType = { "version" },
                    ) { version ->
                        VersionCard(
                            version = version,
                            busy = state.isBusy,
                            deleting = state.deletingName == version.name,
                            onIntent = onIntent,
                        )
                    }

                    state.versionsLoaded -> item(key = "versions-empty") {
                        VersionsEmptyCard(
                            uploadEnabled = !state.isBusy,
                            onUpload = { onIntent(BackupCenterIntent.UploadNow) },
                        )
                    }

                    else -> item(key = "versions-pending") {
                        VersionsLoadingCard()
                    }
                }
                item(key = "policy") {
                    PolicyCard(
                        limit = state.settings.webDavVersionLimit,
                        enabled = !state.isBusy,
                        onSelect = { onIntent(BackupCenterIntent.SetVersionLimit(it)) },
                    )
                }
            }
        }
    }
    BackupCenterDialogs(state = state, onIntent = onIntent)
    BackupConfigSheet(state = state, onIntent = onIntent)
}

// region Hero

private enum class HeroConnectionStatus {
    Ready,
    Checking,
    Failed,
    Unconfigured,
    Idle,
}

private fun resolveConnectionStatus(state: BackupCenterUiState): HeroConnectionStatus {
    if (!state.isConfigured) return HeroConnectionStatus.Unconfigured
    if (state.isChecking) return HeroConnectionStatus.Checking
    return when (state.connection) {
        WebDavConnectionState.Ready -> HeroConnectionStatus.Ready
        is WebDavConnectionState.Failed -> HeroConnectionStatus.Failed
        WebDavConnectionState.Unconfigured -> HeroConnectionStatus.Unconfigured
        WebDavConnectionState.Checking -> HeroConnectionStatus.Checking
        WebDavConnectionState.Idle -> HeroConnectionStatus.Idle
    }
}

@Composable
private fun CloudHeroCard(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val settings = state.settings
    val status = resolveConnectionStatus(state)
    val serverLabel = remember(settings.webDavUrl) { displayWebDavServer(settings.webDavUrl) }
    val directoryLabel = remember(settings.webDavDir) {
        backupDirectoryLabel(settings.webDavDir)
    }
    val heroTitle = stringResource(
        when (status) {
            HeroConnectionStatus.Ready -> R.string.backup_center_hero_title_ready
            HeroConnectionStatus.Unconfigured -> R.string.backup_center_hero_title_unconfigured
            HeroConnectionStatus.Checking -> R.string.backup_center_hero_title_checking
            HeroConnectionStatus.Failed -> R.string.backup_center_hero_title_failed
            HeroConnectionStatus.Idle -> R.string.backup_center_hero_title_idle
        }
    )
    val heroBody = if (status == HeroConnectionStatus.Failed) {
        (state.connection as? WebDavConnectionState.Failed)?.message
            ?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.backup_center_hero_body_failed)
    } else {
        stringResource(
            when (status) {
                HeroConnectionStatus.Ready -> R.string.backup_center_hero_body_ready
                HeroConnectionStatus.Unconfigured -> R.string.backup_center_hero_body_unconfigured
                HeroConnectionStatus.Checking -> R.string.backup_center_hero_body_checking
                HeroConnectionStatus.Idle -> R.string.backup_center_hero_body_idle
                HeroConnectionStatus.Failed -> R.string.backup_center_hero_body_failed
            }
        )
    }

    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 32.dp,
        containerColor = colorScheme.primaryContainer,
        contentColor = colorScheme.onPrimaryContainer,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    color = colorScheme.onPrimaryContainer.copy(alpha = 0.07f),
                    radius = size.minDimension * 0.62f,
                    center = Offset(size.width * 1.02f, size.height * 0.02f),
                )
                drawCircle(
                    color = colorScheme.onPrimaryContainer.copy(alpha = 0.05f),
                    radius = size.minDimension * 0.38f,
                    center = Offset(size.width * 0.72f, size.height * 0.98f),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(colorScheme.onPrimaryContainer.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            tint = colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        AppText(
                            text = stringResource(R.string.backup_center_hero_eyebrow),
                            style = LegadoTheme.typography.labelSmallEmphasized,
                            color = colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                            letterSpacing = 1.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        AppText(
                            text = stringResource(R.string.backup_center_title),
                            style = LegadoTheme.typography.titleLargeEmphasized,
                            color = colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConnectionStatusPill(status = status)
                    Spacer(Modifier.height(2.dp))
                    AppText(
                        text = heroTitle,
                        style = LegadoTheme.typography.headlineSmallEmphasized,
                        color = colorScheme.onPrimaryContainer,
                    )
                    AppText(
                        text = heroBody,
                        style = LegadoTheme.typography.bodyMedium,
                        color = colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colorScheme.onPrimaryContainer.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HeroInfoRow(
                        icon = Icons.Rounded.Cloud,
                        label = stringResource(R.string.backup_center_info_server),
                        value = serverLabel.ifBlank {
                            stringResource(
                                if (state.isConfigured) {
                                    R.string.backup_center_value_server_default
                                } else {
                                    R.string.backup_center_value_server_missing
                                }
                            )
                        },
                    )
                    HeroInfoRow(
                        icon = Icons.Rounded.Person,
                        label = stringResource(R.string.backup_center_info_account),
                        value = settings.webDavAccount.trim().ifBlank {
                            stringResource(R.string.backup_center_value_not_set)
                        },
                    )
                    HeroInfoRow(
                        icon = Icons.Rounded.Folder,
                        label = stringResource(R.string.backup_center_info_directory),
                        value = directoryLabel,
                    )
                    HeroInfoRow(
                        icon = Icons.Rounded.Smartphone,
                        label = stringResource(R.string.backup_center_info_device),
                        value = settings.webDavDeviceName.trim().ifBlank {
                            stringResource(R.string.backup_center_value_not_set)
                        },
                    )
                    HeroInfoRow(
                        icon = Icons.Rounded.Lock,
                        label = stringResource(R.string.backup_center_info_password),
                        value = if (settings.webDavPassword.isNotEmpty()) {
                            stringResource(R.string.backup_center_value_password_saved)
                        } else {
                            stringResource(R.string.backup_center_value_not_set)
                        },
                    )
                }

                if (status == HeroConnectionStatus.Unconfigured) {
                    BackupButton(
                        text = stringResource(R.string.backup_center_action_configure),
                        icon = Icons.Rounded.Edit,
                        onClick = { onIntent(BackupCenterIntent.OpenConfig) },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    )
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val uploading = state.upload.isRunning
                        BackupButton(
                            text = stringResource(
                                if (uploading) {
                                    R.string.backup_center_action_uploading
                                } else {
                                    R.string.backup_center_action_upload
                                }
                            ),
                            icon = if (uploading) null else Icons.Rounded.CloudUpload,
                            onClick = { onIntent(BackupCenterIntent.UploadNow) },
                            enabled = !state.isBusy,
                            modifier = Modifier.heightIn(min = 52.dp),
                        )
                        BackupButton(
                            text = stringResource(
                                if (state.isChecking) {
                                    R.string.backup_center_action_testing
                                } else {
                                    R.string.backup_center_action_test
                                }
                            ),
                            icon = Icons.Rounded.Sync,
                            style = BackupButtonStyle.Outlined,
                            onClick = { onIntent(BackupCenterIntent.TestConnection) },
                            enabled = !state.isBusy,
                            contentColor = colorScheme.onPrimaryContainer,
                            borderColor = colorScheme.onPrimaryContainer.copy(alpha = 0.4f),
                            modifier = Modifier.heightIn(min = 52.dp),
                        )
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_edit_config),
                            icon = Icons.Rounded.Edit,
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.OpenConfig) },
                            enabled = !state.isBusy,
                            contentColor = colorScheme.onPrimaryContainer,
                            modifier = Modifier.heightIn(min = 52.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusPill(status: HeroConnectionStatus) {
    val colorScheme = LegadoTheme.colorScheme
    val containerColor = when (status) {
        HeroConnectionStatus.Ready -> colorScheme.primary
        HeroConnectionStatus.Checking -> colorScheme.secondaryContainer
        HeroConnectionStatus.Failed -> colorScheme.errorContainer
        HeroConnectionStatus.Unconfigured, HeroConnectionStatus.Idle -> colorScheme.surfaceContainerHighest
    }
    val contentColor = when (status) {
        HeroConnectionStatus.Ready -> colorScheme.onPrimary
        HeroConnectionStatus.Checking -> colorScheme.onSecondaryContainer
        HeroConnectionStatus.Failed -> colorScheme.onErrorContainer
        HeroConnectionStatus.Unconfigured, HeroConnectionStatus.Idle -> colorScheme.onSurfaceVariant
    }
    val label = stringResource(
        when (status) {
            HeroConnectionStatus.Ready -> R.string.backup_center_status_connected
            HeroConnectionStatus.Checking -> R.string.backup_center_status_connecting
            HeroConnectionStatus.Failed -> R.string.backup_center_status_failed
            HeroConnectionStatus.Unconfigured -> R.string.backup_center_status_unconfigured
            HeroConnectionStatus.Idle -> R.string.backup_center_status_idle
        }
    )
    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (status == HeroConnectionStatus.Checking) {
                AppCircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                AppIcon(
                    imageVector = when (status) {
                        HeroConnectionStatus.Ready -> Icons.Rounded.CheckCircle
                        HeroConnectionStatus.Failed -> Icons.Rounded.ErrorOutline
                        HeroConnectionStatus.Unconfigured -> Icons.Rounded.CloudOff
                        else -> Icons.Rounded.Cloud
                    },
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            AppText(
                text = label,
                style = LegadoTheme.typography.labelSmallEmphasized,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun HeroInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    val colorScheme = LegadoTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(
            imageVector = icon,
            contentDescription = null,
            tint = colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        AppText(
            text = label,
            style = LegadoTheme.typography.labelMedium,
            color = colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
            maxLines = 1,
            modifier = Modifier.width(88.dp),
        )
        AppText(
            text = value,
            style = LegadoTheme.typography.bodyMediumEmphasized,
            color = colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

// endregion

// region Section header and versions

@Composable
private fun SectionHeader(
    title: String,
    count: Int?,
    loading: Boolean,
    refreshEnabled: Boolean,
    onRefresh: () -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppText(
            text = title,
            style = LegadoTheme.typography.titleLargeEmphasized,
            color = colorScheme.onSurface,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (count != null) {
            val countDescription = pluralStringResource(
                R.plurals.backup_center_versions_count,
                count,
                count,
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(end = 4.dp)
                    .clearAndSetSemantics { contentDescription = countDescription },
            ) {
                AppText(
                    text = count.toString(),
                    style = LegadoTheme.typography.labelMediumEmphasized,
                    color = colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (loading) {
            AppCircularProgressIndicator(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .size(22.dp),
                strokeWidth = 2.dp,
            )
        } else {
            IconButton(
                onClick = onRefresh,
                enabled = refreshEnabled,
                modifier = Modifier.size(48.dp),
            ) {
                AppIcon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.backup_center_action_refresh),
                    tint = if (refreshEnabled) {
                        colorScheme.onSurfaceVariant
                    } else {
                        colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun VersionsUnconfiguredCard(
    enabled: Boolean,
    onConfigure: () -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    VersionsMessageCard(
        icon = Icons.Rounded.CloudOff,
        iconContainerColor = colorScheme.secondaryContainer,
        iconContentColor = colorScheme.onSecondaryContainer,
        title = stringResource(R.string.backup_center_versions_unconfigured_title),
        body = stringResource(R.string.backup_center_versions_unconfigured_body),
        action = {
            BackupButton(
                text = stringResource(R.string.backup_center_action_configure),
                icon = Icons.Rounded.Edit,
                onClick = onConfigure,
                enabled = enabled,
            )
        },
    )
}

@Composable
private fun VersionsEmptyCard(
    uploadEnabled: Boolean,
    onUpload: () -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    VersionsMessageCard(
        icon = Icons.Rounded.CloudUpload,
        iconContainerColor = colorScheme.primaryContainer,
        iconContentColor = colorScheme.onPrimaryContainer,
        title = stringResource(R.string.backup_center_versions_empty_title),
        body = stringResource(R.string.backup_center_versions_empty_body),
        action = {
            BackupButton(
                text = stringResource(R.string.backup_center_action_upload_first),
                icon = Icons.Rounded.CloudUpload,
                onClick = onUpload,
                enabled = uploadEnabled,
            )
        },
    )
}

@Composable
private fun VersionsMessageCard(
    icon: ImageVector,
    iconContainerColor: Color,
    iconContentColor: Color,
    title: String,
    body: String,
    action: (@Composable () -> Unit)? = null,
) {
    val colorScheme = LegadoTheme.colorScheme
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        containerColor = colorScheme.surfaceContainerHigh,
        contentColor = colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(iconContainerColor),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconContentColor,
                    modifier = Modifier.size(30.dp),
                )
            }
            AppText(
                text = title,
                style = LegadoTheme.typography.titleMediumEmphasized,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            AppText(
                text = body,
                style = LegadoTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) {
                Spacer(Modifier.height(4.dp))
                action()
            }
        }
    }
}

@Composable
private fun VersionsLoadingCard() {
    val colorScheme = LegadoTheme.colorScheme
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        containerColor = colorScheme.surfaceContainerHigh,
        contentColor = colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppCircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
            )
            Spacer(Modifier.width(12.dp))
            AppText(
                text = stringResource(R.string.backup_center_versions_loading),
                style = LegadoTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VersionsErrorCard(
    error: String,
    retryEnabled: Boolean,
    onRetry: () -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        containerColor = colorScheme.errorContainer,
        contentColor = colorScheme.onErrorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colorScheme.onErrorContainer,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                AppText(
                    text = stringResource(R.string.backup_center_versions_error_title),
                    style = LegadoTheme.typography.titleMediumEmphasized,
                    color = colorScheme.onErrorContainer,
                )
            }
            AppText(
                text = error.ifBlank { stringResource(R.string.backup_center_unknown_error) },
                style = LegadoTheme.typography.bodyMedium,
                color = colorScheme.onErrorContainer.copy(alpha = 0.86f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                BackupButton(
                    text = stringResource(R.string.backup_center_versions_retry),
                    icon = Icons.Rounded.Refresh,
                    style = BackupButtonStyle.Outlined,
                    onClick = onRetry,
                    enabled = retryEnabled,
                    contentColor = colorScheme.onErrorContainer,
                    borderColor = colorScheme.onErrorContainer.copy(alpha = 0.4f),
                )
            }
        }
    }
}

@Composable
private fun VersionCard(
    version: BackupVersionUi,
    busy: Boolean,
    deleting: Boolean,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val headline = version.displayTime.ifBlank { version.name }
    val deviceText = version.deviceName ?: if (version.isLegacy) {
        stringResource(R.string.backup_center_version_legacy_device)
    } else {
        stringResource(R.string.backup_center_version_unknown_device)
    }
    val sizeText = version.displaySize.ifBlank {
        stringResource(R.string.backup_center_version_unknown_size)
    }
    val restoreDescription = stringResource(R.string.backup_center_restore_named, version.name)
    val deleteDescription = if (deleting) {
        stringResource(R.string.backup_center_deleting)
    } else {
        stringResource(R.string.backup_center_delete_named, version.name)
    }
    val actionsEnabled = !busy && !deleting
    val iconContainer = when {
        version.isLegacy -> colorScheme.tertiaryContainer
        version.isLatest -> colorScheme.primaryContainer
        else -> colorScheme.secondaryContainer
    }
    val iconContent = when {
        version.isLegacy -> colorScheme.onTertiaryContainer
        version.isLatest -> colorScheme.onPrimaryContainer
        else -> colorScheme.onSecondaryContainer
    }

    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        containerColor = colorScheme.surfaceContainerHigh,
        contentColor = colorScheme.onSurface,
        border = if (version.isLatest) BorderStroke(1.5.dp, colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        imageVector = if (version.isLegacy) {
                            Icons.Rounded.History
                        } else {
                            Icons.Rounded.CloudDone
                        },
                        contentDescription = null,
                        tint = iconContent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppText(
                            text = headline,
                            style = LegadoTheme.typography.titleMediumEmphasized,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (version.isLatest) {
                            Spacer(Modifier.width(6.dp))
                            VersionBadge(
                                text = stringResource(R.string.backup_center_badge_latest),
                                containerColor = colorScheme.primary,
                                contentColor = colorScheme.onPrimary,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(
                            imageVector = Icons.Rounded.Smartphone,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        AppText(
                            text = deviceText,
                            style = LegadoTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(10.dp))
                        AppIcon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        AppText(
                            text = sizeText,
                            style = LegadoTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (version.displayTime.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                AppText(
                    text = version.name,
                    style = LegadoTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 60.dp),
                )
            }
            if (version.isLegacy) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.padding(start = 60.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VersionBadge(
                        text = stringResource(R.string.backup_center_badge_legacy),
                        containerColor = colorScheme.tertiaryContainer,
                        contentColor = colorScheme.onTertiaryContainer,
                    )
                    Spacer(Modifier.width(8.dp))
                    AppText(
                        text = stringResource(R.string.backup_center_badge_legacy_hint),
                        style = LegadoTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackupButton(
                    text = if (deleting) {
                        stringResource(R.string.backup_center_deleting)
                    } else {
                        stringResource(R.string.backup_center_action_delete)
                    },
                    icon = if (deleting) null else Icons.Rounded.DeleteOutline,
                    style = BackupButtonStyle.Text,
                    onClick = { onIntent(BackupCenterIntent.RequestDelete(version.name)) },
                    enabled = actionsEnabled,
                    contentDescription = deleteDescription,
                    contentColor = colorScheme.error,
                )
                Spacer(Modifier.width(8.dp))
                BackupButton(
                    text = stringResource(R.string.backup_center_action_restore),
                    icon = Icons.Rounded.Restore,
                    style = BackupButtonStyle.Tonal,
                    onClick = { onIntent(BackupCenterIntent.RequestRestore(version.name)) },
                    enabled = actionsEnabled,
                    contentDescription = restoreDescription,
                    containerColor = if (version.isLatest) {
                        colorScheme.primary
                    } else {
                        colorScheme.secondaryContainer
                    },
                    contentColor = if (version.isLatest) {
                        colorScheme.onPrimary
                    } else {
                        colorScheme.onSecondaryContainer
                    },
                )
            }
        }
    }
}

@Composable
private fun VersionBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = containerColor,
        contentColor = contentColor,
    ) {
        AppText(
            text = text,
            style = LegadoTheme.typography.labelSmallEmphasized,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

// endregion

// region Upload status

@Composable
private fun UploadStatusCard(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val upload = state.upload
    val running = upload.status == BackupUploadStatus.RUNNING
    val containerColor = when (upload.status) {
        BackupUploadStatus.SUCCEEDED -> colorScheme.secondaryContainer
        BackupUploadStatus.FAILED -> colorScheme.errorContainer
        BackupUploadStatus.RUNNING,
        BackupUploadStatus.CANCELLED,
        BackupUploadStatus.IDLE -> colorScheme.surfaceContainerHigh
    }
    val contentColor = when (upload.status) {
        BackupUploadStatus.SUCCEEDED -> colorScheme.onSecondaryContainer
        BackupUploadStatus.FAILED -> colorScheme.onErrorContainer
        else -> colorScheme.onSurface
    }
    val accentContainer = if (upload.status == BackupUploadStatus.FAILED) {
        colorScheme.onErrorContainer.copy(alpha = 0.12f)
    } else {
        colorScheme.primaryContainer
    }
    val accentContent = if (upload.status == BackupUploadStatus.FAILED) {
        colorScheme.onErrorContainer
    } else {
        colorScheme.onPrimaryContainer
    }
    val title = stringResource(
        when (upload.status) {
            BackupUploadStatus.RUNNING -> R.string.backup_center_upload_title_running
            BackupUploadStatus.SUCCEEDED -> R.string.backup_center_upload_title_success
            BackupUploadStatus.FAILED -> R.string.backup_center_upload_title_failed
            else -> R.string.backup_center_upload_title_cancelled
        }
    )
    val icon = when (upload.status) {
        BackupUploadStatus.RUNNING -> Icons.Rounded.CloudUpload
        BackupUploadStatus.SUCCEEDED -> Icons.Rounded.CheckCircle
        BackupUploadStatus.FAILED -> Icons.Rounded.ErrorOutline
        else -> Icons.Rounded.Close
    }

    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 28.dp,
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentContent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AppText(
                        text = title,
                        style = LegadoTheme.typography.titleMediumEmphasized,
                        color = contentColor,
                    )
                    if (running) {
                        AppText(
                            text = uploadStageText(upload.stage),
                            style = LegadoTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.72f),
                        )
                    }
                }
                if (!running) {
                    IconButton(
                        onClick = { onIntent(BackupCenterIntent.DismissUploadResult) },
                        modifier = Modifier.size(44.dp),
                    ) {
                        AppIcon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(
                                R.string.backup_center_action_dismiss_upload_result
                            ),
                            tint = contentColor.copy(alpha = 0.8f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            when (upload.status) {
                BackupUploadStatus.RUNNING -> {
                    val percent = backupProgressPercent(upload.bytesSent, upload.totalBytes)
                    if (percent != null) {
                        AppLinearProgressIndicator(
                            progress = percent / 100f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppText(
                                text = stringResource(
                                    R.string.backup_center_upload_progress_bytes,
                                    formatBackupProgress(upload.bytesSent),
                                    formatBackupProgress(upload.totalBytes),
                                    percent,
                                ),
                                style = LegadoTheme.typography.labelMedium,
                                color = contentColor.copy(alpha = 0.78f),
                                modifier = Modifier.weight(1f),
                            )
                            if (upload.attempt > 1 || upload.stage == WebDavBackupStage.RETRYING) {
                                Spacer(Modifier.width(8.dp))
                                AppText(
                                    text = stringResource(
                                        R.string.backup_center_upload_attempt,
                                        upload.attempt,
                                        upload.maxAttempts,
                                    ),
                                    style = LegadoTheme.typography.labelMedium,
                                    color = contentColor.copy(alpha = 0.78f),
                                    maxLines = 1,
                                )
                            }
                        }
                    } else {
                        AppLinearProgressIndicator(
                            progress = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                        )
                        AppText(
                            text = stringResource(
                                R.string.backup_center_upload_progress_indeterminate
                            ),
                            style = LegadoTheme.typography.labelMedium,
                            color = contentColor.copy(alpha = 0.78f),
                        )
                    }
                    AppText(
                        text = stringResource(R.string.backup_center_upload_keep_open),
                        style = LegadoTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.68f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_upload_cancel),
                            icon = Icons.Rounded.Close,
                            style = BackupButtonStyle.Outlined,
                            onClick = { onIntent(BackupCenterIntent.CancelUpload) },
                            contentColor = colorScheme.onSurface,
                            borderColor = colorScheme.outlineVariant,
                        )
                    }
                }

                BackupUploadStatus.SUCCEEDED -> {
                    AppText(
                        text = stringResource(R.string.backup_center_upload_body_success),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.85f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_close),
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.DismissUploadResult) },
                            contentColor = contentColor,
                        )
                    }
                }

                BackupUploadStatus.FAILED -> {
                    AppText(
                        text = upload.errorMessage
                            ?: stringResource(R.string.backup_center_unknown_error),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_close),
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.DismissUploadResult) },
                            contentColor = contentColor,
                        )
                        BackupButton(
                            text = stringResource(R.string.backup_center_upload_retry),
                            icon = Icons.Rounded.Refresh,
                            style = BackupButtonStyle.Filled,
                            onClick = { onIntent(BackupCenterIntent.RetryUpload) },
                            containerColor = colorScheme.error,
                            contentColor = colorScheme.onError,
                        )
                    }
                }

                BackupUploadStatus.CANCELLED -> {
                    AppText(
                        text = stringResource(R.string.backup_center_upload_body_cancelled),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.8f),
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_close),
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.DismissUploadResult) },
                            contentColor = contentColor,
                        )
                        BackupButton(
                            text = stringResource(R.string.backup_center_upload_retry),
                            icon = Icons.Rounded.Refresh,
                            style = BackupButtonStyle.Tonal,
                            onClick = { onIntent(BackupCenterIntent.RetryUpload) },
                        )
                    }
                }

                BackupUploadStatus.IDLE -> Unit
            }
        }
    }
}

@Composable
private fun uploadStageText(stage: WebDavBackupStage?): String = stringResource(
    when (stage) {
        WebDavBackupStage.PREPARING -> R.string.backup_center_upload_stage_preparing
        WebDavBackupStage.COMPRESSING -> R.string.backup_center_upload_stage_compressing
        WebDavBackupStage.UPLOADING -> R.string.backup_center_upload_stage_uploading
        WebDavBackupStage.RETRYING -> R.string.backup_center_upload_stage_retrying
        WebDavBackupStage.VERIFYING -> R.string.backup_center_upload_stage_verifying
        WebDavBackupStage.FINALIZING -> R.string.backup_center_upload_stage_finalizing
        null -> R.string.backup_center_upload_stage_generic
    }
)

// endregion

// region Restore status

@Composable
private fun RestoreStatusCard(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val restore = state.restore
    val running = restore.status == BackupRestoreStatus.RUNNING
    val succeeded = restore.status == BackupRestoreStatus.SUCCEEDED
    val failed = restore.status == BackupRestoreStatus.FAILED
    val containerColor = when {
        succeeded -> colorScheme.tertiaryContainer
        failed -> colorScheme.errorContainer
        else -> colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        succeeded -> colorScheme.onTertiaryContainer
        failed -> colorScheme.onErrorContainer
        else -> colorScheme.onSurface
    }
    val accentContainer = when {
        failed -> colorScheme.onErrorContainer.copy(alpha = 0.12f)
        succeeded -> colorScheme.onTertiaryContainer.copy(alpha = 0.12f)
        else -> colorScheme.tertiaryContainer
    }
    val accentContent = when {
        failed -> colorScheme.onErrorContainer
        else -> colorScheme.onTertiaryContainer
    }
    val title = stringResource(
        when {
            running -> R.string.backup_center_restore_title_running
            succeeded -> R.string.backup_center_restore_title_success
            else -> R.string.backup_center_restore_title_failed
        }
    )
    val icon = when {
        running -> Icons.Rounded.Restore
        succeeded -> Icons.Rounded.CheckCircle
        else -> Icons.Rounded.ErrorOutline
    }
    val targetName = restore.backupName.ifBlank {
        stringResource(R.string.backup_center_restore_unknown_target)
    }

    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 28.dp,
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(accentContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentContent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AppText(
                        text = title,
                        style = LegadoTheme.typography.titleMediumEmphasized,
                        color = contentColor,
                    )
                    AppText(
                        text = targetName,
                        style = LegadoTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!running) {
                    IconButton(
                        onClick = { onIntent(BackupCenterIntent.DismissRestoreResult) },
                        modifier = Modifier.size(44.dp),
                    ) {
                        AppIcon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(
                                R.string.backup_center_action_dismiss_restore_result
                            ),
                            tint = contentColor.copy(alpha = 0.8f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            when {
                running -> {
                    val downloading = restore.stage == WebDavRestoreStage.Downloading
                    val percent = if (downloading) {
                        backupProgressPercent(restore.bytesReceived, restore.totalBytes)
                    } else {
                        null
                    }
                    if (percent != null) {
                        AppLinearProgressIndicator(
                            progress = percent / 100f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                        )
                    } else {
                        AppLinearProgressIndicator(
                            progress = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                        )
                    }
                    AppText(
                        text = restoreStageText(restore.stage),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.86f),
                    )
                    if (percent != null) {
                        AppText(
                            text = stringResource(
                                R.string.backup_center_restore_progress_bytes,
                                formatBackupProgress(restore.bytesReceived),
                                formatBackupProgress(restore.totalBytes),
                                percent,
                            ),
                            style = LegadoTheme.typography.labelMedium,
                            color = contentColor.copy(alpha = 0.78f),
                        )
                    }
                }

                succeeded -> {
                    AppText(
                        text = stringResource(R.string.backup_center_restore_body_success),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor.copy(alpha = 0.86f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_close),
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.DismissRestoreResult) },
                            contentColor = contentColor,
                        )
                    }
                }

                else -> {
                    AppText(
                        text = restore.errorMessage
                            ?: stringResource(R.string.backup_center_unknown_error),
                        style = LegadoTheme.typography.bodyMedium,
                        color = contentColor,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BackupButton(
                            text = stringResource(R.string.backup_center_action_close),
                            style = BackupButtonStyle.Text,
                            onClick = { onIntent(BackupCenterIntent.DismissRestoreResult) },
                            contentColor = contentColor,
                        )
                        BackupButton(
                            text = stringResource(R.string.backup_center_restore_retry),
                            icon = Icons.Rounded.Refresh,
                            style = BackupButtonStyle.Filled,
                            onClick = { onIntent(BackupCenterIntent.RetryRestore) },
                            containerColor = colorScheme.error,
                            contentColor = colorScheme.onError,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun restoreStageText(stage: WebDavRestoreStage?): String = stringResource(
    when (stage) {
        WebDavRestoreStage.Downloading -> R.string.backup_center_restore_stage_downloading
        WebDavRestoreStage.Restoring -> R.string.backup_center_restore_stage_restoring
        WebDavRestoreStage.Finishing -> R.string.backup_center_restore_stage_finishing
        null -> R.string.backup_center_restore_stage_generic
    }
)

// endregion

// region Version retention

@Composable
private fun PolicyCard(
    limit: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val options = remember(limit) { backupVersionLimitOptions(limit) }
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        containerColor = colorScheme.surfaceContainer,
        contentColor = colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                AppText(
                    text = stringResource(R.string.backup_center_policy_title),
                    style = LegadoTheme.typography.titleMediumEmphasized,
                    color = colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
            AppText(
                text = stringResource(R.string.backup_center_policy_body),
                style = LegadoTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { option ->
                    LimitChip(
                        label = if (option == 0) {
                            stringResource(R.string.backup_center_policy_unlimited)
                        } else {
                            stringResource(R.string.backup_center_policy_count, option)
                        },
                        selected = option == limit,
                        enabled = enabled,
                        onClick = { onSelect(option) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LimitChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = LegadoTheme.colorScheme
    val shape = RoundedCornerShape(50)
    val containerColor = if (selected) colorScheme.primary else Color.Transparent
    val contentColor = when {
        selected -> colorScheme.onPrimary
        enabled -> colorScheme.onSurface
        else -> colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val borderColor = if (selected) {
        Color.Transparent
    } else {
        colorScheme.outlineVariant.copy(alpha = if (enabled) 1f else 0.5f)
    }
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(containerColor, shape)
            .border(1.dp, borderColor, shape)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (selected) {
            AppIcon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        AppText(
            text = label,
            style = LegadoTheme.typography.labelLargeEmphasized,
            color = contentColor,
            maxLines = 1,
        )
    }
}

// endregion

// region WebDAV configuration sheet

@Composable
private fun BackupConfigSheet(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    AppModalBottomSheet(
        data = state.configDraft,
        onDismissRequest = { onIntent(BackupCenterIntent.DismissConfig) },
        title = stringResource(R.string.backup_center_config_title),
        mochiLayout = MochiSheetLayout.Compact,
    ) { draft ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AppText(
                text = stringResource(R.string.backup_center_config_intro),
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            ConfigField(
                value = draft.url,
                onValueChange = { onIntent(BackupCenterIntent.EditConfig(BackupConfigField.URL, it)) },
                label = stringResource(R.string.backup_center_config_url_label),
                placeholder = stringResource(R.string.backup_center_config_url_placeholder),
                hint = if (draft.url.isBlank() && !draft.hasCredentials) {
                    stringResource(R.string.backup_center_config_url_required)
                } else {
                    stringResource(R.string.backup_center_config_url_hint)
                },
                isError = draft.url.isBlank() && !draft.hasCredentials,
                enabled = !state.savingConfig,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            )
            ConfigField(
                value = draft.directory,
                onValueChange = {
                    onIntent(BackupCenterIntent.EditConfig(BackupConfigField.DIRECTORY, it))
                },
                label = stringResource(R.string.backup_center_config_dir_label),
                hint = stringResource(R.string.backup_center_config_dir_hint),
                enabled = !state.savingConfig,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            ConfigField(
                value = draft.deviceName,
                onValueChange = {
                    onIntent(BackupCenterIntent.EditConfig(BackupConfigField.DEVICE_NAME, it))
                },
                label = stringResource(R.string.backup_center_config_device_label),
                placeholder = stringResource(R.string.backup_center_config_device_placeholder),
                hint = stringResource(R.string.backup_center_config_device_hint),
                enabled = !state.savingConfig,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            ConfigField(
                value = draft.account,
                onValueChange = {
                    onIntent(BackupCenterIntent.EditConfig(BackupConfigField.ACCOUNT, it))
                },
                label = stringResource(R.string.backup_center_config_account_label),
                hint = stringResource(R.string.backup_center_config_account_hint),
                enabled = !state.savingConfig,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            ConfigField(
                value = draft.password,
                onValueChange = {
                    onIntent(BackupCenterIntent.EditConfig(BackupConfigField.PASSWORD, it))
                },
                label = stringResource(R.string.backup_center_config_password_label),
                hint = stringResource(R.string.backup_center_config_password_hint),
                enabled = !state.savingConfig,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                visualTransformation = if (draft.passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(
                        onClick = { onIntent(BackupCenterIntent.TogglePasswordVisibility) },
                        enabled = !state.savingConfig,
                    ) {
                        AppIcon(
                            imageVector = if (draft.passwordVisible) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = stringResource(
                                if (draft.passwordVisible) {
                                    R.string.backup_center_config_hide_password
                                } else {
                                    R.string.backup_center_config_show_password
                                }
                            ),
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
            )
            if (state.savingConfig) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    AppCircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    AppText(
                        text = stringResource(R.string.backup_center_action_saving),
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackupButton(
                    text = stringResource(R.string.backup_center_action_save_and_test),
                    style = BackupButtonStyle.Tonal,
                    onClick = { onIntent(BackupCenterIntent.SaveConfig(testAfterSave = true)) },
                    enabled = draft.canSave && !state.savingConfig,
                    modifier = Modifier.weight(1f),
                )
                BackupButton(
                    text = stringResource(R.string.backup_center_action_save),
                    style = BackupButtonStyle.Filled,
                    onClick = { onIntent(BackupCenterIntent.SaveConfig(testAfterSave = false)) },
                    enabled = draft.canSave && !state.savingConfig,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ConfigField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    hint: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colorScheme = LegadoTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AppTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            label = label,
            placeholderText = placeholder,
            trailingIcon = trailingIcon,
            isError = isError,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            singleLine = true,
        )
        if (hint.isNotEmpty()) {
            AppText(
                text = hint,
                style = LegadoTheme.typography.bodySmall,
                color = if (isError) colorScheme.error else colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

// endregion

// region Dialogs

@Composable
private fun BackupCenterDialogs(
    state: BackupCenterUiState,
    onIntent: (BackupCenterIntent) -> Unit,
) {
    val dialog = state.dialog
    val restoreDialog = dialog as? BackupCenterDialog.ConfirmRestore
    val deleteDialog = dialog as? BackupCenterDialog.ConfirmDelete

    AppAlertDialog(
        show = restoreDialog != null,
        onDismissRequest = { onIntent(BackupCenterIntent.DismissDialog) },
        title = stringResource(R.string.backup_center_restore_dialog_title),
        text = stringResource(
            R.string.backup_center_restore_dialog_message,
            restoreDialog?.version?.name.orEmpty(),
        ),
        confirmText = stringResource(R.string.backup_center_action_restore),
        onConfirm = { onIntent(BackupCenterIntent.ConfirmRestore) },
        confirmEnabled = !state.isBusy,
        dismissText = stringResource(R.string.backup_center_action_cancel),
        onDismiss = { onIntent(BackupCenterIntent.DismissDialog) },
    )

    AppAlertDialog(
        show = deleteDialog != null,
        onDismissRequest = { onIntent(BackupCenterIntent.DismissDialog) },
        title = stringResource(R.string.backup_center_delete_dialog_title),
        text = stringResource(
            R.string.backup_center_delete_dialog_message,
            deleteDialog?.version?.name.orEmpty(),
        ),
        confirmText = stringResource(R.string.backup_center_action_delete),
        onConfirm = { onIntent(BackupCenterIntent.ConfirmDelete) },
        confirmEnabled = !state.isBusy,
        dismissText = stringResource(R.string.backup_center_action_cancel),
        onDismiss = { onIntent(BackupCenterIntent.DismissDialog) },
    )
}

// endregion

// region Shared buttons

private enum class BackupButtonStyle {
    Filled,
    Tonal,
    Outlined,
    Text,
}

/**
 * Pill shaped Material 3 button with explicit theme colors, so the screen keeps its tonal
 * contrast on every Compose engine. [contentDescription] replaces the visible label for
 * screen readers when a row needs the backup name in the accessible action name.
 */
@Composable
private fun BackupButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: BackupButtonStyle = BackupButtonStyle.Filled,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    borderColor: Color? = null,
) {
    val colorScheme = LegadoTheme.colorScheme
    val resolvedContainerColor = containerColor ?: when (style) {
        BackupButtonStyle.Filled -> colorScheme.primary
        BackupButtonStyle.Tonal -> colorScheme.secondaryContainer
        BackupButtonStyle.Outlined,
        BackupButtonStyle.Text -> Color.Transparent
    }
    val resolvedContentColor = contentColor ?: when (style) {
        BackupButtonStyle.Filled -> colorScheme.onPrimary
        BackupButtonStyle.Tonal -> colorScheme.onSecondaryContainer
        BackupButtonStyle.Outlined,
        BackupButtonStyle.Text -> colorScheme.primary
    }
    val disabledContainerColor = when (style) {
        BackupButtonStyle.Filled,
        BackupButtonStyle.Tonal -> colorScheme.onSurface.copy(alpha = 0.12f)

        BackupButtonStyle.Outlined,
        BackupButtonStyle.Text -> Color.Transparent
    }
    val disabledContentColor = colorScheme.onSurface.copy(alpha = 0.38f)
    val shape = RoundedCornerShape(50)
    val description = contentDescription
    val buttonModifier = modifier
        .heightIn(min = 48.dp)
        .let { base ->
            if (description != null) {
                base.semantics { this.contentDescription = description }
            } else {
                base
            }
        }
    val labelModifier = if (description != null) {
        Modifier.clearAndSetSemantics { }
    } else {
        Modifier
    }
    val content: @Composable RowScope.() -> Unit = {
        val foreground = if (enabled) resolvedContentColor else disabledContentColor
        if (icon != null) {
            AppIcon(
                imageVector = icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        AppText(
            text = text,
            style = LegadoTheme.typography.labelLargeEmphasized,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = labelModifier,
        )
    }
    val colors = ButtonDefaults.buttonColors(
        containerColor = resolvedContainerColor,
        contentColor = resolvedContentColor,
        disabledContainerColor = disabledContainerColor,
        disabledContentColor = disabledContentColor,
    )
    val contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    when (style) {
        BackupButtonStyle.Filled -> Button(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = contentPadding,
            content = content,
        )

        BackupButtonStyle.Tonal -> FilledTonalButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = contentPadding,
            content = content,
        )

        BackupButtonStyle.Outlined -> OutlinedButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            border = BorderStroke(
                1.dp,
                if (enabled) {
                    borderColor ?: colorScheme.outlineVariant
                } else {
                    colorScheme.outlineVariant.copy(alpha = 0.5f)
                },
            ),
            contentPadding = contentPadding,
            content = content,
        )

        BackupButtonStyle.Text -> TextButton(
            onClick = onClick,
            modifier = buttonModifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = contentPadding,
            content = content,
        )
    }
}

// endregion
