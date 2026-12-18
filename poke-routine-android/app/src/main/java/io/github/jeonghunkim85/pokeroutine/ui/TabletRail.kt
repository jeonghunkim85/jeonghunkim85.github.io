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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.Util

/**
 * 태블릿 좌측 내비게이션 레일 — 목업(시안 A) 그대로.
 * 위에서부터 브랜드 · 탭 5개, 아래에 코인·사탕 지갑, 부모님 잠금, 마지막 저장 시각.
 * 가로·세로 태블릿 모두 이 레일을 유지한다(폰은 하단 NavigationBar 그대로).
 */
@Composable
fun PokeNavigationRail(
    vm: AppViewModel,
    current: PokeTab,
    onSelect: (PokeTab) -> Unit,
    railWidthDp: Int,
    onLock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val unlocked = vm.isUnlocked()
    val candy = st.bag.candy

    Column(
        modifier = modifier
            .width(railWidthDp.dp)
            .fillMaxHeight()
            .background(PokeColors.card)
            .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        /* 브랜드 */
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PokeBallMark(size = 26)
            Spacer(Modifier.height(6.dp))
            Text("포켓루틴", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = PokeColors.ink)
        }
        Spacer(Modifier.height(18.dp))

        /* 탭 */
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (t in PokeTab.entries) {
                /* ⚔️ 배틀 기능이 꺼져 있으면 배틀 탭을 숨긴다(웹앱 renderHeader 와 같은 규칙) */
                if (t == PokeTab.BATTLE && !vm.battleEnabled()) continue
                val on = t == current
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) PokeColors.yellowSoft else Color.Transparent)
                        .clickable { onSelect(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t.icon, fontSize = 19.sp)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            t.shortLabel,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (on) PokeColors.yellowDeep else PokeColors.muted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        /* 지갑 — 코인 · 사탕 */
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WalletChip("🪙 ${st.coins}", bg = PokeColors.yellowSoft, fg = PokeColors.yellowDeep)
            WalletChip("🍬 $candy", bg = Color(0xFFFFF6E0), fg = Color(0xFF8A5A08))
        }
        Spacer(Modifier.height(8.dp))

        /* 부모님 잠금 · 마지막 저장 */
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, PokeColors.line),
                modifier = Modifier.fillMaxWidth().clickable { if (unlocked) vm.lockNow() else onLock() },
            ) {
                Text(
                    if (unlocked) "🔓 부모님\n모드" else "🔒 부모님\n잠금",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (unlocked) PokeColors.green else PokeColors.ink,
                    textAlign = TextAlign.Center,
                    lineHeight = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (vm.driveConnected) PokeColors.green else PokeColors.muted.copy(alpha = 0.5f)),
                )
                Spacer(Modifier.width(3.dp))
                Text(savedClock(st.meta.savedAt), fontSize = 9.5.sp, color = PokeColors.muted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun WalletChip(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
        )
    }
}

/** 브랜드 표식 — 몬스터볼(위 노랑 · 가운데 띠 · 아래 흰색) */
@Composable
fun PokeBallMark(size: Int = 26) {
    Canvas(modifier = Modifier.size(size.dp)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.075f
        /* 아래(흰색) */
        drawCircle(color = Color.White, radius = w / 2 - stroke / 2)
        /* 위(노랑) — 위쪽 반원 */
        drawArc(
            color = PokeColors.yellow,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(w - stroke, h - stroke),
        )
        /* 가운데 띠 */
        drawRect(
            color = PokeColors.ink,
            topLeft = Offset(stroke / 2, h * 0.44f),
            size = Size(w - stroke, h * 0.12f),
        )
        /* 테두리 */
        drawCircle(color = PokeColors.ink, radius = w / 2 - stroke / 2, style = Stroke(width = stroke))
        /* 가운데 단추 */
        drawCircle(color = Color.White, radius = w * 0.16f)
        drawCircle(color = PokeColors.ink, radius = w * 0.16f, style = Stroke(width = stroke * 0.8f))
    }
}

/** 저장 시각 "19:38" — 이상한 값이면 "—" */
internal fun savedClock(iso: String): String {
    val t = runCatching {
        java.time.LocalDateTime.parse(iso.substringBefore('.').ifEmpty { iso })
    }.getOrNull() ?: return "—"
    return "${Util.pad2(t.hour)}:${Util.pad2(t.minute)}"
}
