package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.game.History

/**
 * 활동 기록 화면 — 아이템 획득·사용·되팔기와 포켓몬 획득을 오늘 · 어제 · 그제 … 날짜별로 보여 준다.
 * 부모님 잠금과 상관없이 누구나 열어 볼 수 있다(읽기 전용).
 */
@Composable
fun HistoryScreen(vm: AppViewModel) {
    /* 세이브가 바뀔 때마다 다시 그리도록 revision 을 읽어 둔다 */
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val groups = vm.historyGroups()
    val today = vm.historyToday()
    val total = groups.sumOf { it.entries.size }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        PokeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("📜 활동 기록", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "아이템 획득 · 사용 · 되팔기와 포켓몬 획득을 날짜별로 모았어요.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (total > 0) Pill("최근 ${History.KEEP_DAYS}일 ${total}건")
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendKind("🍬 획득", Color(0xFFFFF6E0), Color(0xFF8A5A08))
                LegendKind("🧪 사용", PokeColors.blueSoft, PokeColors.blue)
                LegendKind("💰 판매", PokeColors.greenSoft, PokeColors.green)
                LegendKind("🐣 포켓몬", Color(0xFFF3EEFF), Color(0xFF6D28D9))
            }
            if (total == 0) {
                Spacer(Modifier.height(10.dp))
                EmptyBox(
                    "아직 기록이 없어요",
                    "상점에서 아이템을 사거나 루틴을 채워 부화하면 여기에 쌓여요.",
                )
            }
        }

        for (g in groups) {
            PokeCard(padding = 14) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        g.label,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (g.date != today) {
                        Text(
                            g.date.substring(5).replace('-', '/'),
                            style = MaterialTheme.typography.labelSmall,
                            color = PokeColors.muted,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    HistCount("${g.entries.size}건")
                }
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (e in g.entries) HistoryRow(e, vm.historySummary(e), vm.historyKindText(e.kind))
                }
            }
        }

        if (total > 0) {
            Text(
                "최근 ${History.KEEP_DAYS}일 기록을 보여 줘요. 최근 ${History.MIN_DAYS}일 기록은 그대로 남고, 그보다 오래된 기록은 자동으로 정리돼요.",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun LegendKind(label: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun HistCount(text: String) {
    Surface(color = Color(0xFFF4EEE2), shape = RoundedCornerShape(999.dp)) {
        Text(
            text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = PokeColors.muted,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
        )
    }
}

/** 한 줄 — 시각 · 아이콘 · 이름/설명 · 종류 배지 */
@Composable
private fun HistoryRow(e: HistoryEntry, summary: String, kindText: String) {
    val (icoBg, icoEdge) = when (e.kind) {
        HistoryEntry.KIND_ITEM_USE -> PokeColors.blueSoft to Color(0xFFCFE0FA)
        HistoryEntry.KIND_ITEM_SELL -> PokeColors.greenSoft to Color(0xFFC9EEDC)
        HistoryEntry.KIND_POKEMON -> Color(0xFFF3EEFF) to Color(0xFFDCCBFF)
        HistoryEntry.KIND_BATTLE -> PokeColors.orangeSoft to Color(0xFFFFD3AE)
        else -> Color(0xFFFFF8EC) to Color(0xFFF3E3C4)
    }
    val (kindBg, kindFg) = when (e.kind) {
        HistoryEntry.KIND_ITEM_USE -> PokeColors.blueSoft to PokeColors.blue
        HistoryEntry.KIND_ITEM_SELL -> PokeColors.greenSoft to Color(0xFF0E7A55)
        HistoryEntry.KIND_POKEMON -> Color(0xFFF3EEFF) to Color(0xFF6D28D9)
        HistoryEntry.KIND_BATTLE -> PokeColors.orangeSoft to Color(0xFFB45309)
        else -> Color(0xFFFFF6E0) to Color(0xFF8A5A08)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            e.time,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = PokeColors.muted,
            modifier = Modifier.width(38.dp),
        )
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(icoBg)
                .border(1.dp, icoEdge, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(e.emoji.ifEmpty { "•" }, fontSize = 13.sp)
        }
        Spacer(Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (e.kind != HistoryEntry.KIND_POKEMON && e.qty > 1) {
                    Spacer(Modifier.width(4.dp))
                    Text("×${e.qty}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep)
                }
                if (e.kind == HistoryEntry.KIND_POKEMON && e.isNew) {
                    Spacer(Modifier.width(4.dp))
                    Surface(color = Color(0xFFF2F7FF), shape = RoundedCornerShape(999.dp)) {
                        Text(
                            "새 등록",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1D4ED8),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Surface(color = kindBg, shape = RoundedCornerShape(999.dp)) {
            Text(
                kindText,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = kindFg,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}
