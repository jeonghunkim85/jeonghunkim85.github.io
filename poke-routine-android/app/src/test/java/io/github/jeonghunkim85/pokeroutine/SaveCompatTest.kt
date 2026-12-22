package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * 웹앱 호환 테스트 — 웹앱 엔진(node)이 실제로 만든 세이브 JSON 을 그대로 읽고,
 * 같은 계산(XP·코인·진행·위젯)을 내놓는지, 다시 쓴 JSON 을 웹앱이 읽을 수 있는지 확인한다.
 *
 * fixtures/web-save-sample.json  : 웹앱 store.buildExport() 결과
 * fixtures/web-expectations.json : 같은 상태를 웹앱 game.js/shop.js 로 계산한 기대값
 */
class SaveCompatTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    private fun expectations(): JsonObject = SaveCodec.parse(fixture("web-expectations.json"))!!.jsonObject

    @Before
    fun setUp() {
        Game.random = Random(7)
    }

    @Test
    fun `웹앱이 내보낸 세이브를 필드 손실 없이 읽는다`() {
        val raw = SaveCodec.parse(fixture("web-save-sample.json"))
        val v = SaveCodec.validateSave(raw)
        assertTrue(v.errors.joinToString(), v.ok)
        val st = v.normalized!!

        assertEquals(5, st.routines.size)
        assertEquals(3, st.dailyLogs.size)
        assertEquals(275, st.coins)
        assertEquals(2, st.bag.candy)
        assertEquals(1, st.bag.mint)
        assertEquals(0, st.bag.eggRare)
        assertFalse(st.shinyCharm)
        assertEquals(3, st.shinyPity)
        assertEquals(5, st.settings.dailyGoalCount)
        assertEquals("2026-12-14", st.meta.activeDate)
        assertTrue(st.routines[4].doubleXp)
        assertEquals(listOf(1, 2, 3, 4, 5), st.routines[2].days)

        val cur = st.pokemon.current!!
        assertEquals(CurrentPokemon.STAGE_EVOLVED1, cur.stage)
        assertEquals(158, cur.speciesId)
        assertEquals(listOf(158, 159, 160), cur.chainIds)
        assertEquals(25.0, cur.xpBase, 0.001)
        assertEquals("2026-12-14", cur.xpBaseDate)
        assertEquals(listOf(0, 1), cur.dexStages)
        assertEquals(2, st.pokemon.pokedex.size)
        assertEquals(2, st.pokemon.pokedex[1].count)
        assertTrue(st.pokemon.pokedex[1].isShiny)

        val log = st.dailyLogs["2026-12-13"]!!
        assertEquals(listOf("late", "done", "done", "done", "missed"), log.items.map { it.status })
        assertEquals("22:40", log.items[0].completedAt)
        assertTrue(log.confirmed)
        assertEquals("2026-12-13T01:00:00.000Z", st.dailyLogs["2026-12-12"]!!.editedAt)

        /* 활동 기록 — 웹앱이 쓴 history 배열을 필드 손실 없이 읽는다 */
        assertEquals(3, st.history.size)
        assertEquals(
            listOf("item_use", "item_get", "pokemon"),
            st.history.map { it.kind },
        )
        assertEquals("이상한 사탕", st.history[0].name)
        assertEquals(25.0, st.history[0].xp, 0.001)
        assertEquals("18:10", st.history[0].time)
        assertEquals("고급 알", st.history[1].name)
        assertEquals(-150, st.history[1].coins)
        assertEquals("리아코", st.history[2].name)
        assertEquals(158, st.history[2].speciesId)
        assertEquals(1, st.history[2].stage)
        assertTrue(st.history[2].isNew)
        assertEquals("pk_fixture1", st.history[2].pokemonId)

        /* ⚔️ 배틀(v2) — 웹앱 v1.6.0 이 내보낸 기본 설정·배틀 블록 */
        assertTrue(st.settings.battle.enabled)
        assertEquals("goal", st.settings.battle.ticketMode)
        assertEquals(2, st.settings.battle.maxTickets)
        assertEquals(40, st.settings.battle.dailyCoinCap)
        assertFalse(st.settings.battle.practice)
        assertEquals("2026-12-14", st.battle.date)
        assertEquals(0, st.battle.usedToday)
        assertEquals(0, st.battle.coinsToday)
        assertTrue(st.battle.badges.isEmpty())
        assertFalse(st.battle.trophy)
        assertTrue(st.battle.party.isEmpty())
        assertTrue(st.battle.moveCache.isEmpty())
        assertTrue(st.battle.recent.isEmpty())
    }

    @Test
    fun `웹앱과 같은 XP 달성률 코인 계산을 낸다`() {
        val st = SaveCodec.normalizeState(SaveCodec.parse(fixture("web-save-sample.json")), today = "2026-12-14")
        val exp = expectations()
        val dayExp = exp["dayStats"]!!.jsonObject

        val s = Game.dayStats(st, "2026-12-14")
        assertEquals(dayExp["budget"]!!.jsonPrimitive.double, s.budget, 0.001)
        assertEquals(dayExp["goal"]!!.jsonPrimitive.int, s.goal)
        assertEquals(dayExp["per"]!!.jsonPrimitive.double, s.per, 0.001)
        assertEquals(dayExp["total"]!!.jsonPrimitive.int, s.total)
        assertEquals(dayExp["done"]!!.jsonPrimitive.int, s.done)
        assertEquals(dayExp["late"]!!.jsonPrimitive.int, s.late)
        assertEquals(dayExp["pending"]!!.jsonPrimitive.int, s.pending)
        assertEquals(dayExp["missed"]!!.jsonPrimitive.int, s.missed)
        assertEquals(dayExp["xpEarned"]!!.jsonPrimitive.double, s.xpEarned, 0.001)
        assertEquals(dayExp["ratio"]!!.jsonPrimitive.double, s.ratio, 0.001)
        assertEquals(dayExp["percent"]!!.jsonPrimitive.int, s.percent)
        assertEquals(dayExp["percentActual"]!!.jsonPrimitive.int, s.percentActual)
        assertEquals(dayExp["xpOver"]!!.jsonPrimitive.double, s.xpOver, 0.001)
        assertEquals(dayExp["goalAchieved"]!!.jsonPrimitive.boolean, s.goalAchieved)

        for ((key, sumEl) in exp["daySummaries"]!!.jsonObject) {
            val sum = sumEl.jsonObject
            val mine = Game.summarize(st, st.dailyLogs[key])
            assertEquals(key, sum["xp"]!!.jsonPrimitive.double, mine.xp, 0.001)
            assertEquals(key, sum["done"]!!.jsonPrimitive.int, mine.done)
            assertEquals(key, sum["achieved"]!!.jsonPrimitive.boolean, mine.achieved)
        }

        assertEquals(exp["streak"]!!.jsonPrimitive.int, Game.streak(st))
        assertEquals(exp["totalRecordedDays"]!!.jsonPrimitive.int, Game.totalRecordedDays(st))

        val coins = Shop.reconcileCoins(st)
        assertEquals(exp["coinsGained"]!!.jsonPrimitive.int, coins.gained)
        assertEquals(exp["coinsBonus"]!!.jsonPrimitive.int, coins.bonus)
        assertEquals(exp["coinsAfter"]!!.jsonPrimitive.int, st.coins)

        val events = Game.reconcileProgression(st)
        val expEvents = exp["events"]!! as JsonArray
        assertEquals(expEvents.size, events.size)
        for (i in events.indices) {
            val e = expEvents[i].jsonObject
            assertEquals(e["type"]!!.jsonPrimitive.content, events[i].type)
            assertEquals(e["name"]!!.jsonPrimitive.content, events[i].pokemon.name)
            assertEquals(e["dexNo"]!!.jsonPrimitive.int, events[i].pokemon.dexNo)
        }

        val expDex = exp["pokedexAfter"]!! as JsonArray
        assertEquals(expDex.size, st.pokemon.pokedex.size)
        for (i in st.pokemon.pokedex.indices) {
            val e = expDex[i].jsonObject
            assertEquals(e["speciesId"]!!.jsonPrimitive.int, st.pokemon.pokedex[i].speciesId)
        }
    }

    @Test
    fun `위젯 요약이 웹앱 widgetSnapshot 과 같다`() {
        val st = SaveCodec.normalizeState(SaveCodec.parse(fixture("web-save-sample.json")), today = "2026-12-14")
        Shop.reconcileCoins(st)
        Game.reconcileProgression(st)
        val exp = expectations()["widget"]!!.jsonObject
        val snap = Game.widgetSnapshot(st)
        assertEquals(exp["pokemonName"]!!.jsonPrimitive.content, snap.pokemonName)
        assertEquals(exp["stageLabel"]!!.jsonPrimitive.content, snap.stageLabel)
        assertEquals(exp["stageIndex"]!!.jsonPrimitive.int, snap.stageIndex)
        assertEquals(exp["isEgg"]!!.jsonPrimitive.boolean, snap.isEgg)
        assertEquals(exp["spriteId"]!!.jsonPrimitive.int, snap.spriteId)
        assertEquals(exp["isShiny"]!!.jsonPrimitive.boolean, snap.isShiny)
        assertEquals(exp["xp"]!!.jsonPrimitive.int, snap.xp)
        assertEquals(exp["xpTarget"]!!.jsonPrimitive.int, snap.xpTarget)
        assertEquals(exp["progressPct"]!!.jsonPrimitive.int, snap.progressPct)
        assertEquals(exp["todayDone"]!!.jsonPrimitive.int, snap.todayDone)
        assertEquals(exp["todayTotal"]!!.jsonPrimitive.int, snap.todayTotal)
        assertEquals(exp["coins"]!!.jsonPrimitive.int, snap.coins)
        assertEquals(exp["date"]!!.jsonPrimitive.content, snap.date)
    }

    @Test
    fun `내보낸 JSON 은 웹앱과 같은 최상위 필드를 갖고 다시 읽힌다`() {
        val st = SaveCodec.normalizeState(SaveCodec.parse(fixture("web-save-sample.json")), today = "2026-12-14")
        val webRaw = SaveCodec.parse(fixture("web-save-sample.json"))!!.jsonObject
        val mine = SaveCodec.buildExport(st, exportedAt = "2026-12-14T00:00:00.000Z")

        assertEquals(webRaw.keys.sorted(), mine.keys.sorted())
        assertEquals(
            (webRaw["routines"] as JsonArray)[0].jsonObject.keys.sorted(),
            (mine["routines"] as JsonArray)[0].jsonObject.keys.sorted(),
        )
        assertEquals(
            (webRaw["pokemon"] as JsonObject)["current"]!!.jsonObject.keys.sorted(),
            (mine["pokemon"] as JsonObject)["current"]!!.jsonObject.keys.sorted(),
        )
        val webDex0 = ((webRaw["pokemon"] as JsonObject)["pokedex"] as JsonArray)[0].jsonObject
        val mineDex0 = ((mine["pokemon"] as JsonObject)["pokedex"] as JsonArray)[0].jsonObject
        assertEquals(webDex0.keys.sorted(), mineDex0.keys.sorted())
        val webItem0 = ((((webRaw["dailyLogs"] as JsonObject)["2026-12-14"] as JsonObject)["items"]) as JsonArray)[0].jsonObject
        val mineItem0 = ((((mine["dailyLogs"] as JsonObject)["2026-12-14"] as JsonObject)["items"]) as JsonArray)[0].jsonObject
        assertEquals(webItem0.keys.sorted(), mineItem0.keys.sorted())
        /* 활동 기록도 웹앱과 같은 필드 집합으로 쓴다 */
        val webHist0 = (webRaw["history"] as JsonArray)[0].jsonObject
        val mineHist0 = (mine["history"] as JsonArray)[0].jsonObject
        assertEquals(webHist0.keys.sorted(), mineHist0.keys.sorted())
        assertEquals((webRaw["history"] as JsonArray).size, (mine["history"] as JsonArray).size)

        // 정수는 소수점 없이(28.0 → 28) 쓴다 — 웹 JSON.stringify 와 같은 모양
        val text = SaveCodec.exportText(st)
        assertFalse(text.contains(".0,"))
        assertFalse(text.contains(".0\n"))

        // 다시 읽어도 값이 그대로
        val again = SaveCodec.normalizeState(SaveCodec.parse(text), today = "2026-12-14")
        assertEquals(st.coins, again.coins)
        assertEquals(st.bag.candy, again.bag.candy)
        assertEquals(st.pokemon.pokedex.size, again.pokemon.pokedex.size)
        assertEquals(st.pokemon.current!!.speciesId, again.pokemon.current!!.speciesId)
        assertEquals(st.pokemon.current!!.dexStages, again.pokemon.current!!.dexStages)
        assertEquals(st.dailyLogs["2026-12-13"]!!.items.map { it.status }, again.dailyLogs["2026-12-13"]!!.items.map { it.status })
        assertEquals(st.routines.map { it.doubleXp }, again.routines.map { it.doubleXp })
        assertEquals(st.history.size, again.history.size)
        assertEquals(st.history.map { it.id }, again.history.map { it.id })
        assertEquals(st.history.map { it.kind }, again.history.map { it.kind })
        assertEquals(st.history.map { it.name }, again.history.map { it.name })
        assertEquals(st.history.map { it.coins }, again.history.map { it.coins })
    }

    @Test
    fun `기기 저장용 JSON 은 PIN 과 동기화 설정까지 담고 다시 읽힌다`() {
        val st = SaveCodec.normalizeState(SaveCodec.parse(fixture("web-save-sample.json")), today = "2026-12-14")
        st.security.pin = "2580"
        st.security.pinChanged = true
        st.sync.enabled = true
        st.sync.clientId = "153898637235-abc.apps.googleusercontent.com"
        st.sync.user = io.github.jeonghunkim85.pokeroutine.data.SyncUser().apply {
            sub = "1234"; email = "shockshot@gmail.com"; name = "김정훈"; picture = "https://example.com/p.png"
        }
        st.meta.savedAt = "2026-12-14T10:00:00.000Z"
        val text = SaveCodec.storageText(st)
        val back = SaveCodec.normalizeState(SaveCodec.parse(text), today = "2026-12-14")
        assertEquals("2580", back.security.pin)
        assertTrue(back.security.pinChanged)
        assertTrue(back.sync.enabled)
        assertEquals("shockshot@gmail.com", back.sync.user!!.email)
        /* 웹앱도 불러올 때 savedAt 은 새로 찍는다 — 값 자체는 보존 대상이 아니다 */
        assertTrue(back.meta.savedAt.isNotEmpty())
        assertEquals(st.coins, back.coins)
        assertEquals(st.routines.size, back.routines.size)
        assertNotNull(back.pokemon.current)
    }

    @Test
    fun `웹앱 기본 세이브도 그대로 읽힌다`() {
        val v = SaveCodec.validateSave(SaveCodec.parse(fixture("web-save-default.json")))
        assertTrue(v.ok)
        val st = v.normalized!!
        assertEquals(5, st.routines.size)
        assertEquals("0000", st.security.pin)
        assertEquals(0, st.coins)
        assertEquals(0, st.shinyPity)
        assertEquals(0, st.pokemon.pokedex.size)
        assertEquals(null, st.pokemon.current)
        /* v1.6.0 기본 세이브 — 스키마 v2 와 배틀 기본값 */
        assertEquals(2, st.version)
        assertTrue(st.settings.battle.enabled)
        assertEquals("goal", st.settings.battle.ticketMode)
        assertEquals(2, st.settings.battle.maxTickets)
        assertEquals(40, st.settings.battle.dailyCoinCap)
        assertFalse(st.settings.battle.practice)
        assertEquals(st.meta.activeDate, st.battle.date)
        val today = st.meta.activeDate
        Game.ensureTodayLog(st, today)
        val s = Game.dayStats(st, today)
        assertEquals(5, s.total)
        assertEquals(20.0, s.per, 0.001)
    }

    @Test
    fun `2배 XP 플래그는 정규화와 내보내기를 거쳐도 남고 옛 세이브는 false`() {
        val st = SaveCodec.createDefaultState(today = "2026-12-14")
        st.routines[0].doubleXp = true
        val back = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = "2026-12-14")
        assertTrue(back.routines[0].doubleXp)
        assertTrue(Game.buildLog(back, "2026-12-14").items[0].doubleXp)

        val old = SaveCodec.normalizeState(SaveCodec.parse("""{"version":1,"routines":[{"title":"옛 루틴"}],"settings":{}}"""), today = "2026-12-14")
        assertFalse(old.routines[0].doubleXp)
        val oldLog = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":1,"routines":[{"title":"옛 루틴"}],"dailyLogs":{"2026-12-14":{"items":[{"title":"옛 항목","status":"done"}]}}}"""),
            today = "2026-12-14",
        ).dailyLogs["2026-12-14"]!!
        assertFalse(oldLog.items[0].doubleXp)
        assertEquals(LogItem.STATUS_DONE, oldLog.items[0].status)
    }
}
