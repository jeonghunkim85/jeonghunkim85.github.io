package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.DailyLog
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 고정 루틴 편집(추가·수정·토글·삭제)의 상태 전이 테스트.
 *
 * v2.0.7 에서 고정 루틴 수정 창이 열리자마자 앱이 죽던 문제를 고치면서,
 * 편집 결과가 오늘 체크리스트에 어떻게 반영되는지를 여기에 고정해 둔다.
 * 날짜 2026-12-17 은 목요일(요일 번호 4)이다.
 */
class RoutineEditTest {

    private val day = "2026-12-17"

    private fun fresh(): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = day)
        st.meta.activeDate = day
        st.routines = mutableListOf()
        st.dailyLogs = LinkedHashMap()
        Game.ensureTodayLog(st, day)
        return st
    }

    private fun log(st: SaveState): DailyLog = st.dailyLogs.getValue(st.meta.activeDate)

    private fun add(
        st: SaveState,
        title: String = "줄넘기 20회",
        emoji: String = "🏃",
        deadline: String? = null,
        days: List<Int> = (0..6).toList(),
        active: Boolean = true,
        doubleXp: Boolean = false,
    ) = Game.addRoutine(st, title, emoji, deadline, days, active, doubleXp)

    /* ── 추가 ───────────────────────────────────── */

    @Test
    fun `루틴 추가 - 오늘 요일에 들어가면 오늘 체크리스트에 미완료 항목이 생긴다`() {
        val st = fresh()
        val r = add(st, title = "수학 1페이지", emoji = "✏️", deadline = "18:00", days = listOf(4))
        assertEquals(1, st.routines.size)
        assertEquals(1, log(st).items.size)
        val item = log(st).items.first()
        assertEquals(r.id, item.routineId)
        assertEquals("수학 1페이지", item.title)
        assertEquals("✏️", item.emoji)
        assertEquals("18:00", item.deadline)
        assertEquals(LogItem.STATUS_PENDING, item.status)
        assertFalse(item.isAdHoc)
    }

    @Test
    fun `루틴 추가 - 오늘이 아닌 요일만 고르면 오늘 목록은 늘지 않는다`() {
        val st = fresh()
        add(st, days = listOf(0, 6))
        assertEquals(1, st.routines.size)
        assertTrue(log(st).items.isEmpty())
    }

    @Test
    fun `루틴 추가 - 꺼진 루틴은 오늘 목록에 들어가지 않는다`() {
        val st = fresh()
        add(st, active = false)
        assertTrue(log(st).items.isEmpty())
        assertEquals(1, st.routines.size)
    }

    /* ── 수정 ───────────────────────────────────── */

    @Test
    fun `루틴 수정 - 이름 아이콘 마감 2배XP 가 오늘의 미완료 항목에 함께 반영된다`() {
        val st = fresh()
        val r = add(st, title = "샤워하기", emoji = "🚿", deadline = "21:00")

        val edited = Game.updateRoutine(
            st,
            Game.RoutineUpdate(
                id = r.id,
                title = "샤워하고 머리 말리기",
                emoji = "🛁",
                deadline = "21:30",
                setDeadline = true,
                days = listOf(0, 1, 2, 3, 4, 5, 6),
                active = true,
                doubleXp = true,
            ),
        )

        assertNotNull(edited)
        assertEquals("샤워하고 머리 말리기", edited!!.title)
        assertEquals("🛁", edited.emoji)
        assertEquals("21:30", edited.deadline)
        assertTrue(edited.doubleXp)

        val item = log(st).items.single()
        assertEquals("샤워하고 머리 말리기", item.title)
        assertEquals("🛁", item.emoji)
        assertEquals("21:30", item.deadline)
        assertTrue(item.doubleXp)
    }

    @Test
    fun `루틴 수정 - 마감 시각을 비우면 23시 59분으로 되돌아간다`() {
        val st = fresh()
        val r = add(st, deadline = "18:00")
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, deadline = null, setDeadline = true))
        assertNull(st.routines.single().deadline)
        assertNull(log(st).items.single().deadline)
    }

    @Test
    fun `루틴 수정 - 마감 시각을 건드리지 않으면 그대로 둔다`() {
        val st = fresh()
        val r = add(st, deadline = "18:00")
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, title = "이름만 바꾸기"))
        assertEquals("18:00", st.routines.single().deadline)
    }

    @Test
    fun `루틴 수정 - 요일이 0개인 값은 무시되어 요일이 사라지지 않는다`() {
        val st = fresh()
        val r = add(st, days = listOf(4))
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, days = emptyList()))
        assertEquals(listOf(4), st.routines.single().days)
    }

    @Test
    fun `루틴 수정 - 요일은 중복 없이 정렬해서 저장한다`() {
        val st = fresh()
        val r = add(st)
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, days = listOf(5, 1, 5, 3)))
        assertEquals(listOf(1, 3, 5), st.routines.single().days)
    }

    @Test
    fun `루틴 수정 - 오늘 요일을 빼도 이미 만들어진 오늘 항목은 그대로 남는다`() {
        val st = fresh()
        val r = add(st, days = listOf(4))
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, days = listOf(1, 2, 3)))
        assertEquals(listOf(1, 2, 3), st.routines.single().days)
        assertEquals(1, log(st).items.size)
        assertEquals(r.id, log(st).items.single().routineId)
    }

    @Test
    fun `루틴 수정 - 이미 체크한 항목의 완료 기록은 바꾸지 않는다`() {
        val st = fresh()
        val r = add(st, title = "줄넘기 20회", deadline = "21:00")
        val item = log(st).items.single()
        item.status = LogItem.STATUS_DONE
        item.completedAt = "07:05"
        item.xpEarned = 20.0

        Game.updateRoutine(
            st,
            Game.RoutineUpdate(id = r.id, title = "줄넘기 30회", deadline = "22:00", setDeadline = true),
        )

        val after = log(st).items.single()
        assertEquals("줄넘기 20회", after.title)
        assertEquals("21:00", after.deadline)
        assertEquals(LogItem.STATUS_DONE, after.status)
        assertEquals("07:05", after.completedAt)
        assertEquals(20.0, after.xpEarned, 0.0)
    }

    @Test
    fun `루틴 수정 - 빈 이름은 이전 이름을 지우지 않는다`() {
        val st = fresh()
        val r = add(st, title = "영어 1권")
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, title = "   "))
        assertEquals("영어 1권", st.routines.single().title)
    }

    /* ── 켜기/끄기 ─────────────────────────────── */

    @Test
    fun `루틴 끄기 - 오늘 목록의 항목은 남고 루틴만 꺼진다`() {
        val st = fresh()
        val r = add(st, active = true)
        val before = log(st).items.single().id

        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, active = false))

        assertFalse(st.routines.single().active)
        assertEquals(before, log(st).items.single().id)
    }

    @Test
    fun `루틴 끄고 다시 켜기 - 같은 항목이 중복 생기지 않는다`() {
        val st = fresh()
        val r = add(st, active = true)
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, active = false))
        Game.updateRoutine(st, Game.RoutineUpdate(id = r.id, active = true))
        assertEquals(1, log(st).items.size)
    }

    /* ── 삭제 ───────────────────────────────────── */

    @Test
    fun `루틴 삭제 - 미완료 항목만 오늘 목록에서 빼고 완료한 기록은 남긴다`() {
        val st = fresh()
        val a = add(st, title = "양치하기", emoji = "🦷")
        val b = add(st, title = "독서 10분", emoji = "📖")
        log(st).items.first { it.routineId == b.id }.apply {
            status = LogItem.STATUS_DONE
            completedAt = "08:00"
            xpEarned = 20.0
        }

        assertTrue(Game.deleteRoutine(st, a.id))

        assertEquals(1, st.routines.size)
        assertEquals(b.id, st.routines.single().id)
        assertEquals(1, log(st).items.size)
        assertEquals("독서 10분", log(st).items.single().title)
        assertEquals(LogItem.STATUS_DONE, log(st).items.single().status)
    }

    @Test
    fun `루틴 삭제 - 오늘만 할 일은 건드리지 않는다`() {
        val st = fresh()
        val r = add(st, title = "물 마시기")
        Game.addAdHoc(st, "스쿼트 20개", "📌", null, false)
        Game.deleteRoutine(st, r.id)
        assertEquals(1, log(st).items.size)
        assertTrue(log(st).items.single().isAdHoc)
    }

    @Test
    fun `없는 루틴 수정·삭제는 아무것도 바꾸지 않는다`() {
        val st = fresh()
        add(st, title = "그대로")
        val before = st.routines.single().title

        assertNull(Game.updateRoutine(st, Game.RoutineUpdate(id = "rt_없는id", title = "바뀜")))
        assertFalse(Game.deleteRoutine(st, "rt_없는id"))

        assertEquals(1, st.routines.size)
        assertEquals(before, st.routines.single().title)
        assertEquals(1, log(st).items.size)
    }

    /* ── 편집 창의 입력 검증 ─────────────────────── */

    @Test
    fun `편집기 검증 - 마감 시각은 HH MM 형식만 통과한다`() {
        assertTrue(Util.isTimeString("21:30"))
        assertTrue(Util.isTimeString("00:00"))
        assertTrue(Util.isTimeString("23:59"))
        assertFalse(Util.isTimeString("7:30"))
        assertFalse(Util.isTimeString("24:00"))
        assertFalse(Util.isTimeString("2130"))
        assertFalse(Util.isTimeString(""))
        assertFalse(Util.isTimeString(null))
    }

    @Test
    fun `편집기 검증 - 요일 이름은 7개이고 일요일부터 토요일까지다`() {
        assertEquals(listOf("일", "월", "화", "수", "목", "금", "토"), Util.WEEKDAYS)
        assertEquals("매일", Util.daysLabel((0..6).toList()))
        assertEquals("평일", Util.daysLabel(listOf(1, 2, 3, 4, 5)))
        assertEquals("주말", Util.daysLabel(listOf(0, 6)))
        assertEquals("목", Util.daysLabel(listOf(4)))
    }
}
