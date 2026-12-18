package io.legado.app.feature.watch

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 手表上传界面专用的轻量深色配色，不依赖手机端 LegadoTheme / Miuix / 动态取色。
 * 高对比度的亮主色 + 深背景，适配 192dp–240dp 圆/方屏与户外可读性。
 */
object WatchUploadColors {
    val Background = Color(0xFF0B0F14)
    val Surface = Color(0xFF151B22)
    val SurfaceHigh = Color(0xFF1F2730)
    val OnSurface = Color(0xFFE7EDF4)
    val OnSurfaceMuted = Color(0xFFA8B4C2)
    val Primary = Color(0xFF8FD3FF)
    val OnPrimary = Color(0xFF00344E)
    val PrimaryContainer = Color(0xFF1B4A63)
    val OnPrimaryContainer = Color(0xFFD5EEFF)
    val Success = Color(0xFF7BE0A4)
    val Warning = Color(0xFFFFC66D)
    val Error = Color(0xFFFFB4AB)
    val OnError = Color(0xFF5C0A0A)
    val ErrorContainer = Color(0xFF5C1E1E)
    val OnErrorContainer = Color(0xFFFFDAD6)
    val Outline = Color(0xFF3A4552)
}

private val WatchDarkColorScheme = darkColorScheme(
    primary = WatchUploadColors.Primary,
    onPrimary = WatchUploadColors.OnPrimary,
    primaryContainer = WatchUploadColors.PrimaryContainer,
    onPrimaryContainer = WatchUploadColors.OnPrimaryContainer,
    secondary = Color(0xFFB5D6E8),
    onSecondary = Color(0xFF1F3440),
    secondaryContainer = WatchUploadColors.SurfaceHigh,
    onSecondaryContainer = WatchUploadColors.OnSurface,
    background = WatchUploadColors.Background,
    onBackground = WatchUploadColors.OnSurface,
    surface = WatchUploadColors.Surface,
    onSurface = WatchUploadColors.OnSurface,
    onSurfaceVariant = WatchUploadColors.OnSurfaceMuted,
    outline = WatchUploadColors.Outline,
    error = WatchUploadColors.Error,
    onError = WatchUploadColors.OnError,
    errorContainer = WatchUploadColors.ErrorContainer,
    onErrorContainer = WatchUploadColors.OnErrorContainer,
)

private val WatchTypography = Typography(
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun WatchUploadTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WatchDarkColorScheme,
        typography = WatchTypography,
        content = content,
    )
}
