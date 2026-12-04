package com.family.guard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/*
 * iOS 系统色板。取 Apple HIG 的 system* 语义色，亮色 / 暗色各一套，
 * 避免 Material 默认的紫蓝配色和壁纸取色。
 */
object IosColors {
    // 亮色
    val Blue = Color(0xFF007AFF)
    val Green = Color(0xFF34C759)
    val Red = Color(0xFFFF3B30)
    val Orange = Color(0xFFFF9500)
    val Background = Color(0xFFF2F2F7)      // systemGroupedBackground
    val Card = Color(0xFFFFFFFF)            // secondarySystemGroupedBackground
    val Fill = Color(0xFFE5E5EA)            // systemGray5：次级按钮 / 输入框底
    val Label = Color(0xFF000000)
    val SecondaryLabel = Color(0xFF3C3C43).copy(alpha = 0.60f)
    val Separator = Color(0xFF3C3C43).copy(alpha = 0.29f)

    // 暗色
    val BlueDark = Color(0xFF0A84FF)
    val GreenDark = Color(0xFF30D158)
    val RedDark = Color(0xFFFF453A)
    val OrangeDark = Color(0xFFFF9F0A)
    val BackgroundDark = Color(0xFF000000)
    val CardDark = Color(0xFF1C1C1E)
    val FillDark = Color(0xFF2C2C2E)
    val LabelDark = Color(0xFFFFFFFF)
    val SecondaryLabelDark = Color(0xFFEBEBF5).copy(alpha = 0.60f)
    val SeparatorDark = Color(0xFF545458).copy(alpha = 0.65f)

    /** 卡片圆角：iOS 分组列表是 10-12pt，这里取 12。 */
    val CardRadius = 12.dp
}

private val LightColors = lightColorScheme(
    primary = IosColors.Blue,
    onPrimary = Color.White,
    primaryContainer = IosColors.Blue.copy(alpha = 0.12f),
    onPrimaryContainer = IosColors.Blue,
    secondary = IosColors.Green,
    onSecondary = Color.White,
    secondaryContainer = IosColors.Green.copy(alpha = 0.14f),
    onSecondaryContainer = IosColors.Green,
    tertiary = IosColors.Orange,
    onTertiary = Color.White,
    background = IosColors.Background,
    onBackground = IosColors.Label,
    surface = IosColors.Card,
    onSurface = IosColors.Label,
    surfaceVariant = IosColors.Fill,
    onSurfaceVariant = IosColors.SecondaryLabel,
    outline = IosColors.Separator,
    outlineVariant = IosColors.Separator,
    error = IosColors.Red,
    onError = Color.White,
    errorContainer = IosColors.Red.copy(alpha = 0.12f),
    onErrorContainer = IosColors.Red,
)

private val DarkColors = darkColorScheme(
    primary = IosColors.BlueDark,
    onPrimary = Color.White,
    primaryContainer = IosColors.BlueDark.copy(alpha = 0.20f),
    onPrimaryContainer = IosColors.BlueDark,
    secondary = IosColors.GreenDark,
    onSecondary = Color.Black,
    secondaryContainer = IosColors.GreenDark.copy(alpha = 0.20f),
    onSecondaryContainer = IosColors.GreenDark,
    tertiary = IosColors.OrangeDark,
    onTertiary = Color.Black,
    background = IosColors.BackgroundDark,
    onBackground = IosColors.LabelDark,
    surface = IosColors.CardDark,
    onSurface = IosColors.LabelDark,
    surfaceVariant = IosColors.FillDark,
    onSurfaceVariant = IosColors.SecondaryLabelDark,
    outline = IosColors.SeparatorDark,
    outlineVariant = IosColors.SeparatorDark,
    error = IosColors.RedDark,
    onError = Color.White,
    errorContainer = IosColors.RedDark.copy(alpha = 0.20f),
    onErrorContainer = IosColors.RedDark,
)

/** iOS 圆角比 Material 小：卡片 12、按钮 12、小控件 8。 */
private val IosShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

/**
 * 刻意关掉 Material You 动态取色：开着的话 Android 12+ 会用壁纸色重绘整套配色，
 * 跟 iPhone 观感完全对不上。
 */
@Composable
fun FamilyGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = GuardTypography,
        shapes = IosShapes,
        content = content,
    )
}
