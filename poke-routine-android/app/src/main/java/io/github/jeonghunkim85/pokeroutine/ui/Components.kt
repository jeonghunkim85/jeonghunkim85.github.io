package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.jeonghunkim85.pokeroutine.net.PokeApi

/**
 * 토스트 한 줄의 종류·표시 시간을 그대로 전달하는 SnackbarVisuals — v2.1.4.
 * 일반 알림은 4초, 도감 마일스톤 축하(KIND_MILESTONE)는 10초 동안 금색으로 길게 띄운다.
 */
class PokeToastVisuals(
    override val message: String,
    val kind: String = PokeToast.KIND_INFO,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false

    companion object {
        /** 알림 종류에 맞는 표시 시간 — 마일스톤은 놓치지 않게 길게 */
        fun durationFor(kind: String): SnackbarDuration =
            if (kind == PokeToast.KIND_MILESTONE) SnackbarDuration.Long else SnackbarDuration.Short

        fun of(item: PokeToast): PokeToastVisuals =
            PokeToastVisuals(item.text, item.kind, durationFor(item.kind))
    }
}

/**
 * 토스트(스낵바) — v2.1.3 · v2.1.4.
 *
 * Material3 기본 Snackbar 는 배경·글자를 테마의 `inverseSurface`/`inverseOnSurface` 에 맡기는데,
 * PokeTheme 의 Typography 가 bodyMedium 등에 어두운 글자색(PokeColors.ink)을 박아 두어
 * 기본 스낵바의 어두운 배경 위에서 글자가 묻혔다(라이트·다크 모드 모두).
 * 그래서 테마 색 반전에 기대지 않고 명시적 고대비 색으로 직접 그린다 —
 * 일반 알림: 어두운 캡슐(#1E2430) + 순백 글자(#FFFFFF) + 옅은 테두리·그림자.
 * 도감 마일스톤 축하(v2.1.4): 금색 캡슐(#FBBF24) + 진한 갈색 글자(#3F1D00), 조금 더 크고 굵게.
 */
@Composable
fun PokeSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        val milestone = (data.visuals as? PokeToastVisuals)?.kind == PokeToast.KIND_MILESTONE
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (milestone) PokeColors.milestoneBg else PokeColors.toastBg,
            contentColor = if (milestone) PokeColors.milestoneText else PokeColors.toastText,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (milestone) PokeColors.milestoneBorder else PokeColors.toastBorder,
            ),
            shadowElevation = 8.dp,
            modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp),
        ) {
            Text(
                text = data.visuals.message,
                color = if (milestone) PokeColors.milestoneText else PokeColors.toastText,
                fontSize = if (milestone) 16.sp else 14.sp,
                lineHeight = if (milestone) 22.sp else 20.sp,
                fontWeight = if (milestone) FontWeight.Bold else FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(
                    horizontal = 16.dp,
                    vertical = if (milestone) 14.dp else 12.dp,
                ),
            )
        }
    }
}

/** 흰 카드 — 웹앱의 .card 와 같은 모양 */
@Composable
fun PokeCard(
    modifier: Modifier = Modifier,
    padding: Int = 16,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = PokeColors.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, PokeColors.line),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(padding.dp), content = content)
    }
}

@Composable
fun Pill(
    text: String,
    bg: Color = PokeColors.yellowSoft,
    fg: Color = PokeColors.yellowDeep,
    modifier: Modifier = Modifier,
    bold: Boolean = true,
) {
    Surface(color = bg, shape = RoundedCornerShape(999.dp), modifier = modifier) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

/** 등급 배지 색 — 웹앱 css 의 `.rar-*` 와 같은 색감(일반=회색·고급=초록·희귀=파랑·전설=보라·환상=로즈) */
fun rarityColors(r: PokeApi.Rarity): Pair<Color, Color> = when (r) {
    PokeApi.Rarity.COMMON -> Color(0xFFF4F2ED) to Color(0xFF6B7280)
    PokeApi.Rarity.UNCOMMON -> PokeColors.greenSoft to PokeColors.green
    PokeApi.Rarity.RARE -> PokeColors.blueSoft to PokeColors.blue
    PokeApi.Rarity.LEGENDARY -> Color(0xFFF1E5FF) to Color(0xFF6D28D9)
    PokeApi.Rarity.MYTHICAL -> Color(0xFFFFE1EE) to Color(0xFFDB2777)
}

/**
 * 등급 배지(일반·고급·희귀·전설·환상) — 웹앱과 같은 기준(PokeApi.Rarity).
 * 종 정보를 받아 오면 그리고, 아직 못 받았거나 알 단계면 아무것도 그리지 않는다.
 */
@Composable
fun RarityBadge(speciesId: Int?, modifier: Modifier = Modifier, small: Boolean = false) {
    val id = speciesId ?: 0
    if (id <= 0) return
    var rarity by remember(id) { mutableStateOf<PokeApi.Rarity?>(null) }
    LaunchedEffect(id) {
        rarity = runCatching { PokeApi.species(id) }.getOrNull()?.rarity
    }
    val r = rarity ?: return
    val (bg, fg) = rarityColors(r)
    Surface(color = bg, shape = RoundedCornerShape(999.dp), modifier = modifier) {
        Text(
            text = r.label,
            color = fg,
            fontSize = if (small) 9.5.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = if (small) 5.dp else 9.dp, vertical = if (small) 1.dp else 4.dp),
        )
    }
}

@Composable
fun XpBar(progress: Float, modifier: Modifier = Modifier, color: Color = PokeColors.yellow, height: Int = 12) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(PokeColors.line),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(height.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(color),
        )
    }
}

/** 알 그림 — 아직 종이 정해지지 않았거나 그림을 못 받았을 때 */
@Composable
fun EggArt(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val bodyW = w * 0.72f
        val bodyH = h * 0.84f
        val left = (w - bodyW) / 2f
        val top = (h - bodyH) / 2f
        drawOval(color = Color(0xFFFBEFD2), topLeft = Offset(left, top), size = Size(bodyW, bodyH))
        drawOval(
            color = Color(0xFFE2C186),
            topLeft = Offset(left, top),
            size = Size(bodyW, bodyH),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.02f),
        )
        drawCircle(Color(0xFFEBD09B), radius = w * 0.055f, center = Offset(w * 0.62f, h * 0.42f))
        drawCircle(Color(0xFFEBD09B), radius = w * 0.07f, center = Offset(w * 0.42f, h * 0.66f))
        drawCircle(Color(0xFFEBD09B), radius = w * 0.04f, center = Offset(w * 0.63f, h * 0.72f))
        drawOval(
            color = Color.White.copy(alpha = 0.75f),
            topLeft = Offset(w * 0.31f, h * 0.29f),
            size = Size(w * 0.16f, h * 0.2f),
        )
    }
}

/**
 * 포켓몬 그림 — 첫 URL 이 실패하면 두 번째, 그것도 실패하면 알 그림.
 * GIF 는 Coil(ImageDecoder)이 그대로 움직여 그린다.
 */
@Composable
fun SpriteImage(
    primary: String,
    fallback: String = "",
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    var stage by remember(primary, fallback) { mutableIntStateOf(0) }
    val url = when {
        stage == 0 && primary.isNotEmpty() -> primary
        stage <= 1 && fallback.isNotEmpty() -> fallback
        else -> ""
    }
    if (url.isEmpty()) {
        EggArt(modifier)
        return
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier,
        contentScale = contentScale,
        onError = { stage = if (stage == 0) 1 else 2 },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String = "확인",
    cancelText: String = "취소",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) {
                Text(confirmText, color = if (danger) PokeColors.red else PokeColors.yellowDeep, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancelText, color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = modifier.padding(bottom = 6.dp))
}

@Composable
fun LabeledRow(label: String, value: String, valueColor: Color = PokeColors.ink) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(84.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(PokeColors.line))
}

@Composable
fun EmptyBox(text: String, hint: String? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = PokeColors.muted)
        if (hint != null) {
            Spacer(Modifier.height(4.dp))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = PokeColors.muted)
        }
    }
}

/**
 * 체크 표시 — 정시 완료(초록)/지각 완료(주황)/미완료(빈 칸)를 한눈에 구분한다.
 * 체크마크는 글자("✓")가 아니라 Canvas 로 직접 그린다 — 폰트 패딩·해상도에 따라
 * 작아지거나 잘려 보이던 문제를 없애기 위해서다.
 */
@Composable
fun CheckCircle(checked: Boolean, late: Boolean, onClick: () -> Unit, size: Int = 40) {
    val filled = checked || late
    val bg = when {
        late -> Color(0xFFF59E0B)
        checked -> Color(0xFF10B981)
        else -> Color.White
    }
    val outline = if (filled) bg else Color(0xFFD5CBB8)
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(shape)
            .background(bg)
            .border(1.8.dp, outline, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (filled) {
            Canvas(modifier = Modifier.size(size.dp)) {
                val w = this.size.width
                val h = this.size.height
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.24f, h * 0.52f)
                    lineTo(w * 0.42f, h * 0.70f)
                    lineTo(w * 0.76f, h * 0.33f)
                }
                drawPath(
                    path = path,
                    color = Color.White,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.8.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round,
                    ),
                )
            }
        }
    }
}

@Composable
fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false) {
    Surface(
        color = if (primary) PokeColors.yellow else Color.White,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (primary) PokeColors.yellow else PokeColors.line),
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) (if (primary) Color(0xFF3A2A00) else PokeColors.ink) else PokeColors.muted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}
