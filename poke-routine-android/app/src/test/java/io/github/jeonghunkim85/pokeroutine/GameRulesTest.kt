package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * 게임 규칙 단위 테스트 — 웹앱 poke-routine/test/logic.test.mjs 와 같은 기대값을 쓴다.
 * (XP 계산 · 지각 70% · 2배 XP · 하루 상한 없음 · 100% 보너스 · 가방 되팔기 · 도감 단계 등록 · 소급)
 */
class GameRulesTest {

    private val day = "2026-12-13"

    private fun fresh(activeDate: String = day): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = activeDate)
        st.meta.activeDate = activeDate
        Game.ensureTodayLog(st, activeDate)
        return st
    }

    private fun withLine(st: SaveState, base: Int = 158, ids: List<Int> = listOf(158, 159, 160), names: List<String> = listOf("리아코", "엘리게이", "장크로다일")) {
        st.pokemon.current = Game.newEgg(st, xpBaseDate = st.meta.activeDate, xpBaseDayValue = 0.0)
        Game.applyEggSpecies(st.pokemon.current, Game.Line(base, ids, names, false))
    }

    private fun markDone(st: SaveState, idx: Int) {
        val log = st.dailyLogs[st.meta.activeDate]!!
        log.items[idx].status = LogItem.STATUS_DONE
        log.items[idx].completedAt = "07:00"
    }

    @Before
    fun setUp() {
        Game.random = Random(42)
    }

    @Test
    fun `기본 상태 - 데일리 루틴 5개와 마감 시각, 초기 PIN 0000`() {
        val st = SaveCodec.createDefaultState(today = day)
        assertEquals(5, st.routines.size)
        assertEquals(
            listOf("아침에 일찍 일어나기", "수학 1 페이지", "영어(라즈) 1권", "줄넘기 20회", "샤워하기"),
            st.routines.map { it.title },
        )
        assertEquals("07:50", st.routines[0].deadline)
        assertEquals(null, st.routines[1].deadline)
        assertEquals("21:30", st.routines[4].deadline)
        assertEquals("0000", st.security.pin)
        assertFalse(st.sync.enabled)
        assertTrue(st.routines.all { it.days.size == 7 })
    }

    @Test
    fun `오늘 로그 - 루틴 5개 항목과 마감 시각`() {
        val st = fresh()
        val log = st.dailyLogs[day]!!
        assertEquals(5, log.items.size)
        assertEquals("07:50", log.items[0].deadline)
        assertEquals(null, log.items[1].deadline)
    }

    @Test
    fun `XP 계산 - 항목당 XP는 예산 나누기 목표, 지각은 70퍼센트`() {
        val st = fresh()
        val base = Game.dayStats(st, day)
        assertEquals(100.0, base.budget, 0.001)
        assertEquals(5, base.goal)
        assertEquals(20.0, base.per, 0.001)
        assertEquals(20.0, st.dailyLogs[day]!!.items[0].xpMax, 0.001)

        markDone(st, 0)
        var s = Game.dayStats(st, day)
        assertEquals(20.0, s.xpEarned, 0.001)
        assertEquals(20, s.percent)
        assertFalse(s.goalAchieved)

        st.dailyLogs[day]!!.items[0].status = LogItem.STATUS_LATE
        s = Game.dayStats(st, day)
        assertEquals(14.0, s.xpEarned, 0.001)
        assertEquals(14.0, st.dailyLogs[day]!!.items[0].xpEarned, 0.001)
        assertEquals(1, s.late)
        assertEquals(0, s.done)
    }

    @Test
    fun `2배 XP - 체크도 지각도 두 배 기준`() {
        val st = fresh()
        val routine = st.routines.first { it.title == "샤워하기" }
        Game.updateRoutine(st, Game.RoutineUpdate(id = routine.id, doubleXp = true))
        val shower = st.dailyLogs[day]!!.items.first { it.routineId == routine.id }
        assertTrue(shower.doubleXp)
        Game.dayStats(st, day)
        assertEquals(40.0, shower.xpMax, 0.001)

        shower.status = LogItem.STATUS_DONE
        var s = Game.dayStats(st, day)
        assertEquals(40.0, shower.xpEarned, 0.001)
        assertEquals(40.0, s.xpEarned, 0.001)
        assertFalse(s.goalAchieved)

        shower.status = LogItem.STATUS_LATE
        Game.dayStats(st, day)
        assertEquals(28.0, shower.xpEarned, 0.001)

        shower.status = LogItem.STATUS_DONE
        Game.dayStats(st, day)
        val coins = Shop.reconcileCoins(st)
        assertEquals(40, coins.gained)
        assertEquals(40, st.coins)
    }

    @Test
    fun `하루 XP 상한 없음 - 목표를 넘겨 완료하면 154 XP 전부 적립`() {
        val st = fresh()
        st.settings.dailyGoalCount = 5
        for (t in listOf("받아쓰기", "독서록", "줄넘기 100회")) Game.addAdHoc(st, t, "📌", null, false)
        val log = st.dailyLogs[day]!!
        assertEquals(8, log.items.size)
        for (i in 0 until 8) markDone(st, i)
        log.items[0].status = LogItem.STATUS_LATE

        val s = Game.dayStats(st, day)
        assertEquals(20.0, s.per, 0.001)
        assertEquals(154.0, s.xpEarned, 0.001)
        assertEquals(54.0, s.xpOver, 0.001)
        assertEquals(100, s.percent)
        assertEquals(154, s.percentActual)
        assertTrue(s.goalAchieved)
        assertEquals(154.0, Game.summarize(st, log).xp, 0.001)

        val coins = Shop.reconcileCoins(st)
        assertEquals(154, coins.gained)
        assertEquals(30, coins.bonus)
        assertEquals(184, st.coins)
        assertEquals(0, Shop.reconcileCoins(st).gained)
    }

    @Test
    fun `하루 목표 달성 - 플러스 30 코인과 이상한 사탕 1개, 하루 한 번`() {
        val st = fresh()
        for (i in 0 until 5) markDone(st, i)
        val res = Shop.reconcileCoins(st)
        assertEquals(100, res.gained)
        assertEquals(30, res.bonus)
        assertEquals(1, res.candy)
        assertEquals(130, st.coins)
        assertEquals(1, Shop.bagCount(st, "candy"))
        val again = Shop.reconcileCoins(st)
        assertEquals(0, again.gained)
        assertEquals(0, again.bonus)
        assertEquals(130, st.coins)
    }

    @Test
    fun `지각이 있어도 목표 개수를 채우면 보너스를 받는다`() {
        val st = fresh()
        val log = st.dailyLogs[day]!!
        log.items[0].status = LogItem.STATUS_LATE
        log.items[0].completedAt = "08:40"
        for (i in 1 until 5) markDone(st, i)
        val res = Shop.reconcileCoins(st)
        assertEquals(94, res.gained)
        assertEquals(30, res.bonus)
        assertEquals(1, res.candy)
        assertEquals(124, st.coins)
        assertTrue(Game.dayStats(st, day).goalAchieved)
    }

    @Test
    fun `코인 - 해제 후 재체크로 무한 파밍되지 않는다`() {
        val st = fresh()
        markDone(st, 0)
        assertEquals(20, Shop.reconcileCoins(st).gained)
        assertEquals(20, st.coins)
        assertEquals(0, Shop.reconcileCoins(st).gained)

        st.dailyLogs[day]!!.items[0].status = LogItem.STATUS_PENDING
        Shop.reconcileCoins(st)
        markDone(st, 0)
        assertEquals(0, Shop.reconcileCoins(st).gained)
        assertEquals(20, st.coins)
    }

    @Test
    fun `상점 - 구매와 코인 부족, 보유 중 부적 재구매 차단`() {
        val st = fresh()
        st.coins = 500
        val a = Shop.buyItem(st, "candy", 2)
        assertTrue(a.ok)
        assertEquals(120, a.cost)
        assertEquals(380, st.coins)
        assertEquals(2, Shop.bagCount(st, "candy"))

        assertTrue(Shop.buyItem(st, "eggRare", 1).ok)
        assertEquals(80, st.coins)
        val poor = Shop.buyItem(st, "charm", 1)
        assertFalse(poor.ok)
        assertEquals("coins", poor.reason)
        assertEquals(80, st.coins)

        st.coins = 400
        assertTrue(Shop.buyItem(st, "charm", 1).ok)
        assertTrue(st.shinyCharm)
        assertEquals(0, st.coins)
        assertEquals("owned", Shop.buyItem(st, "charm", 1).reason)
        assertEquals("coins", Shop.buyItem(st, "mint", 3).reason)
    }

    @Test
    fun `가방 되팔기 - 구매가 100퍼센트 환불`() {
        val st = fresh()
        st.coins = 0
        Shop.addBagItem(st, "candy", 2)
        val res = Shop.sellItem(st, "candy")
        assertTrue(res.ok)
        assertEquals(60, res.refund)
        assertEquals(60, st.coins)
        assertEquals(1, Shop.bagCount(st, "candy"))

        assertEquals(60, Shop.sellItem(st, "candy").refund)
        assertEquals(0, Shop.bagCount(st, "candy"))
        assertEquals(120, st.coins)

        val empty = Shop.sellItem(st, "candy")
        assertFalse(empty.ok)
        assertEquals("empty", empty.reason)
        assertEquals(120, st.coins)

        Shop.addBagItem(st, "eggGreat", 1)
        assertEquals(150, Shop.sellItem(st, "eggGreat").refund)
        assertEquals(270, st.coins)

        assertFalse(Shop.sellItem(st, "charm").ok)
        st.shinyCharm = true
        val charm = Shop.sellItem(st, "charm")
        assertTrue(charm.ok)
        assertEquals(400, charm.refund)
        assertFalse(st.shinyCharm)
        assertEquals(670, st.coins)
    }

    @Test
    fun `가방 사용 - 사탕 25 XP 로 부화, 민트는 부화 후에만, 알은 새 알로 교체`() {
        val st = fresh()
        withLine(st)
        Shop.addBagItem(st, "candy", 2)
        val res = Shop.useCandy(st)
        assertEquals(25.0, res.granted, 0.001)
        assertEquals(1, Shop.bagCount(st, "candy"))
        assertEquals(25.0, Game.liveXp(st.pokemon.current, day, Game.dayStats(st, day).xpEarned), 0.001)
        assertTrue(Game.reconcileProgression(st).isEmpty())

        assertEquals(25.0, Shop.useCandy(st).granted, 0.001)
        val ev = Game.reconcileProgression(st)
        assertEquals(listOf("hatch"), ev.map { it.type })
        assertEquals(1, st.pokemon.pokedex.size)
        assertEquals(50.0, st.pokemon.current!!.xp, 0.001)
        assertEquals("empty", Shop.useCandy(st).reason)

        val st2 = fresh()
        withLine(st2)
        Shop.addBagItem(st2, "mint", 2)
        val eggUse = Shop.useMint(st2)
        assertFalse(eggUse.ok)
        assertEquals("egg", eggUse.reason)
        assertEquals(2, Shop.bagCount(st2, "mint"))
        Game.grantXp(st2, 30.0)
        Game.reconcileProgression(st2)
        val before = st2.pokemon.current!!.nature
        val mint = Shop.useMint(st2)
        assertTrue(mint.ok)
        assertTrue(before != mint.to)
        assertEquals(mint.to, st2.pokemon.current!!.nature)
        assertEquals(1, Shop.bagCount(st2, "mint"))

        val prevName = st2.pokemon.current!!.name
        Shop.addBagItem(st2, "eggGreat", 1)
        val eggRes = Shop.useEgg(st2, "eggGreat")
        assertTrue(eggRes.ok)
        assertEquals("great", eggRes.tier)
        assertEquals(prevName, eggRes.prevName)
        assertEquals(CurrentPokemon.STAGE_EGG, st2.pokemon.current!!.stage)
        assertEquals(null, st2.pokemon.current!!.speciesId)
        assertEquals("great", st2.pokemon.current!!.eggTier)
        assertEquals(0, Shop.bagCount(st2, "eggGreat"))
        assertEquals(1, st2.pokemon.pokedex.size)
    }

    @Test
    fun `도감 - 부화 30퍼센트와 진화 60퍼센트 85퍼센트에서 단계별 등록`() {
        val st = fresh()
        withLine(st)
        markDone(st, 0)
        markDone(st, 1)
        val ev1 = Game.reconcileProgression(st)
        assertEquals(listOf("hatch"), ev1.map { it.type })
        assertEquals(listOf(158), st.pokemon.pokedex.map { it.speciesId })
        assertEquals(1, st.pokemon.pokedex[0].stage)

        markDone(st, 2)
        Game.reconcileProgression(st)
        assertEquals(listOf(158, 159), st.pokemon.pokedex.map { it.speciesId })

        markDone(st, 3)
        markDone(st, 4)
        val ev3 = Game.reconcileProgression(st)
        assertTrue(ev3.any { it.type == "evolve" && it.stageIndex == 3 })
        assertEquals(listOf(158, 159, 160), st.pokemon.pokedex.map { it.speciesId })
        assertEquals(listOf("리아코", "엘리게이", "장크로다일"), st.pokemon.pokedex.map { it.name })
        assertEquals(listOf(1, 2, 3), st.pokemon.pokedex.map { it.stage })
        assertEquals(3, st.pokemon.pokedex.size)
        assertTrue(st.pokemon.pokedex.all { it.count == 1 })
        assertEquals(day, st.pokemon.pokedex[2].graduatedAt)
        assertEquals(null, st.pokemon.pokedex[0].graduatedAt)
        assertEquals(CurrentPokemon.STAGE_EGG, st.pokemon.current!!.stage)
    }

    @Test
    fun `진화 연출 카드에는 진화한 단계의 도감 번호가 찍힌다`() {
        val st = fresh()
        withLine(st)
        markDone(st, 0)
        markDone(st, 1)
        Game.reconcileProgression(st)
        markDone(st, 2)
        val ev = Game.reconcileProgression(st).first { it.type == "evolve" }
        assertEquals(159, ev.pokemon.dexNo)
        assertEquals("엘리게이", ev.pokemon.name)
    }

    @Test
    fun `기존 세이브 보정 - 최종형만 있던 도감에 앞단계가 채워진다(멱등)`() {
        val raw = SaveCodec.parse(
            """{"version":1,"routines":[],"dailyLogs":{},"meta":{"activeDate":"2026-12-13"},
               "pokemon":{"current":null,"pokedex":[{"key":"158","speciesId":158,"dexNo":158,"name":"장크로다일",
               "finalId":160,"isShiny":false,"hatchedAt":"2026-12-10","graduatedAt":"2026-12-12",
               "lastGraduatedAt":"2026-12-12","chainIds":[158,159,160],"names":["리아코","엘리게이","장크로다일"],"count":1}]}}""",
        )
        val st = SaveCodec.normalizeState(raw, today = "2026-12-13")
        val added = Game.migrateDexStages(st)
        assertEquals(2, added)
        assertEquals(listOf(158, 159, 160), st.pokemon.pokedex.map { it.speciesId }.sorted())
        val final = st.pokemon.pokedex.first { it.speciesId == 160 }
        assertEquals("장크로다일", final.name)
        assertEquals("2026-12-12", final.graduatedAt)
        val base = st.pokemon.pokedex.first { it.speciesId == 158 }
        assertEquals("리아코", base.name)
        assertEquals(1, base.stage)
        assertEquals("migrate", base.source)
        assertEquals(0, Game.migrateDexStages(st))
        assertEquals(3, st.pokemon.pokedex.size)
    }

    @Test
    fun `과거 소급 - 전체 완료로 100 XP 지급 후 부화 진화 졸업까지(중복 지급 없음)`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-13")
        st.meta.activeDate = "2026-12-13"
        Game.ensureTodayLog(st, st.meta.activeDate)
        withLine(st, 4, listOf(4, 5, 6), listOf("파이리", "리자드", "리자몽"))
        val past = "2026-12-10"
        Game.setRetroAll(st, past, true)
        Game.refreshRetroLog(st, past)
        val gained = Game.summarize(st, st.dailyLogs[past]).xp
        assertEquals(100.0, gained, 0.001)
        assertEquals(100.0, Game.creditRetroXp(st, past, gained), 0.001)
        val types = Game.reconcileProgression(st).map { it.type }
        assertTrue(types.contains("hatch"))
        assertTrue(types.contains("evolve"))
        assertTrue(types.contains("graduate"))
        assertEquals(3, st.pokemon.pokedex.size)

        assertEquals(0.0, Game.creditRetroXp(st, past, Game.summarize(st, st.dailyLogs[past]).xp), 0.001)
        Game.setRetroAll(st, past, false)
        Game.refreshRetroLog(st, past)
        Game.setRetroAll(st, past, true)
        Game.refreshRetroLog(st, past)
        assertEquals(0.0, Game.creditRetroXp(st, past, Game.summarize(st, st.dailyLogs[past]).xp), 0.001)
    }

    @Test
    fun `과거 소급 - 지각은 70퍼센트, 미완료는 0`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-13")
        st.meta.activeDate = "2026-12-13"
        val past = "2026-12-11"
        Game.setRetroAll(st, past, true)
        val log = st.dailyLogs[past]!!
        Game.setRetroStatus(st, past, log.items[0].id, LogItem.STATUS_LATE)
        Game.setRetroStatus(st, past, log.items[1].id, LogItem.STATUS_PENDING)
        Game.refreshRetroLog(st, past)
        val s = Game.summarize(st, log)
        assertEquals(4, s.done)
        assertEquals(20 * 3 + 20 * 0.7, s.xp, 0.001)
    }

    @Test
    fun `연속 달성일 - 소급으로 채운 날도 이어서 계산`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-13")
        st.meta.activeDate = "2026-12-13"
        for (d in listOf("2026-12-11", "2026-12-12")) {
            Game.setRetroAll(st, d, true)
            Game.refreshRetroLog(st, d)
        }
        Game.ensureTodayLog(st, "2026-12-13")
        assertEquals(2, Game.streak(st))
    }

    @Test
    fun `자정 넘김 - 상한을 넘긴 새 알의 남은 XP 가 다음 날로 이어진다`() {
        val st = fresh()
        st.settings.dailyGoalCount = 5
        withLine(st)
        for (t in listOf("받아쓰기", "독서록", "줄넘기 100회")) Game.addAdHoc(st, t, "📌", null, false)
        val log = st.dailyLogs[day]!!
        for (i in 0 until 8) markDone(st, i)
        log.items[0].status = LogItem.STATUS_LATE
        val events = Game.reconcileProgression(st)
        assertTrue(events.any { it.type == "graduate" })
        assertEquals(54.0, st.pokemon.current!!.xp, 0.001)
        Game.normalizePokemonForNewDay(st, day, "2026-12-14")
        assertEquals(54.0, st.pokemon.current!!.xpBase, 0.001)
        st.meta.activeDate = "2026-12-14"
        Game.ensureTodayLog(st, "2026-12-14")
        assertEquals(54.0, Game.liveXp(st.pokemon.current, "2026-12-14", Game.dayStats(st, "2026-12-14").xpEarned), 0.001)
    }

    @Test
    fun `날짜 전환 - 지난 날짜는 확정되고 이월 항목만 오늘로 넘어온다`() {
        val st = fresh("2026-12-13")
        Game.addAdHoc(st, "독서록", "📌", null, carryOver = true)
        Game.addAdHoc(st, "일회성 숙제", "📌", null, carryOver = false)
        val prevLog = st.dailyLogs["2026-12-13"]!!
        prevLog.items.first { it.title == "독서록" }.status = LogItem.STATUS_PENDING
        markDone(st, 0)

        /* AppViewModel.rollover() 와 같은 순서 — 이월 항목은 확정 전에 골라 둔다 */
        val carried = prevLog.items.filter { it.isAdHoc && it.carryOver && it.status == LogItem.STATUS_PENDING }
        Game.reconcileProgression(st)
        Shop.reconcileCoins(st)
        for (key in st.dailyLogs.keys.sorted()) if (key < "2026-12-14") Game.finalizeLog(st, key)
        Game.normalizePokemonForNewDay(st, "2026-12-13", "2026-12-14")
        st.meta.activeDate = "2026-12-14"
        Game.ensureTodayLog(st, "2026-12-14", carried)

        assertTrue(prevLog.confirmed)
        assertEquals(LogItem.STATUS_MISSED, prevLog.items.first { it.title == "일회성 숙제" }.status)
        val todayLog = st.dailyLogs["2026-12-14"]!!
        assertEquals(5, todayLog.items.count { !it.isAdHoc })
        assertEquals(1, todayLog.items.count { it.isAdHoc })
        assertTrue(todayLog.items.first { it.isAdHoc }.carryOver)
        assertEquals("독서록", todayLog.items.first { it.isAdHoc }.title)
    }

    @Test
    fun `위젯 - 알 단계는 이름 단계 진행률이 화면과 같은 기준`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-14")
        st.meta.activeDate = "2026-12-14"
        Game.ensureTodayLog(st, st.meta.activeDate)
        withLine(st, 4, listOf(4, 5, 6), listOf("파이리", "리자드", "리자몽"))
        st.coins = 120
        st.dailyLogs["2026-12-14"]!!.items[0].status = LogItem.STATUS_DONE
        val snap = Game.widgetSnapshot(st)
        assertEquals("신비한 알", snap.pokemonName)
        assertEquals("알", snap.stageLabel)
        assertTrue(snap.isEgg)
        assertEquals(0, snap.spriteId)
        assertEquals(20, snap.xp)
        assertEquals(20, snap.progressPct)
        assertEquals(5, snap.todayTotal)
        assertEquals(120, snap.coins)
        assertEquals(100, snap.xpTarget)
        assertEquals("2026-12-14", snap.date)
    }

    @Test
    fun `위젯 - 부화 진화 단계에서 이름과 스프라이트가 단계에 맞게`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-14")
        st.meta.activeDate = "2026-12-14"
        Game.ensureTodayLog(st, st.meta.activeDate)
        withLine(st, 4, listOf(4, 5, 6), listOf("파이리", "리자드", "리자몽"))
        val p = st.pokemon.current!!
        p.xp = 40.0; p.xpBase = 40.0; p.xpBaseDate = "2026-12-14"; p.xpBaseDayValue = 0.0
        var snap = Game.widgetSnapshot(st)
        assertEquals("부화", snap.stageLabel)
        assertEquals("파이리", snap.pokemonName)
        assertEquals(4, snap.spriteId)
        assertEquals(40, snap.progressPct)
        p.xp = 90.0; p.xpBase = 90.0
        snap = Game.widgetSnapshot(st)
        assertEquals("2진화", snap.stageLabel)
        assertEquals("리자몽", snap.pokemonName)
        assertEquals(6, snap.spriteId)
        assertEquals(90, snap.progressPct)
    }

    @Test
    fun `기본 체크리스트 적용 - 루틴 5개로 교체하고 오늘만 할 일은 유지`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        st.routines = mutableListOf(io.github.jeonghunkim85.pokeroutine.data.Routine().apply {
            id = "old"; title = "옛 루틴"; deadline = "09:00"; createdAt = "2026-12-01T00:00:00.000Z"
        })
        Game.ensureTodayLog(st, day)
        Game.addAdHoc(st, "오늘만 숙제", "📌", null, false)
        val n = Game.applyDefaultRoutines(st)
        assertEquals(5, n)
        val log = st.dailyLogs[day]!!
        assertEquals(5, log.items.count { !it.isAdHoc })
        assertEquals(1, log.items.count { it.isAdHoc })
        assertTrue(st.routines.all { it.days.size == 7 })
    }

    @Test
    fun `세이브 내보내기에는 PIN과 동기화 설정이 담기지 않는다`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.security.pin = "2580"
        st.sync.enabled = true
        val payload = SaveCodec.buildExport(st, exportedAt = "2026-12-13T00:00:00.000Z")
        assertFalse(payload.containsKey("security"))
        assertFalse(payload.containsKey("sync"))
        assertFalse(payload.toString().contains("2580"))
        assertNotNull(payload["routines"])
    }

    @Test
    fun `세이브 정규화 - 깨진 PIN은 0000, 올바른 4자리는 유지`() {
        val a = SaveCodec.normalizeState(SaveCodec.parse("""{"version":1,"security":{"pin":"12"}}"""), today = day)
        assertEquals("0000", a.security.pin)
        val b = SaveCodec.normalizeState(SaveCodec.parse("""{"version":1,"security":{"pin":"4321"}}"""), today = day)
        assertEquals("4321", b.security.pin)
        assertTrue(b.security.pinChanged)
    }
}
