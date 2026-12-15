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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

/** 작은 동그라미 체크 — 체크/지각/미완료 색을 입힌다 */
@Composable
fun CheckCircle(checked: Boolean, late: Boolean, onClick: () -> Unit, size: Int = 30) {
    val bg = when {
        late -> PokeColors.orange
        checked -> PokeColors.green
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.6.dp, if (checked || late) bg else PokeColors.line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (checked || late) "✓" else "",
            color = Color.White,
            fontSize = (size * 0.55).sp,
            fontWeight = FontWeight.Bold,
        )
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
