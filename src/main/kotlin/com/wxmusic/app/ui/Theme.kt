package com.wxmusic.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计语言「Nocturne · 夜曲」：
 * 墨黑底 (#0A0A0F) + 暖琥珀主色 (#FF7A1A → #FFB347) + 象牙白文字 (#F5F1EA)，
 * 杂志编辑式的强排版层级、细发丝线、克制的留白与大面积封面艺术。
 */
object Palette {
    val BgDeep = Color(0xFF07070B)
    val Bg = Color(0xFF0A0A0F)
    val Surface = Color(0xFF13131B)
    val SurfaceHigh = Color(0xFF1B1B26)
    val SurfaceGlass = Color(0x0DFFFFFF)
    val Line = Color(0x12FFFFFF)          // 发丝线
    val LineStrong = Color(0x26FFFFFF)

    val Accent = Color(0xFFFF7A1A)          // 琥珀橙
    val Accent2 = Color(0xFFFFB347)         // 金橙
    val Good = Color(0xFF5FD4A0)            // 薄荷（无损/省积分）
    val Warn = Color(0xFFFFB547)
    val Bad = Color(0xFFFF5D6C)
    val Gold = Color(0xFFF6C768)

    val TextPrimary = Color(0xFFF5F1EA)     // 象牙白
    val TextSecondary = Color(0xFFA39E96)   // 暖灰
    val TextTertiary = Color(0xFF6B6760)    // 暗暖灰

    val BrandGradient = Brush.horizontalGradient(listOf(Color(0xFFFF6A00), Color(0xFFFFB347)))
    val BrandGradientVertical = Brush.verticalGradient(listOf(Color(0xFFFF8A2B), Color(0xFFFF6A00)))
    val GoodGradient = Brush.horizontalGradient(listOf(Color(0xFF3FCB95), Color(0xFF2BB8A8)))
    val Ink = Color(0xFF0A0A0F)
}

private val WxColorScheme = darkColorScheme(
    primary = Palette.Accent,
    onPrimary = Color(0xFF1A0D00),
    primaryContainer = Color(0xFF3A2410),
    onPrimaryContainer = Color(0xFFFFE0C2),
    secondary = Palette.Accent2,
    onSecondary = Color(0xFF1A0D00),
    secondaryContainer = Color(0xFF2E2418),
    onSecondaryContainer = Color(0xFFFFE8CC),
    tertiary = Palette.Good,
    onTertiary = Color(0xFF04261A),
    background = Palette.Bg,
    onBackground = Palette.TextPrimary,
    surface = Palette.Bg,
    onSurface = Palette.TextPrimary,
    surfaceVariant = Palette.Surface,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.SurfaceHigh,
    surfaceContainerHighest = Color(0xFF22222E),
    surfaceContainerLow = Color(0xFF0F0F16),
    surfaceContainerLowest = Palette.BgDeep,
    outline = Palette.LineStrong,
    outlineVariant = Palette.Line,
    error = Palette.Bad,
    onError = Color.White,
    scrim = Color(0xCC000000)
)

private val AppFont = FontFamily.SansSerif

private val WxTypography = Typography(
    displayLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold, fontSize = 42.sp, letterSpacing = (-1.2).sp, lineHeight = 46.sp),
    displayMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, letterSpacing = (-0.8).sp, lineHeight = 38.sp),
    headlineLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.5).sp, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, letterSpacing = (-0.3).sp, lineHeight = 29.sp),
    headlineSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = (-0.1).sp, lineHeight = 25.sp),
    titleLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, letterSpacing = 0.sp, lineHeight = 23.sp),
    titleMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, letterSpacing = 0.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, letterSpacing = 0.1.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp, letterSpacing = 0.3.sp)
)

@Composable
fun WxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WxColorScheme, typography = WxTypography, content = content)
}

val CardShape = RoundedCornerShape(22.dp)
val ChipShape = RoundedCornerShape(50)
val SmallShape = RoundedCornerShape(7.dp)
