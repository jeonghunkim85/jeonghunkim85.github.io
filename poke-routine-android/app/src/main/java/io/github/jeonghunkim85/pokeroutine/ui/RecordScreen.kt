package io.github.jeonghunkim85.pokeroutine.ui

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import java.time.LocalDate

/**
 * 월별 기록 화면 — 달력(날짜별 달성률)과 선택 날짜 상세.
 * 부모님 잠금이 풀려 있으면 지난 날짜의 완료/지각/미완료를 소급 수정할 수 있다.
 */
@Composable
fun RecordScreen(vm: AppViewModel, onUnlock: () -> Unit, wide: Boolean = false) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    if (wide) {
        /* 넓은 태블릿 — 달력과 선택 날짜 상세를 나란히 */
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1.05f)) { CalendarCard(vm) }
            Column(modifier = Modifier.weight(0.95f)) { DetailCard(vm, onUnlock) }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        CalendarCard(vm)
        DetailCard(vm, onUnlock)
    }
}

@Composable
private fun CalendarCard(vm: AppViewModel) {
    val st = vm.state
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            SmallButton("‹", onClick = { vm.shiftMonth(-1) })
            Text(
                "${vm.calYear}년 ${vm.calMonth + 1}월",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            SmallButton("›", onClick = { vm.shiftMonth(1) })
        }
        val y = vm.calYear
        val m = vm.calMonth
        val first = LocalDate.of(y, m + 1, 1)
        val daysInMonth = first.lengthOfMonth()
        val startDow = first.dayOfWeek.value % 7
        var dataDays = 0
        var ratioSum = 0.0
        var stars = 0
        for (d in 1..daysInMonth) {
            val key = "${y}-${Util.pad2(m + 1)}-${Util.pad2(d)}"
            val log = st.dailyLogs[key] ?: continue
            if (log.items.isEmpty()) continue
            val s = Game.summarize(st, log)
            dataDays += 1
            ratioSum += s.ratio
            if (s.achieved) stars += 1
        }
        Text(
            if (dataDays == 0) "이번 달 기록이 없어요" else "이번 달 평균 달성률 ${Math.round((ratioSum / dataDays) * 100)}% · ⭐ ${stars}일",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Util.WEEKDAYS.forEachIndexed { i, w ->
                Text(
                    w,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize = 11.sp,
                    color = when (i) {
                        0 -> Color(0xFFE05252)
                        6 -> PokeColors.blue
                        else -> PokeColors.muted
                    },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        var day = 1
        var dow = 0
        while (day <= daysInMonth) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0..6) {
                    if ((day == 1 && col < startDow) || day > daysInMonth) {
                        Box(modifier = Modifier.weight(1f).height(44.dp))
                    } else {
                        val key = "${y}-${Util.pad2(m + 1)}-${Util.pad2(day)}"
                        val log = st.dailyLogs[key]
                        val has = log != null && log.items.isNotEmpty()
                        val s = if (has) Game.summarize(st, log) else null
                        val ratio = s?.ratio ?: 0.0
                        val bg = when {
                            !has -> Color.Transparent
                            ratio >= 0.999 -> PokeColors.greenSoft
                            ratio >= 0.5 -> PokeColors.yellowSoft
                            ratio > 0 -> Color(0xFFFFF8E8)
                            else -> Color(0xFFF6F4EF)
                        }
                        val isToday = key == st.meta.activeDate
                        val selected = key == vm.selectedDate
                        val future = key > st.meta.activeDate
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .padding(2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .then(if (selected) Modifier.border(2.dp, PokeColors.yellow, RoundedCornerShape(10.dp)) else Modifier)
                                .then(if (isToday && !selected) Modifier.border(1.dp, PokeColors.orange, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable { vm.selectDate(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "$day",
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (future) PokeColors.muted.copy(alpha = 0.45f) else PokeColors.ink,
                                )
                                if (s != null && s.achieved) Text("⭐", fontSize = 9.sp)
                                else if (has) Text("${Math.round(ratio * 100)}%", fontSize = 8.sp, color = PokeColors.muted)
                            }
                        }
                        day += 1
                    }
                }
            }
            dow += 1
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendSwatch("0%", Color(0xFFF6F4EF))
            LegendSwatch("1–49%", Color(0xFFFFF8E8))
            LegendSwatch("50–99%", PokeColors.yellowSoft)
            LegendSwatch("100% ⭐", PokeColors.greenSoft)
        }
    }
}

@Composable
private fun LegendSwatch(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color).border(1.dp, PokeColors.line, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 9.5.sp, color = PokeColors.muted)
    }
}

@Composable
private fun DetailCard(vm: AppViewModel, onUnlock: () -> Unit) {
    val st = vm.state
    val key = vm.selectedDate.ifEmpty { st.meta.activeDate }
    val log = st.dailyLogs[key]
    val isPast = key < st.meta.activeDate
    val editable = isPast && vm.isUnlocked()
    var confirmUncheck by remember { mutableStateOf<LogItem?>(null) }
    var confirmAllUnchecked by remember { mutableStateOf(false) }

    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Util.formatDateShort(key), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            if (log != null && log.items.isNotEmpty()) {
                val s = Game.summarize(st, log)
                Text("${s.done} / ${s.total} 완료", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (log == null || log.items.isEmpty()) {
            EmptyBox("이 날은 기록이 없어요")
            if (isPast) {
                if (editable) {
                    Spacer(Modifier.height(8.dp))
                    RetroPanel(
                        onAll = { vm.retroFill(key) },
                        onClear = null,
                        hint = "여행·아픈 날처럼 체크를 못 한 날을 채울 수 있어요. 그 요일의 고정 루틴으로 기록을 만듭니다.",
                        allLabel = "✅ 이 날 전체 완료로 채우기",
                    )
                } else {
                    LockNotice(onUnlock)
                }
            }
            return@PokeCard
        }

        val s = Game.summarize(st, log)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${s.done} / ${s.total} 완료 · ${Math.round(s.ratio * 100)}%", style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
            Text("${if (s.achieved) "⭐ " else ""}+${Math.round(s.xp)} XP", style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
        }
        Spacer(Modifier.height(8.dp))
        if (isPast) {
            if (editable) {
                RetroPanel(
                    onAll = { vm.retroAll(key, true) },
                    onClear = {
                        if (vm.retroCheckedCount(key) == 0) vm.say("이미 모두 미완료예요") else confirmAllUnchecked = true
                    },
                    hint = "각 항목을 ⬜ 미완료 · ✅ 완료 · ⏰ 지각으로 바꾸면 달성률·연속 달성일·XP가 바로 다시 계산돼요.",
                    allLabel = "✅ 전체 완료",
                    clearLabel = "⬜ 전체 미완료",
                )
                Spacer(Modifier.height(8.dp))
            } else {
                LockNotice(onUnlock)
                Spacer(Modifier.height(8.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (it in log.items) {
                DetailRow(
                    item = it,
                    editable = editable,
                    onSet = { status ->
                        if (status == LogItem.STATUS_PENDING && it.isChecked) confirmUncheck = it
                        else vm.retroSet(key, it.id, status)
                    },
                )
            }
        }
    }

    confirmUncheck?.let { target ->
        ConfirmDialog(
            title = "완료 취소",
            message = "‘${target.title}’ 완료를 취소할까요?\n달성률과 연속 달성일이 다시 계산돼요.",
            confirmText = "해제",
            danger = true,
            onConfirm = { vm.retroSet(key, target.id, LogItem.STATUS_PENDING) },
            onDismiss = { confirmUncheck = null },
        )
    }
    if (confirmAllUnchecked) {
        ConfirmDialog(
            title = "전체 미완료로 되돌리기",
            message = "이 날 완료 기록 ${vm.retroCheckedCount(key)}개를 모두 미완료로 되돌릴까요?\n달성률과 연속 달성일이 다시 계산돼요.",
            confirmText = "되돌리기",
            danger = true,
            onConfirm = { vm.retroAll(key, false) },
            onDismiss = { confirmAllUnchecked = false },
        )
    }
}

@Composable
private fun RetroPanel(
    onAll: () -> Unit,
    onClear: (() -> Unit)?,
    hint: String,
    allLabel: String,
    clearLabel: String = "⬜ 전체 미완료",
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PokeColors.blueSoft.copy(alpha = 0.5f))
            .padding(12.dp),
    ) {
        Text("🛠 과거 기록 소급 적용", style = MaterialTheme.typography.titleSmall, color = PokeColors.blue)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(allLabel, onClick = onAll)
            if (onClear != null) SmallButton(clearLabel, onClick = onClear)
        }
    }
}

@Composable
private fun LockNotice(onUnlock: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF8F6F1))
            .padding(12.dp),
    ) {
        Text("🔒 부모님 잠금 해제 시 소급 수정 가능", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text("과거 기록은 부모님만 고칠 수 있어요. 아이는 오늘 체크리스트를 자유롭게 체크할 수 있습니다.", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        SmallButton("🔓 부모님 잠금 해제", onClick = onUnlock, primary = true)
    }
}

@Composable
private fun DetailRow(item: LogItem, editable: Boolean, onSet: (String) -> Unit) {
    val icon = when (item.status) {
        LogItem.STATUS_DONE -> "✅"
        LogItem.STATUS_LATE -> "⏰"
        LogItem.STATUS_MISSED -> "❌"
        else -> "⬜"
    }
    val time = when {
        item.retro && item.status in listOf(LogItem.STATUS_DONE, LogItem.STATUS_LATE) -> "소급 입력"
        item.completedAt != null -> "${item.completedAt} 완료"
        item.status == LogItem.STATUS_MISSED -> "미완료"
        else -> "마감 ${item.deadline ?: "23:59"}"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, fontSize = 14.sp)
        Spacer(Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "${item.emoji} ${item.title}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (item.status == LogItem.STATUS_MISSED) PokeColors.muted else PokeColors.ink,
            )
            Text(time, style = MaterialTheme.typography.labelSmall)
        }
        if (editable) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                RetroButton("⬜", item.status == LogItem.STATUS_PENDING || item.status == LogItem.STATUS_MISSED) { onSet(LogItem.STATUS_PENDING) }
                RetroButton("✅", item.status == LogItem.STATUS_DONE) { onSet(LogItem.STATUS_DONE) }
                RetroButton("⏰", item.status == LogItem.STATUS_LATE) { onSet(LogItem.STATUS_LATE) }
            }
        }
    }
}

@Composable
private fun RetroButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) PokeColors.yellow else Color.White)
            .border(1.dp, if (selected) PokeColors.yellow else PokeColors.line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp)
    }
}
