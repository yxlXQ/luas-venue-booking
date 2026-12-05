package cn.luas.cgyy.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---- 设计令牌（Cal.com 式留白 + 克制蓝） ----
val Ink = Color(0xFF1C1C1E)
val InkSecondary = Color(0xFF6E6E73)
val InkSoft = InkSecondary
val InkTertiary = Color(0xFF9A9AA0)
val Canvas = Color(0xFFF7F7F8)
val Surface = Color(0xFFFFFFFF)
val Hairline = Color(0xFFE9E9EB)
val Accent = Color(0xFF1B5CA8)
val AccentSoft = Color(0xFFEDF3FA)
val AccentInk = Color(0xFF123F74)
val Success = Color(0xFF127A56)
val SuccessSoft = Color(0xFFE8F3EE)
val Warn = Color(0xFF9A6700)
val WarnSoft = Color(0xFFFAF2E1)
val Danger = Color(0xFFB42318)
val DangerSoft = Color(0xFFFBEAE8)
val Muted = Color(0xFF8A8A8E)
val MutedSoft = Color(0xFFF1F1F3)

// 兼容旧引用
val PageBg = Canvas
val Line = Hairline
val BrandBlue = Accent
val BrandBlueDark = AccentInk
val BrandBlueLight = AccentSoft
val BookedRed = Danger
val BookedBg = DangerSoft
val LockAmber = Warn
val LockBg = WarnSoft
val FreeGreen = Success
val FreeBg = SuccessSoft
val PastGrey = InkTertiary
val PastBg = MutedSoft

private val Colors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = AccentSoft,
    onPrimaryContainer = AccentInk,
    secondary = Success,
    onSecondary = Color.White,
    background = Canvas,
    onBackground = Ink,
    surface = Surface,
    onSurface = Ink,
    surfaceVariant = MutedSoft,
    onSurfaceVariant = InkSecondary,
    outline = Hairline,
    error = Danger,
)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    headlineSmall = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun CgyyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Colors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(26.dp),
        ),
        typography = AppTypography,
        content = content,
    )
}
