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
 * 品牌色板：家庭守护 = 信任 + 温度 + 安全。
 * 主色青绿（安全感、成长），辅色琥珀（奖励 / 待处理），危险红只做点缀。
 * 亮暗各一套，三端（Web / 家长端 / 孩子端）共用同一套色值。
 */
object BrandColors {
    // 亮色
    val Brand = Color(0xFF0D9488)
    val BrandStrong = Color(0xFF0F766E)
    val Accent = Color(0xFFF59E0B)
    val Success = Color(0xFF16A34A)
    val Danger = Color(0xFFDC2626)
    val Background = Color(0xFFF6F8F8)
    val Surface = Color(0xFFFFFFFF)
    val Fill = Color(0xFFEEF2F1)
    val Text = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF0F172A).copy(alpha = 0.62f)
    val Border = Color(0xFFE2E8E8)

    // 暗色
    val BrandDark = Color(0xFF2DD4BF)
    val BrandStrongDark = Color(0xFF14B8A6)
    val AccentDark = Color(0xFFFBBF24)
    val SuccessDark = Color(0xFF4ADE80)
    val DangerDark = Color(0xFFF87171)
    val BackgroundDark = Color(0xFF0B1215)
    val SurfaceDark = Color(0xFF151F23)
    val FillDark = Color(0xFF1F2A2E)
    val TextDark = Color(0xFFF1F5F9)
    val TextSecondaryDark = Color(0xFFF1F5F9).copy(alpha = 0.62f)
    val BorderDark = Color(0xFF2A363B)

    /** 卡片圆角：家长端 / Web 16，孩子端可用 20。 */
    val CardRadius = 16.dp
}

private val LightColors = lightColorScheme(
    primary = BrandColors.Brand,
    onPrimary = Color.White,
    primaryContainer = BrandColors.Brand.copy(alpha = 0.10f),
    onPrimaryContainer = BrandColors.BrandStrong,
    secondary = BrandColors.Accent,
    onSecondary = Color.White,
    secondaryContainer = BrandColors.Accent.copy(alpha = 0.12f),
    onSecondaryContainer = Color(0xFF7C4A03),
    tertiary = BrandColors.Success,
    onTertiary = Color.White,
    background = BrandColors.Background,
    onBackground = BrandColors.Text,
    surface = BrandColors.Surface,
    onSurface = BrandColors.Text,
    surfaceVariant = BrandColors.Fill,
    onSurfaceVariant = BrandColors.TextSecondary,
    outline = BrandColors.Border,
    outlineVariant = BrandColors.Border,
    error = BrandColors.Danger,
    onError = Color.White,
    errorContainer = BrandColors.Danger.copy(alpha = 0.10f),
    onErrorContainer = BrandColors.Danger,
)

private val DarkColors = darkColorScheme(
    primary = BrandColors.BrandDark,
    onPrimary = Color(0xFF00201C),
    primaryContainer = BrandColors.BrandDark.copy(alpha = 0.18f),
    onPrimaryContainer = BrandColors.BrandDark,
    secondary = BrandColors.AccentDark,
    onSecondary = Color(0xFF241703),
    secondaryContainer = BrandColors.AccentDark.copy(alpha = 0.18f),
    onSecondaryContainer = BrandColors.AccentDark,
    tertiary = BrandColors.SuccessDark,
    onTertiary = Color(0xFF05230F),
    background = BrandColors.BackgroundDark,
    onBackground = BrandColors.TextDark,
    surface = BrandColors.SurfaceDark,
    onSurface = BrandColors.TextDark,
    surfaceVariant = BrandColors.FillDark,
    onSurfaceVariant = BrandColors.TextSecondaryDark,
    outline = BrandColors.BorderDark,
    outlineVariant = BrandColors.BorderDark,
    error = BrandColors.DangerDark,
    onError = Color(0xFF2A0505),
    errorContainer = BrandColors.DangerDark.copy(alpha = 0.18f),
    onErrorContainer = BrandColors.DangerDark,
)

/** 卡片 16、按钮 14、输入框 12、chip 胶囊。 */
private val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

/**
 * 关闭 Material You 动态取色：否则 Android 12+ 会用壁纸色覆盖品牌配色。
 */
@Composable
fun FamilyGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = GuardTypography,
        shapes = BrandShapes,
        content = content,
    )
}
