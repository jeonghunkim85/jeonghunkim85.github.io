package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Settings
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * v2.0.13 — 도감 마일스톤 보너스 + 인스턴트 할 일 ⭐ 2배 XP.
 *
 * 웹앱 v1.5.10(js/shop.js reconcileDexMilestone·setDexMilestoneSettings, js/game.js addAdHoc)과
 * 같은 규칙·같은 세이브 필드(dexMilestone.reached, settings.dexMilestoneUnit/dexMilestoneCoins)를 쓴다.
 */
class DexMilestoneTest {

    private fun dexEntry(id: Int, shiny: Boolean = false): DexEntry = DexEntry().apply {
        speciesId = id
        dexNo = id
        name = "포켓몬$id"
        finalId = id
        isShiny = shiny
        key = "$id${if (shiny) "-s" else ""}"
        this.id = "dx$id${if (shiny) "s" else ""}"
        nature = "명랑"
        generation = 1
        chainIds = mutableListOf(id)
        names = mutableListOf("포켓몬$id")
        count = 1
        stage = 1
        stageCount = 1
        firstSeenAt = "2026-12-18"
        lastSeenAt = "2026-12-18"
        source = "hatch"
    }

    private fun stateWithDex(n: Int): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-18T00:00:00.000Z", today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        for (i in 1..n) st.pokemon.pokedex.add(dexEntry(i))
        return st
    }

    private fun addDex(st: SaveState, n: Int) {
        val start = st.pokemon.pokedex.size + 1
        for (i in start until start + n) st.pokemon.pokedex.add(dexEntry(5000 + i))
    }

    @Before
    fun setUp() {
        Game.random = Random(11)
    }

    @Test
    fun `기본값은 단위 10마리 보너스 200코인이고 기준점은 0이다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        assertEquals(10, st.settings.dexMilestoneUnit)
        assertEquals(200, st.settings.dexMilestoneCoins)
        assertEquals(0, st.dexMilestone.reached)
        assertEquals(Shop.DexMilestoneConfig(10, 200), Shop.dexMilestoneConfig(st))
    }

    @Test
    fun `기존 세이브 마이그레이션 - 필드가 없으면 도감 27마리는 기준 20으로 잡히고 소급 지급이 없다`() {
        val st = stateWithDex(27)
        val raw = SaveCodec.buildExport(st, exportedAt = "2026-12-18T00:00:00.000Z")
        val stripped = JsonObject(raw.filterKeys { it != "dexMilestone" })
        val settings = stripped["settings"]!!.jsonObject
        val oldSettings = JsonObject(settings.filterKeys { it != "dexMilestoneUnit" && it != "dexMilestoneCoins" })
        val oldRoot = JsonObject(stripped + ("settings" to oldSettings))

        val v = SaveCodec.validateSave(oldRoot)
        assertTrue(v.ok)
        val n = v.normalized!!
        assertEquals(10, n.settings.dexMilestoneUnit)
        assertEquals(200, n.settings.dexMilestoneCoins)
        assertEquals(20, n.dexMilestone.reached)

        n.coins = 123
        val res = Shop.reconcileDexMilestone(n)
        assertEquals(0, res.granted)
        assertTrue(res.milestones.isEmpty())
        assertEquals(123, n.coins)
        assertEquals(20, n.dexMilestone.reached)
    }

    @Test
    fun `도감이 새 단위 30마리를 넘으면 200 코인과 기록을 남기고 다시 불러도 중복 지급이 없다`() {
        val st = stateWithDex(27)
        st.dexMilestone.reached = 20
        st.coins = 100
        addDex(st, 2) // 29
        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        addDex(st, 1) // 30
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(200, res.granted)
        assertEquals(200, res.coins)
        assertEquals(listOf(30), res.milestones)
        assertEquals(300, st.coins)
        assertEquals(30, st.dexMilestone.reached)

        val rec = st.history.first()
        assertEquals("item_get", rec.kind)
        assertEquals(200, rec.coins)
        assertEquals("dex_milestone", rec.source)
        assertTrue(rec.name.contains("도감 30마리 달성"))

        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        assertEquals(300, st.coins)
        assertEquals(1, st.history.size)
    }

    @Test
    fun `한 번에 여러 단위를 넘으면 단위마다 차례로 지급한다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        addDex(st, 25)
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(400, res.granted)
        assertEquals(listOf(10, 20), res.milestones)
        assertEquals(400, st.coins)
        assertEquals(20, st.dexMilestone.reached)
        assertEquals(2, st.history.size)
    }

    @Test
    fun `보너스 코인 0이면 꺼짐 - 지급 없이 기준만 옮기고 다시 켜도 소급이 없다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        st.settings.dexMilestoneCoins = 0
        addDex(st, 12)
        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        assertEquals(0, st.coins)
        assertEquals(10, st.dexMilestone.reached)

        Shop.setDexMilestoneSettings(st, 10, 200)
        assertEquals(10, st.dexMilestone.reached)
        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        addDex(st, 8) // 20
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(200, res.granted)
        assertEquals(listOf(20), res.milestones)
        assertEquals(200, st.coins)
    }

    @Test
    fun `단위를 바꾸면 현재 도감 이하 기준으로 다시 맞춘다 - 소급 폭주 없음`() {
        val st = stateWithDex(23)
        st.dexMilestone.reached = 20
        // 10 → 15 : 현재 23 → 기준 15
        Shop.setDexMilestoneSettings(st, 15, 200)
        assertEquals(15, st.dexMilestone.reached)
        assertEquals(0, st.coins)
        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        addDex(st, 7) // 30 = 15*2
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(200, res.granted)
        assertEquals(listOf(30), res.milestones)
        // 15 → 5 : 현재 30 → 기준 30
        Shop.setDexMilestoneSettings(st, 5, 200)
        assertEquals(30, st.dexMilestone.reached)
        addDex(st, 4) // 34
        assertEquals(0, Shop.reconcileDexMilestone(st).granted)
        addDex(st, 1) // 35
        val res2 = Shop.reconcileDexMilestone(st)
        assertEquals(listOf(35), res2.milestones)
        assertEquals(200, res2.granted)
    }

    @Test
    fun `다른 기기에서 단위가 바뀐 세이브는 소급 없이 현재 기준으로 맞춘다`() {
        val st = stateWithDex(23)
        st.settings.dexMilestoneUnit = 15
        st.dexMilestone.reached = 20 // 10마리 단위 시절 값
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(0, res.granted)
        assertEquals(15, st.dexMilestone.reached)
        assertEquals(0, st.coins)
    }

    @Test
    fun `이로치는 도감 카운트와 같이 별도 항목으로 한 마리씩 센다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        addDex(st, 9)
        st.pokemon.pokedex.add(dexEntry(1, shiny = true))
        assertEquals(10, Shop.dexCount(st))
        val res = Shop.reconcileDexMilestone(st)
        assertEquals(listOf(10), res.milestones)
        assertEquals(200, st.coins)
    }

    @Test
    fun `웹앱과 같은 필드 이름으로 내보내고 다시 읽는다`() {
        val st = stateWithDex(24)
        Shop.setDexMilestoneSettings(st, 25, 500)
        // setDexMilestoneSettings 는 현재(24) 이하 기준(0)으로 맞춘다
        assertEquals(0, st.dexMilestone.reached)
        st.dexMilestone.reached = 25
        val exp = SaveCodec.buildExport(st, exportedAt = "2026-12-18T00:00:00.000Z")
        assertEquals(25, exp["dexMilestone"]!!.jsonObject["reached"]!!.jsonPrimitive.int)
        assertEquals(25, exp["settings"]!!.jsonObject["dexMilestoneUnit"]!!.jsonPrimitive.int)
        assertEquals(500, exp["settings"]!!.jsonObject["dexMilestoneCoins"]!!.jsonPrimitive.int)

        val back = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = "2026-12-18")
        assertEquals(25, back.settings.dexMilestoneUnit)
        assertEquals(500, back.settings.dexMilestoneCoins)
        assertEquals(25, back.dexMilestone.reached)

        val bad = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":1,"settings":{"dexMilestoneUnit":999,"dexMilestoneCoins":999999},"pokemon":{"pokedex":[]}}"""),
            today = "2026-12-18",
        )
        assertEquals(Settings.DEX_MILESTONE_UNIT_MAX, bad.settings.dexMilestoneUnit)
        assertEquals(Settings.DEX_MILESTONE_COINS_MAX, bad.settings.dexMilestoneCoins)
    }

    @Test
    fun `웹앱이 내보낸 세이브의 도감 마일스톤 필드를 그대로 읽는다`() {
        val fixture = javaClass.classLoader!!.getResource("fixtures/web-save-sample.json")!!.readText()
        val raw = SaveCodec.parse(fixture)!!.jsonObject
        assertNotNull(raw["dexMilestone"])
        assertEquals(10, raw["settings"]!!.jsonObject["dexMilestoneUnit"]!!.jsonPrimitive.int)
        assertEquals(200, raw["settings"]!!.jsonObject["dexMilestoneCoins"]!!.jsonPrimitive.int)
        val st = SaveCodec.validateSave(raw).normalized!!
        assertEquals(10, st.settings.dexMilestoneUnit)
        assertEquals(200, st.settings.dexMilestoneCoins)
        assertEquals(0, st.dexMilestone.reached)
        // 내보낸 JSON 의 최상위·설정 필드가 웹앱과 같은 집합이다
        val mine = SaveCodec.buildExport(st, exportedAt = "2026-12-14T00:00:00.000Z")
        assertEquals(raw.keys.sorted(), mine.keys.sorted())
        assertEquals(
            (raw["settings"] as JsonObject).keys.sorted(),
            (mine["settings"] as JsonObject).keys.sorted(),
        )
    }

    @Test
    fun `인스턴트 할 일 2배 XP - 추가 시 doubleXp 가 붙고 XP 와 코인이 두 배다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        Game.ensureTodayLog(st, "2026-12-18")
        Game.clock = { java.time.LocalTime.of(12, 0) }
        val item = Game.addAdHoc(st, "스쿼트 50개", "🏋️", null, false, doubleXp = true)
        assertTrue(item.doubleXp)
        assertTrue(item.isAdHoc)

        val s0 = Game.dayStats(st, "2026-12-18")
        assertEquals(6, s0.total)
        val round1 = { x: Double -> Util.round1(x) }
        assertEquals(round1(s0.per * 2), item.xpMax, 0.0001)

        Game.toggleItem(st, item.id)
        assertEquals(LogItem.STATUS_DONE, item.status)
        val s1 = Game.dayStats(st, "2026-12-18")
        assertEquals(round1(s0.per * 2), item.xpEarned, 0.0001)
        assertTrue(s1.xpEarned > 0.0)

        // v2.1.2 — 체크하는 순간 1 XP = 1 코인을 바로 지급하고 기록에 한 줄 남긴다
        assertEquals(Math.round(s1.xpEarned).toInt(), st.coins)
        assertEquals(HistoryEntry.KIND_COIN_XP, st.history[0].kind)
        assertEquals(item.title, st.history[0].name)
        val coins = Shop.reconcileCoins(st)
        assertEquals(0, coins.gained)
        assertEquals(0, coins.bonus)
        assertEquals(Math.round(s1.xpEarned).toInt(), st.coins)
    }

    @Test
    fun `인스턴트 할 일 doubleXp 는 이월돼도 유지되고 기본값은 false 다`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-18")
        st.meta.activeDate = "2026-12-18"
        Game.ensureTodayLog(st, "2026-12-18")
        val plain = Game.addAdHoc(st, "물 마시기", "💧", null, true)
        assertFalse(plain.doubleXp)
        val strong = Game.addAdHoc(st, "스쿼트 50개", "🏋️", null, true, doubleXp = true)
        assertTrue(strong.doubleXp)
        val carried = Game.buildLog(st, "2026-12-19", listOf(strong))
        val next = carried.items.firstOrNull { it.isAdHoc }
        assertNotNull(next)
        assertTrue(next!!.doubleXp)
        assertTrue(next.carryOver)
        assertFalse(carried.items.first { !it.isAdHoc }.doubleXp)
    }
}
