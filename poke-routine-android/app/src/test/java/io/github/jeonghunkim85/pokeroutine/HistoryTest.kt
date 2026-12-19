package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.History
import io.github.jeonghunkim85.pokeroutine.game.Shop
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/**
 * 활동 기록 단위 테스트 — 웹앱 poke-routine/test/history.test.mjs 와 같은 기대값을 쓴다.
 * (아이템 획득·사용·되팔기 · 포켓몬 부화·진화·졸업 · 최근 3일 보존 · 날짜 묶음 · 세이브 호환)
 */
class HistoryTest {

    private val day = "2026-12-17"

    private fun fresh(activeDate: String = day): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = activeDate)
        st.meta.activeDate = activeDate
        History.clock = { LocalDate.parse(activeDate).atTime(19, 2) }
        Game.ensureTodayLog(st, activeDate)
        return st
    }

    private fun withLine(st: SaveState) {
        st.pokemon.current = Game.newEgg(st, xpBaseDate = st.meta.activeDate, xpBaseDayValue = 0.0)
        Game.applyEggSpecies(
            st.pokemon.current,
            Game.Line(158, listOf(158, 159, 160), listOf("리아코", "엘리게이", "장크로다일"), false),
        )
    }

    private fun markDone(st: SaveState, count: Int) {
        val log = st.dailyLogs[st.meta.activeDate]!!
        for (i in 0 until minOf(count, log.items.size)) {
            log.items[i].status = LogItem.STATUS_DONE
            log.items[i].completedAt = "07:00"
        }
    }

    @Before
    fun setUp() {
        Game.random = Random(42)
        Game.clock = { java.time.LocalTime.of(19, 2) }
        History.random = Random(42)
        History.clock = { LocalDate.parse(day).atTime(19, 2) }
    }

    @Test
    fun `기본 세이브 - 기록은 빈 목록`() {
        val st = SaveCodec.createDefaultState(today = day)
        assertTrue(st.history.isEmpty())
        val back = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = day)
        assertTrue(back.history.isEmpty())
    }

    @Test
    fun `기록 필드가 없던 예전 세이브도 빈 목록으로 열린다`() {
        val old = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":1,"routines":[],"dailyLogs":{},"coins":10,"pokemon":{"current":null,"pokedex":[]},"meta":{"activeDate":"$day"}}"""),
            today = day,
        )
        assertTrue(old.history.isEmpty())
        assertEquals(10, old.coins)
    }

    @Test
    fun `기록은 내보내기와 정규화를 거쳐도 필드가 그대로 남는다`() {
        val st = fresh()
        st.coins = 500
        Shop.buyItem(st, "candy", 2)
        val e = st.history[0]
        assertEquals(HistoryEntry.KIND_ITEM_GET, e.kind)
        assertEquals("이상한 사탕", e.name)
        assertEquals(2, e.qty)
        assertEquals(-120, e.coins)
        assertEquals("candy", e.itemId)
        assertEquals(day, e.date)
        assertEquals("19:02", e.time)
        assertTrue(e.at.endsWith("Z"))

        val payload = SaveCodec.buildExport(st)
        val arr = payload["history"] as JsonArray
        assertEquals(1, arr.size)
        val keys = (arr[0] as JsonObject).keys
        assertEquals(
            listOf("id", "at", "date", "time", "kind", "name", "emoji", "qty", "coins", "xp",
                "itemId", "speciesId", "stage", "isNew", "isShiny", "source", "note", "pending", "pokemonId").sorted(),
            keys.sorted(),
        )

        val back = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = day)
        assertEquals(1, back.history.size)
        assertEquals("이상한 사탕", back.history[0].name)
        assertEquals(-120, back.history[0].coins)
        assertNull(back.history[0].speciesId)
    }

    @Test
    fun `상점 구매와 되팔기와 사용이 모두 기록된다`() {
        val st = fresh()
        withLine(st)
        st.coins = 1000
        Shop.buyItem(st, "candy", 2)
        Shop.buyItem(st, "charm", 1)
        assertEquals(2, st.history.size)
        assertEquals("빛나는 부적", st.history[0].name)
        assertEquals(-400, st.history[0].coins)

        Shop.sellItem(st, "candy", 1)
        assertEquals(HistoryEntry.KIND_ITEM_SELL, st.history[0].kind)
        assertEquals(60, st.history[0].coins)
        assertEquals("되팔기", st.history[0].note)

        Shop.useCandy(st)
        assertEquals(HistoryEntry.KIND_ITEM_USE, st.history[0].kind)
        assertEquals(25.0, st.history[0].xp, 0.001)

        Shop.addBagItem(st, "mint", 1)
        Game.grantXp(st, 30.0)
        Game.reconcileProgression(st)
        val mint = Shop.useMint(st)
        assertEquals("성격 민트", st.history[0].name)
        assertTrue(st.history[0].note.contains(mint.to!!))

        Shop.addBagItem(st, "eggGreat", 1)
        Shop.useEgg(st, "eggGreat")
        assertEquals("고급 알", st.history[0].name)
        assertEquals(HistoryEntry.KIND_ITEM_USE, st.history[0].kind)
    }

    @Test
    fun `하루 목표 100% 보너스 사탕과 코인은 한 번만 기록된다`() {
        val st = fresh()
        withLine(st)
        markDone(st, 5)
        val res = Shop.reconcileCoins(st)
        assertEquals(1, res.candy)
        val bonus = st.history.filter { it.source == "bonus" }
        assertEquals(1, bonus.size)
        assertEquals(HistoryEntry.KIND_ITEM_GET, bonus[0].kind)
        assertEquals("이상한 사탕", bonus[0].name)
        assertEquals(30, bonus[0].coins)
        Shop.reconcileCoins(st)
        assertEquals(1, st.history.count { it.source == "bonus" })
    }

    @Test
    fun `부화와 진화와 졸업이 차례로 기록되고 신규 등록이 구분된다`() {
        val st = fresh()
        withLine(st)
        markDone(st, 2) // 40 XP → 부화
        Game.reconcileProgression(st)
        var mons = st.history.filter { it.kind == HistoryEntry.KIND_POKEMON }
        assertEquals(1, mons.size)
        assertEquals("리아코", mons[0].name)
        assertEquals(1, mons[0].stage)
        assertEquals("hatch", mons[0].source)
        assertTrue(mons[0].isNew)
        assertEquals("🐣", mons[0].emoji)

        markDone(st, 3) // 60 XP → 1차 진화
        Game.reconcileProgression(st)
        mons = st.history.filter { it.kind == HistoryEntry.KIND_POKEMON }
        assertEquals("엘리게이", mons[0].name)
        assertEquals("evolve", mons[0].source)
        assertTrue(mons[0].isNew)

        markDone(st, 5) // 100 XP → 2차 진화 + 졸업
        Game.reconcileProgression(st)
        mons = st.history.filter { it.kind == HistoryEntry.KIND_POKEMON }
        assertTrue(mons.any { it.name == "장크로다일" })
        val grad = mons.first { it.source == "graduate" }
        assertEquals("🎓", grad.emoji)
        assertEquals("장크로다일", grad.name)
        assertEquals("egg", st.pokemon.current!!.stage)
    }

    @Test
    fun `같은 종을 다시 키우면 새 등록이 아니라 isNew=false 로 남는다`() {
        val st = fresh()
        withLine(st)
        Game.grantXp(st, 30.0)
        Game.reconcileProgression(st)
        assertTrue(st.history[0].isNew)

        withLine(st)
        Game.grantXp(st, 30.0)
        Game.reconcileProgression(st)
        assertFalse(st.history[0].isNew)
        assertEquals("리아코", st.history[0].name)
    }

    @Test
    fun `한 번에 100 XP 가 들어와도 부화와 진화와 졸업이 모두 남는다`() {
        val st = fresh()
        withLine(st)
        Game.grantXp(st, 100.0)
        Game.reconcileProgression(st)
        val mons = st.history.filter { it.kind == HistoryEntry.KIND_POKEMON }
        assertTrue(mons.any { it.source == "hatch" })
        assertTrue(mons.any { it.source == "evolve" })
        assertTrue(mons.any { it.source == "graduate" })
    }

    @Test
    fun `종을 모른 채 부화한 기록은 종이 정해질 때 이름이 채워진다`() {
        val st = fresh()
        st.pokemon.current = Game.newEgg(st, xpBaseDate = st.meta.activeDate, xpBaseDayValue = 0.0)
        Game.grantXp(st, 30.0)
        Game.reconcileProgression(st)
        val before = st.history.first { it.kind == HistoryEntry.KIND_POKEMON }
        assertEquals("알", before.name)
        assertTrue(before.pending)

        Game.applyEggSpecies(
            st.pokemon.current,
            Game.Line(158, listOf(158, 159, 160), listOf("리아코", "엘리게이", "장크로다일"), false),
        )
        assertEquals(1, History.resolvePendingPokemon(st, st.pokemon.current))
        val after = st.history.first { it.kind == HistoryEntry.KIND_POKEMON }
        assertEquals("리아코", after.name)
        assertEquals(158, after.speciesId)
        assertFalse(after.pending)
    }

    @Test
    fun `정리 - 7일이 지난 기록은 사라지고 최근 3일은 남는다`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        st.history = mutableListOf(
            entry("2026-12-17", "오늘"),
            entry("2026-12-16", "어제"),
            entry("2026-12-15", "그제"),
            entry("2026-12-11", "7일째"),
            entry("2026-12-10", "8일 전"),
            entry("2026-12-01", "훨씬 전"),
        )
        val removed = History.prune(st)
        assertEquals(2, removed)
        assertEquals(listOf("오늘", "어제", "그제", "7일째"), st.history.map { it.name })
    }

    @Test
    fun `정리 - 상한을 넘겨도 최근 3일 기록은 절대 잘리지 않는다`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        val list = mutableListOf<HistoryEntry>()
        val days = listOf("2026-12-17", "2026-12-16", "2026-12-15")
        val perDay = History.MAX / days.size + 40
        for (d in days) {
            for (i in 0 until perDay) list.add(entry(d, "$d-$i", minute = i))
        }
        list.sortWith(compareByDescending { it.at })
        st.history = list
        val total = days.size * perDay
        assertTrue(total > History.MAX)
        assertEquals(total, st.history.size)
        History.prune(st)
        assertEquals(total, st.history.size)
        assertEquals(total, st.history.count { it.date >= "2026-12-15" })
    }

    @Test
    fun `정리 - 오래된 무리가 상한을 넘으면 최근 3일은 두고 오래된 것부터 덜어 낸다`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        val list = mutableListOf<HistoryEntry>()
        for (d in listOf("2026-12-17", "2026-12-16", "2026-12-15")) {
            for (i in 0 until 10) list.add(entry(d, "new-$d-$i", minute = i))
        }
        val olderDays = listOf("2026-12-14", "2026-12-13", "2026-12-12", "2026-12-11")
        val perDay = (History.MAX - 30) / olderDays.size + 20
        for (d in olderDays) {
            for (i in 0 until perDay) list.add(entry(d, "old-$d-$i", minute = i))
        }
        list.sortWith(compareByDescending { it.at })
        st.history = list
        History.prune(st)
        assertEquals(History.MAX, st.history.size)
        assertEquals(30, st.history.count { it.date >= "2026-12-15" })
        val keptOld = st.history.filter { it.date < "2026-12-15" }
        assertEquals(History.MAX - 30, keptOld.size)
        assertTrue(keptOld.any { it.date == "2026-12-14" })
    }

    @Test
    fun `날짜 묶음 - 오늘과 어제와 그제 라벨, 최신 날짜 먼저`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        st.history = mutableListOf(
            entry("2026-12-17", "오늘 것", time = "19:00"),
            entry("2026-12-16", "어제 것", time = "20:00", kind = HistoryEntry.KIND_POKEMON),
            entry("2026-12-15", "그제 것", time = "21:00", kind = HistoryEntry.KIND_ITEM_SELL),
            entry("2026-12-13", "나흘 전", time = "09:30", kind = HistoryEntry.KIND_ITEM_USE),
        )
        st.history.sortWith(compareByDescending { it.at })
        val groups = History.groupByDate(History.recent(st), day)
        assertEquals(listOf("오늘", "어제", "그제", "12월 13일 (일)"), groups.map { it.label })
        assertEquals(listOf(1, 1, 1, 1), groups.map { it.entries.size })
        assertEquals("오늘 것", groups[0].entries[0].name)
    }

    @Test
    fun `한 줄 설명 - 수량과 코인과 XP와 새 등록을 붙여 쓴다`() {
        assertEquals("×2 · 상점에서 구매 · −120 🪙", History.summary(entry("2026-12-17", "이상한 사탕").apply {
            kind = HistoryEntry.KIND_ITEM_GET; qty = 2; note = "상점에서 구매"; coins = -120
        }))
        assertEquals("되팔기 · +60 🪙", History.summary(entry("2026-12-17", "이상한 사탕").apply {
            kind = HistoryEntry.KIND_ITEM_SELL; note = "되팔기"; coins = 60
        }))
        assertEquals("지금 포켓몬에게 XP · +25 XP", History.summary(entry("2026-12-17", "이상한 사탕").apply {
            kind = HistoryEntry.KIND_ITEM_USE; note = "지금 포켓몬에게 XP"; xp = 25.0
        }))
        assertEquals("도감 새 등록 · 고급 알에서 부화", History.summary(entry("2026-12-17", "리아코").apply {
            kind = HistoryEntry.KIND_POKEMON; isNew = true; note = History.pokemonNote("hatch", 1, "great")
        }))
        assertEquals("이로치 · 1차 진화", History.summary(entry("2026-12-17", "엘리게이").apply {
            kind = HistoryEntry.KIND_POKEMON; isShiny = true; note = History.pokemonNote("evolve", 2, null)
        }))
        /* v2.1.2 — 코인·XP 이력: 한 줄에 '설명 · +20 XP · +20 🪙' */
        assertEquals("루틴 완료 · +20 XP · +20 🪙", History.summary(entry("2026-12-17", "수학 1 페이지").apply {
            kind = HistoryEntry.KIND_COIN_XP; note = "루틴 완료"; xp = 20.0; coins = 20
        }))
        assertEquals("체크 해제 · −20 XP", History.summary(entry("2026-12-17", "수학 1 페이지").apply {
            kind = HistoryEntry.KIND_COIN_XP; note = "체크 해제"; xp = -20.0; coins = 0
        }))
        assertEquals("1턴 · +15 🪙", History.summary(entry("2026-12-17", "관장전 승리").apply {
            kind = HistoryEntry.KIND_BATTLE; note = "1턴"; coins = 15
        }))
        assertEquals("+25 XP", History.xpText(25.0))
        assertEquals("−33.3 XP", History.xpText(-33.3))
        assertEquals("+15 🪙", History.coinText(15))
        assertEquals("−120 🪙", History.coinText(-120))
    }

    /* ── 코인·XP 이력(v2.1.2) ─────────────────────── */

    @Test
    fun `루틴 체크 - 코인과 XP가 한 줄로 남고 코인도 함께 늘어난다`() {
        val st = fresh()
        val log = st.dailyLogs[st.meta.activeDate]!!
        val item = log.items[1] // 마감 없음(23:59) → 지각 아님
        Game.toggleItem(st, item.id)
        assertEquals(LogItem.STATUS_DONE, item.status)
        val e = st.history[0]
        assertEquals(HistoryEntry.KIND_COIN_XP, e.kind)
        assertEquals(item.title, e.name)
        assertEquals(20.0, e.xp, 0.001)
        assertEquals(20, e.coins)
        assertEquals("check", e.source)
        assertEquals("루틴 완료", e.note)
        assertEquals("루틴 완료 · +20 XP · +20 🪙", History.summary(e))
        assertEquals(20, st.coins)
        // 바로 이어서 도는 reconcileCoins 는 같은 몫을 또 주지 않는다(중복 기록 없음)
        val rec = Shop.reconcileCoins(st)
        assertEquals(0, rec.gained)
        assertEquals(1, st.history.count { it.kind == HistoryEntry.KIND_COIN_XP })
    }

    @Test
    fun `지각 체크 - 70% XP 와 같은 코인으로 지각 완료 가 남는다`() {
        val st = fresh()
        val log = st.dailyLogs[st.meta.activeDate]!!
        log.items[0].deadline = "00:00" // 항상 마감 지남
        Game.toggleItem(st, log.items[0].id)
        assertEquals(LogItem.STATUS_LATE, log.items[0].status)
        val e = st.history[0]
        assertEquals(HistoryEntry.KIND_COIN_XP, e.kind)
        assertEquals("late", e.source)
        assertEquals("지각 완료", e.note)
        assertEquals(14.0, e.xp, 0.001)
        assertEquals(14, e.coins)
        assertEquals("지각 완료 · +14 XP · +14 🪙", History.summary(e))
    }

    @Test
    fun `체크 해제 - 줄어든 XP 를 음수로 남기고 코인은 회수하지 않는다`() {
        val st = fresh()
        val log = st.dailyLogs[st.meta.activeDate]!!
        val item = log.items[1]
        Game.toggleItem(st, item.id)
        assertEquals(20, st.coins)
        Game.toggleItem(st, item.id) // 해제
        assertEquals(LogItem.STATUS_PENDING, item.status)
        val e = st.history[0]
        assertEquals(HistoryEntry.KIND_COIN_XP, e.kind)
        assertEquals("uncheck", e.source)
        assertEquals("체크 해제", e.note)
        assertEquals(-20.0, e.xp, 0.001)
        assertEquals(0, e.coins)
        assertEquals("체크 해제 · −20 XP", History.summary(e))
        assertEquals(20, st.coins)
        // 다시 체크하면 XP만 돌아오고 코인은 더 주지 않는다
        Game.toggleItem(st, item.id)
        val again = st.history[0]
        assertEquals(20.0, again.xp, 0.001)
        assertEquals(0, again.coins)
        assertEquals("루틴 완료 · +20 XP", History.summary(again))
        assertEquals(20, st.coins)
    }

    @Test
    fun `과거 소급 - 실제로 지급된 XP 가 과거 기록 소급 줄로 남는다`() {
        val st = fresh("2026-12-17")
        val past = "2026-12-10"
        Game.setRetroAll(st, past, true)
        Game.refreshRetroLog(st, past)
        val after = Game.summarize(st, st.dailyLogs[past]).xp
        assertEquals(100.0, after, 0.001)
        val granted = Game.creditRetroXp(st, past, after, name = "과거 기록 전체 완료", emoji = "✅", note = "과거 기록 소급 · 12월 10일 (목)")
        assertEquals(100.0, granted, 0.001)
        val e = st.history[0]
        assertEquals(HistoryEntry.KIND_COIN_XP, e.kind)
        assertEquals("과거 기록 전체 완료", e.name)
        assertEquals(100.0, e.xp, 0.001)
        assertEquals(0, e.coins)
        assertEquals("retro", e.source)
        assertEquals("과거 기록 소급 · 12월 10일 (목)", e.note)
        assertEquals("과거 기록 소급 · 12월 10일 (목) · +100 XP", History.summary(e))
        // 같은 소급을 다시 계산해도 줄이 늘지 않는다
        Game.creditRetroXp(st, past, after)
        assertEquals(1, st.history.count { it.source == "retro" })
        // 되돌려도 XP를 회수하지 않으므로 새 줄이 없다
        Game.setRetroAll(st, past, false)
        Game.refreshRetroLog(st, past)
        Game.creditRetroXp(st, past, Game.summarize(st, st.dailyLogs[past]).xp)
        assertEquals(1, st.history.count { it.source == "retro" })
    }

    @Test
    fun `루틴 밖에서 오늘 XP 가 늘면 reconcileCoins 가 오늘 루틴 XP 정산 줄을 남긴다`() {
        val st = fresh()
        markDone(st, 2) // 40 XP — toggleItem 을 거치지 않고 상태만 바꿈
        val res = Shop.reconcileCoins(st)
        assertEquals(40, res.gained)
        val coinXp = st.history.filter { it.kind == HistoryEntry.KIND_COIN_XP }
        assertEquals(1, coinXp.size)
        assertEquals("routine", coinXp[0].source)
        assertEquals("오늘 루틴 XP 정산", coinXp[0].name)
        assertEquals(40.0, coinXp[0].xp, 0.001)
        assertEquals(40, coinXp[0].coins)
        Shop.reconcileCoins(st)
        assertEquals(1, st.history.count { it.source == "routine" })
    }

    @Test
    fun `모든 코인·XP 변동이 기록에 남고 필터 칩으로 나눠 본다`() {
        val st = fresh()
        withLine(st)
        st.coins = 1000
        Shop.buyItem(st, "candy", 2)  // −120 🪙
        Shop.sellItem(st, "candy", 1) // +60 🪙
        Shop.useCandy(st)              // +25 XP
        markDone(st, 5)
        Shop.reconcileCoins(st)        // +100 🪙 (루틴 정산) · +30 🪙 (목표 보너스)
        Game.reconcileProgression(st)  // 포켓몬
        assertEquals("−120 🪙", History.coinText(st.history.first { it.source == "shop" }.coins))
        assertEquals("+25 XP", History.xpText(st.history.first { it.kind == HistoryEntry.KIND_ITEM_USE }.xp))
        assertEquals("+30 🪙", History.coinText(st.history.first { it.source == "bonus" }.coins))
        st.history.add(0, entry(day, "관장전 승리", kind = HistoryEntry.KIND_BATTLE).apply { coins = 15; note = "1턴" })

        val all = st.history
        assertEquals(all.size, History.filter(all, "all").size)
        assertEquals(listOf("전체", "코인·XP", "포켓몬", "아이템", "배틀"), History.FILTERS.map { it.label })
        val coinXp = History.filter(all, "coin_xp")
        assertTrue(coinXp.all { History.hasCoinXp(it) })
        assertTrue("상점 구매도 코인·XP 필터", coinXp.any { it.kind == HistoryEntry.KIND_ITEM_GET && it.coins == -120 })
        assertTrue(coinXp.any { it.source == "bonus" })
        assertTrue("배틀 보상도 코인·XP 필터", coinXp.any { it.kind == HistoryEntry.KIND_BATTLE })
        assertTrue(coinXp.none { it.kind == HistoryEntry.KIND_POKEMON })
        assertTrue(History.filter(all, "pokemon").all { it.kind == HistoryEntry.KIND_POKEMON })
        assertTrue(History.filter(all, "item").all {
            it.kind == HistoryEntry.KIND_ITEM_GET || it.kind == HistoryEntry.KIND_ITEM_USE || it.kind == HistoryEntry.KIND_ITEM_SELL
        })
        assertEquals(1, History.filter(all, "battle").size)
    }

    @Test
    fun `coin_xp 기록도 정규화와 내보내기를 거쳐 kind 와 부호 있는 증감이 그대로 남는다`() {
        val st = fresh()
        val log = st.dailyLogs[st.meta.activeDate]!!
        Game.toggleItem(st, log.items[1].id)
        val back = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = day)
        val e = back.history.first { it.kind == HistoryEntry.KIND_COIN_XP }
        assertEquals(log.items[1].title, e.name)
        assertEquals(20.0, e.xp, 0.001)
        assertEquals(20, e.coins)
        // 필드가 빠진 최소한의 coin_xp 기록도 기본 이름·이모지로 살아난다
        val min = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":2,"routines":[],"dailyLogs":{},"pokemon":{"current":null,"pokedex":[]},"history":[{"kind":"coin_xp","date":"$day","time":"09:00","xp":-5,"coins":0}],"meta":{"activeDate":"$day"}}"""),
            today = day,
        ).history
        assertEquals(1, min.size)
        assertEquals("코인·XP", min[0].name)
        assertEquals("🪙", min[0].emoji)
    }

    @Test
    fun `웹앱이 내보낸 기록까지 그대로 읽고 다시 웹앱 모양으로 쓴다`() {
        val web = """
            {"version":1,"routines":[],"dailyLogs":{},"pokemon":{"current":null,"pokedex":[]},
             "coins":500,"bag":{"candy":1,"mint":0,"eggNormal":0,"eggGreat":0,"eggRare":0},"shinyCharm":false,
             "history":[
               {"id":"hi_a","at":"2026-12-17T10:02:00.000Z","date":"2026-12-17","time":"19:02","kind":"item_use",
                "name":"이상한 사탕","emoji":"🍬","qty":1,"coins":0,"xp":25,"itemId":"candy","speciesId":null,
                "stage":0,"isNew":false,"isShiny":false,"source":"use","note":"지금 포켓몬에게 XP","pending":false,"pokemonId":null},
               {"id":"hi_b","at":"2026-12-16T11:30:00.000Z","date":"2026-12-16","time":"20:30","kind":"pokemon",
                "name":"리아코","emoji":"🐣","qty":1,"coins":0,"xp":0,"itemId":null,"speciesId":158,
                "stage":1,"isNew":true,"isShiny":false,"source":"hatch","note":"고급 알에서 부화","pending":false,"pokemonId":"pk_1"}
             ],"meta":{"activeDate":"$day"}}
        """.trimIndent()
        val st = SaveCodec.normalizeState(SaveCodec.parse(web), today = day)
        assertEquals(2, st.history.size)
        assertEquals("hi_a", st.history[0].id)
        assertEquals("이상한 사탕", st.history[0].name)
        assertEquals(25.0, st.history[0].xp, 0.001)
        assertEquals(158, st.history[1].speciesId)
        assertEquals("리아코", st.history[1].name)
        assertTrue(st.history[1].isNew)

        val out = SaveCodec.buildExport(st)
        val back = SaveCodec.parse(SaveCodec.exportText(st))!!.jsonObject
        assertEquals(2, back["history"]!!.jsonArray.size)
        assertEquals("리아코", back["history"]!!.jsonArray[1].jsonObject["name"]!!.jsonPrimitive.content)
        assertNotNull(out["history"])
    }

    private fun entry(date: String, name: String, minute: Int = 2, time: String? = null, kind: String = HistoryEntry.KIND_ITEM_GET): HistoryEntry =
        HistoryEntry().apply {
            val hh = (minute / 60) % 24
            val mm = minute % 60
            id = "hi_${date}_${minute}_$name"
            at = "${date}T${Util2.pad(hh)}:${Util2.pad(mm)}:00.000Z"
            this.date = date
            this.time = time ?: "19:02"
            this.kind = kind
            this.name = name
            emoji = "🍬"
            qty = 1
            itemId = "candy"
            source = "shop"
        }

    private object Util2 {
        fun pad(n: Int): String = n.toString().padStart(2, '0')
    }
}
