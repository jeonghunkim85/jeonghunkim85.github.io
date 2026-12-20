package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.RoundedCornerShape

/** 웹앱 CSS 의 크림 배경·노란 포인트를 그대로 가져온 팔레트 */
object PokeColors {
    val cream = Color(0xFFFFFDF7)
    val card = Color(0xFFFFFFFF)
    val ink = Color(0xFF2B2B33)
    val muted = Color(0xFF6B7280)
    val line = Color(0xFFEFE7DA)
    val yellow = Color(0xFFFFB627)
    val yellowSoft = Color(0xFFFFF3D6)
    val yellowDeep = Color(0xFFB47500)
    val green = Color(0xFF2E9E5B)
    val greenSoft = Color(0xFFE4F5EA)
    val orange = Color(0xFFF97316)
    val orangeSoft = Color(0xFFFFEBD9)
    val red = Color(0xFFDC2626)
    val redSoft = Color(0xFFFDE8E8)
    val blue = Color(0xFF3B82F6)
    val blueSoft = Color(0xFFE7EFFF)
    val purple = Color(0xFF7C3AED)

    /* 토스트(스낵바) — v2.1.3. 테마의 surface/onSurface 반전에 기대지 않는 고대비 색.
       라이트·다크 모드 모두에서 어두운 캡슐(#1E2430) 위에 순백 글자(#FFFFFF)로 읽힌다. */
    val toastBg = Color(0xFF1E2430)
    val toastText = Color(0xFFFFFFFF)
    val toastBorder = Color(0x66FFFFFF)

    /* 도감 마일스톤 코인 지급 축하 알림 — v2.1.4. 웹앱 금색 축하 배너와 같은 색감:
       금색 배경(#FBBF24) 위 진한 갈색 글자(#3F1D00)로 다른 토스트와 한눈에 구분된다. */
    val milestoneBg = Color(0xFFFBBF24)
    val milestoneBorder = Color(0xFFF59E0B)
    val milestoneText = Color(0xFF3F1D00)
}

private val scheme = lightColorScheme(
    primary = PokeColors.yellow,
    onPrimary = Color(0xFF3A2A00),
    primaryContainer = PokeColors.yellowSoft,
    onPrimaryContainer = PokeColors.yellowDeep,
    background = PokeColors.cream,
    onBackground = PokeColors.ink,
    surface = PokeColors.card,
    onSurface = PokeColors.ink,
    surfaceVariant = PokeColors.yellowSoft,
    onSurfaceVariant = PokeColors.ink,
    outline = PokeColors.line,
    error = PokeColors.red,
)

private val type = Typography(
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = PokeColors.ink),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, color = PokeColors.ink),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = PokeColors.muted),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = PokeColors.ink),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = PokeColors.ink),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = PokeColors.ink),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = PokeColors.muted),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PokeTheme(content: @Composable () -> Unit) {
    @Suppress("UNUSED_EXPRESSION")
    isSystemInDarkTheme() // 앱은 항상 밝은 테마(웹앱과 같은 크림색)로 그린다
    MaterialTheme(colorScheme = scheme, typography = type, shapes = shapes, content = content)
}
