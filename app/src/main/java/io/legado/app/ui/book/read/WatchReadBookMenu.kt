package io.legado.app.ui.book.read

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme

/**
 * 表端专用的紧凑阅读菜单。
 *
 * 手机版 ReadBookMenuBar 的顶栏有 5 个按钮、底栏有 5 个按钮，在 233dp 圆屏上最左/最右按钮
 * 落在圆弧之外，设置子页也会被左右裁切。表端改为居中的 232dp 卡片：主菜单只保留最常用的
 * 目录 / 书签 / 深浅色 / 上下一章 / 设置；设置子页只保留字号、行距与深浅色切换，并复用
 * ReadBook 原有的 Intent 与配置更新逻辑，不改变手机端布局。
 */
@Composable
internal fun WatchReadBookMenu(
    state: ReadBookUiState,
    onIntent: (ReadBookIntent) -> Unit,
) {
    if (!state.menuVisible) return
    val route = state.menuState.currentRoute
    val colors = LegadoTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onIntent(ReadBookIntent.HideMenu) })
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .width(232.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {},
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
        ) {
            when (route) {
                ReadBookMenuRoute.ReadStyle -> WatchReadStylePage(
                    state = state,
                    onIntent = onIntent,
                )
                else -> WatchReadMainPage(
                    state = state,
                    onIntent = onIntent,
                )
            }
        }
    }
}

@Composable
private fun WatchReadMainPage(
    state: ReadBookUiState,
    onIntent: (ReadBookIntent) -> Unit,
) {
    val title = state.bookName.ifBlank { state.chapterName }.ifBlank { "阅读" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.chapterName,
                    fontSize = 10.sp,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            WatchMenuIconButton(
                icon = Icons.Default.Close,
                contentDescription = stringResource(R.string.a11y_close_read_menu),
                onClick = { onIntent(ReadBookIntent.HideMenu) },
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WatchMenuAction(
                icon = Icons.AutoMirrored.Filled.List,
                label = stringResource(R.string.chapter_list),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.OpenChapterList) },
            )
            WatchMenuAction(
                icon = Icons.Default.Bookmark,
                label = stringResource(R.string.bookmark),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.AddBookmark) },
            )
            WatchMenuAction(
                icon = Icons.Default.Brightness6,
                label = stringResource(R.string.theme),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.ToggleDayNight) },
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WatchMenuAction(
                icon = Icons.Default.SkipPrevious,
                label = stringResource(R.string.previous_chapter),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.PrevChapter) },
            )
            WatchMenuAction(
                icon = Icons.Default.SkipNext,
                label = stringResource(R.string.next_chapter),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.NextChapter) },
            )
            WatchMenuAction(
                icon = Icons.Default.Settings,
                label = stringResource(R.string.setting),
                modifier = Modifier.weight(1f),
                onClick = {
                    onIntent(ReadBookIntent.OpenReadMenuRoute(ReadBookMenuRoute.ReadStyle))
                },
            )
        }
    }
}

@Composable
private fun WatchReadStylePage(
    state: ReadBookUiState,
    onIntent: (ReadBookIntent) -> Unit,
) {
    val textSize = state.styleConfig.textSize.coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)
    val lineSpacing = state.sheetConfig.lineSpacing.coerceIn(MIN_LINE_SPACING, MAX_LINE_SPACING)
    val labelSize = stringResource(R.string.text_size)
    val labelLineSpacing = stringResource(R.string.line_size)
    val decrease = stringResource(R.string.a11y_decrease)
    val increase = stringResource(R.string.a11y_increase)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WatchMenuIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = { onIntent(ReadBookIntent.ReadMenuBack) },
            )
            Text(
                text = stringResource(R.string.read_config),
                modifier = Modifier.weight(1f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            WatchMenuIconButton(
                icon = Icons.Default.Close,
                contentDescription = stringResource(R.string.a11y_close_read_menu),
                onClick = { onIntent(ReadBookIntent.HideMenu) },
            )
        }
        WatchStepperRow(
            label = labelSize,
            value = textSize.toString(),
            decreaseContentDescription = "$labelSize $decrease",
            increaseContentDescription = "$labelSize $increase",
            canDecrease = textSize > MIN_TEXT_SIZE,
            canIncrease = textSize < MAX_TEXT_SIZE,
            onDecrease = {
                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.TextSize(textSize - 1)))
            },
            onIncrease = {
                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.TextSize(textSize + 1)))
            },
        )
        WatchStepperRow(
            label = labelLineSpacing,
            value = lineSpacing.toString(),
            decreaseContentDescription = "$labelLineSpacing $decrease",
            increaseContentDescription = "$labelLineSpacing $increase",
            canDecrease = lineSpacing > MIN_LINE_SPACING,
            canIncrease = lineSpacing < MAX_LINE_SPACING,
            onDecrease = {
                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.LineSpacing(lineSpacing - 1)))
            },
            onIncrease = {
                onIntent(ReadBookIntent.UpdateConfig(ConfigUpdate.LineSpacing(lineSpacing + 1)))
            },
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WatchMenuAction(
                icon = Icons.Default.Brightness6,
                label = stringResource(R.string.theme),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.ToggleDayNight) },
            )
            WatchMenuAction(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                label = stringResource(R.string.back),
                modifier = Modifier.weight(1f),
                onClick = { onIntent(ReadBookIntent.ReadMenuBack) },
            )
        }
    }
}

@Composable
private fun WatchMenuAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LegadoTheme.colorScheme.surfaceContainerHighest)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = label,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WatchMenuIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun WatchStepperRow(
    label: String,
    value: String,
    decreaseContentDescription: String,
    increaseContentDescription: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            maxLines = 1,
        )
        WatchStepButton(
            text = "−",
            contentDescription = decreaseContentDescription,
            enabled = canDecrease,
            onClick = onDecrease,
        )
        Text(
            text = value,
            modifier = Modifier.width(34.dp),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        WatchStepButton(
            text = "+",
            contentDescription = increaseContentDescription,
            enabled = canIncrease,
            onClick = onIncrease,
        )
    }
}

@Composable
private fun WatchStepButton(
    text: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(LegadoTheme.colorScheme.surfaceContainerHighest)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 17.sp,
            color = if (enabled) {
                LegadoTheme.colorScheme.onSurface
            } else {
                LegadoTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            },
        )
    }
}

private const val MIN_TEXT_SIZE = 10
private const val MAX_TEXT_SIZE = 40
private const val MIN_LINE_SPACING = 0
private const val MAX_LINE_SPACING = 20
