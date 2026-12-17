package io.github.jeonghunkim85.pokeroutine.ui

import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * '이번 주 달성률' 미니 카드의 값 — 목업(시안 A)의 weekrow 와 같은 모양을 계산한다.
 * 월요일로 시작하는 7일(월~일)이고, 오늘 이후는 빈 칸, 기록이 있는 날만 평균에 들어간다.
 */
data class WeekDayStat(
    val date: String,
    val weekdayLabel: String,
    val dayOfMonth: String,
    val hasData: Boolean,
    val ratio: Double,
    val achieved: Boolean,
    val isToday: Boolean,
    val isFuture: Boolean,
) {
    /** 막대 높이 비율(0~1) — 기록 없는 날·앞날은 0 */
    val barFraction: Double get() = if (!hasData || isFuture) 0.0 else ratio.coerceIn(0.0, 1.0)

    /** 칸 위에 보이는 퍼센트 — 기록 없으면 "—" */
    val percentText: String get() = if (!hasData || isFuture) "—" else "${Math.round(ratio * 100)}%"
}

data class WeekSummary(
    val start: String,
    val end: String,
    val days: List<WeekDayStat>,
    val starDays: Int,
    val averagePercent: Int,
    val averageText: String,
    val hasData: Boolean,
) {
    /** "12/14 ~ 12/20 · ⭐ 4일 · 평균 78%" */
    val caption: String
        get() = "${short(start)} ~ ${short(end)} · ⭐ ${starDays}일 · " + if (hasData) "평균 ${averagePercent}%" else "아직 기록 없음"

    private fun short(key: String): String {
        val parts = key.split("-")
        if (parts.size != 3) return key
        return "${parts[1].trimStart('0').ifEmpty { "0" }}/${parts[2].trimStart('0').ifEmpty { "0" }}"
    }
}

object WeekStats {

    /** `todayKey` 가 속한 주(월~일)의 달성률. 상태를 바꾸지 않는다. */
    fun week(state: SaveState, todayKey: String): WeekSummary {
        val today = Util.parseDateKey(todayKey) ?: LocalDate.now()
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val days = (0L..6L).map { offset ->
            val d = monday.plusDays(offset)
            val key = Util.dateKey(d)
            val log = state.dailyLogs[key]
            val hasItems = log != null && log.items.isNotEmpty()
            val sum = if (hasItems) Game.summarize(state, log) else null
            WeekDayStat(
                date = key,
                weekdayLabel = Util.WEEKDAYS[d.dayOfWeek.value % 7],
                dayOfMonth = d.dayOfMonth.toString(),
                hasData = hasItems,
                ratio = sum?.ratio ?: 0.0,
                achieved = sum?.achieved == true,
                isToday = key == todayKey,
                isFuture = key > todayKey,
            )
        }
        val counted = days.filter { it.hasData && !it.isFuture }
        val avg = if (counted.isEmpty()) 0.0 else counted.sumOf { it.ratio } / counted.size
        val stars = days.count { it.achieved }
        return WeekSummary(
            start = days.first().date,
            end = days.last().date,
            days = days,
            starDays = stars,
            averagePercent = Math.round(avg * 100).toInt(),
            averageText = if (counted.isEmpty()) "—" else "${Math.round(avg * 100)}%",
            hasData = counted.isNotEmpty(),
        )
    }
}
