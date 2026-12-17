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
        for (d in listOf("2026-12-17", "2026-12-16", "2026-12-15")) {
            for (i in 0 until 84) list.add(entry(d, "$d-$i"))
        }
        list.sortWith(compareByDescending { it.at })
        st.history = list
        assertEquals(252, st.history.size)
        History.prune(st)
        assertEquals(252, st.history.size)
        assertEquals(252, st.history.count { it.date >= "2026-12-15" })
    }

    @Test
    fun `정리 - 오래된 무리가 상한을 넘으면 최근 3일은 두고 오래된 것부터 덜어 낸다`() {
        val st = SaveCodec.createDefaultState(today = day)
        st.meta.activeDate = day
        val list = mutableListOf<HistoryEntry>()
        for (d in listOf("2026-12-17", "2026-12-16", "2026-12-15")) {
            for (i in 0 until 10) list.add(entry(d, "new-$d-$i", minute = i))
        }
        for (d in listOf("2026-12-14", "2026-12-13", "2026-12-12", "2026-12-11")) {
            for (i in 0 until 63) list.add(entry(d, "old-$d-$i", minute = i))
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
            id = "hi_${date}_${minute}_$name"
            at = "${date}T${Util2.pad(minute)}:00:00.000Z"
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
