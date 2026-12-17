package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.ui.WeekStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * '이번 주 달성률' 카드(태블릿 오늘 화면) 값 테스트.
 * 목업처럼 월요일부터 일요일까지 7칸, 오늘 이후는 빈칸, 기록이 있는 날만 평균에 들어간다.
 */
class WeekStatsTest {

    private val today = "2026-12-17" // 목요일

    private fun fresh(activeDate: String = today): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = activeDate)
        st.meta.activeDate = activeDate
        Game.ensureTodayLog(st, activeDate)
        return st
    }

    /** 그 날짜 기록을 만들고 앞에서 `done` 개를 완료로 표시한다 */
    private fun fill(st: SaveState, key: String, done: Int = -1) {
        val log = Game.ensureTodayLog(st, key)
        val n = if (done < 0) log.items.size else done
        for (i in 0 until n) {
            log.items[i].status = LogItem.STATUS_DONE
            log.items[i].completedAt = "07:00"
        }
    }

    @Before
    fun setUp() {
        Game.random = Random(11)
    }

    @Test
    fun `주는 월요일부터 일요일까지 7칸이고 오늘·앞날을 구분한다`() {
        val st = fresh()
        val w = WeekStats.week(st, today)
        assertEquals("2026-12-14", w.start)
        assertEquals("2026-12-20", w.end)
        assertEquals(7, w.days.size)
        assertEquals(listOf("월", "화", "수", "목", "금", "토", "일"), w.days.map { it.weekdayLabel })
        assertEquals(listOf("14", "15", "16", "17", "18", "19", "20"), w.days.map { it.dayOfMonth })
        assertEquals(listOf(false, false, false, true, false, false, false), w.days.map { it.isToday })
        assertEquals(listOf(false, false, false, false, true, true, true), w.days.map { it.isFuture })
    }

    @Test
    fun `기록이 있는 날만 평균에 들어가고 앞날은 빈칸이다`() {
        val st = fresh()
        fill(st, "2026-12-14")            // 100%
        fill(st, "2026-12-15", done = 3)  // 3/5 = 60%
        fill(st, "2026-12-16")            // 100%
        /* 오늘은 기록은 있지만 아직 아무것도 안 함(0%) — 평균에 포함된다 */
        val w = WeekStats.week(st, today)

        assertTrue(w.hasData)
        assertEquals(1.0, w.days[0].ratio, 0.0001)
        assertTrue(w.days[0].achieved)
        assertEquals(0.6, w.days[1].ratio, 0.0001)
        assertFalse(w.days[1].achieved)
        assertTrue(w.days[3].hasData)
        assertEquals(0.0, w.days[3].ratio, 0.0001)
        /* (1.0 + 0.6 + 1.0 + 0) / 4 = 65% */
        assertEquals(65, w.averagePercent)
        /* ⭐ 는 14·16 두 날 */
        assertEquals(2, w.starDays)
        /* 앞날은 기록 없음·빈 막대 */
        for (i in 4..6) {
            assertFalse(w.days[i].hasData)
            assertEquals("—", w.days[i].percentText)
            assertEquals(0.0, w.days[i].barFraction, 0.0001)
        }
        assertTrue(w.caption.contains("12/14 ~ 12/20"))
        assertTrue(w.caption.contains("⭐ 2일"))
        assertTrue(w.caption.contains("평균 65%"))
    }

    @Test
    fun `기록이 하나도 없으면 평균 없음으로 표시한다`() {
        val st = fresh()
        st.dailyLogs.clear()
        val w = WeekStats.week(st, today)
        assertFalse(w.hasData)
        assertEquals(0, w.starDays)
        assertEquals("—", w.averageText)
        assertTrue(w.caption.contains("아직 기록 없음"))
        assertTrue(w.days.all { it.barFraction == 0.0 })
    }

    @Test
    fun `일요일에도 같은 주 월요일부터 보여 준다`() {
        val sunday = "2026-12-20"
        val st = fresh(activeDate = sunday)
        val w = WeekStats.week(st, sunday)
        assertEquals("2026-12-14", w.start)
        assertEquals("2026-12-20", w.end)
        assertTrue(w.days.last().isToday)
        assertFalse(w.days.any { it.isFuture })
    }

    @Test
    fun `월요일에는 그날이 주의 첫 칸이다`() {
        val monday = "2026-12-14"
        val st = fresh(activeDate = monday)
        val w = WeekStats.week(st, monday)
        assertEquals(monday, w.start)
        assertTrue(w.days.first().isToday)
        assertEquals(6, w.days.count { it.isFuture })
    }
}
