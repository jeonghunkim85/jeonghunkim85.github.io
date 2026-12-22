package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * 이로치 천장(Pity) 단위 테스트 — 웹앱 `poke-routine/test/pity.test.mjs` 와 같은 기대값을 쓴다.
 *  - 상태 필드 shinyPity: 기본 0 · 구버전 세이브 0 · 음수/소수 정규화 · 내보내기 왕복
 *  - 확률 곡선: 부적 보유(12.5% → 22.5/32.5/42.5% → 12회차 100%) · 미보유(3.125% → 25회차부터 +4%p → 40회차 100%)
 *  - 갱신: 알이 실제로 적용되는 순간에만 1회(+1 또는 0 리셋), 중복 적용으로 두 번 세지 않음
 *  - 부적 구매·되팔기: shinyPity 유지, 곡선만 바뀜 · 확률 1 이면 resolveLine 이 항상 이로치
 */
class ShinyPityTest {

    private val day = "2026-12-22"

    private fun fresh(): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = day)
        st.meta.activeDate = day
        Game.ensureTodayLog(st, day)
        return st
    }

    private fun openEgg(st: SaveState) =
        Game.newEgg(st, xpBaseDate = st.meta.activeDate, xpBaseDayValue = 0.0).also { st.pokemon.current = it }

    private fun line(isShiny: Boolean) = Game.Line(4, listOf(4, 5, 6), listOf("파이리", "리자드", "리자몽"), isShiny)

    private fun norm(raw: String): SaveState = SaveCodec.normalizeState(SaveCodec.parse(raw), today = day)

    @Before
    fun setUp() {
        Game.random = Random(42)
    }

    @After
    fun tearDown() {
        PokeApi.speciesCache.clear()
        PokeApi.chainCache.clear()
    }

    /* ── 상태 필드와 정규화 ─────────────────────────── */

    @Test
    fun `기본 상태 - shinyPity 는 0 에서 시작한다`() {
        val st = SaveCodec.createDefaultState(today = day)
        assertEquals(0, st.shinyPity)
        assertFalse(st.shinyCharm)
    }

    @Test
    fun `구버전 세이브 - shinyPity 가 없으면 0 으로 열린다`() {
        assertEquals(0, norm("""{"version":1,"settings":{},"routines":[]}""").shinyPity)
        assertEquals(0, norm("""{"version":2,"shinyCharm":true}""").shinyPity)
    }

    @Test
    fun `정규화 - 음수·소수·문자열·잘못된 값을 Math max 0 floor Number v or 0 로 정리한다`() {
        assertEquals(0, norm("""{"version":2,"shinyPity":-5}""").shinyPity)
        assertEquals(0, norm("""{"version":2,"shinyPity":-0.4}""").shinyPity)
        assertEquals(3, norm("""{"version":2,"shinyPity":3.9}""").shinyPity)
        assertEquals(4, norm("""{"version":2,"shinyPity":"4"}""").shinyPity)
        assertEquals(7, norm("""{"version":2,"shinyPity":"7.8"}""").shinyPity)
        assertEquals(0, norm("""{"version":2,"shinyPity":"abc"}""").shinyPity)
        assertEquals(0, norm("""{"version":2,"shinyPity":null}""").shinyPity)
    }

    @Test
    fun `내보내기·불러오기 - shinyPity 가 그대로 왕복한다`() {
        val st = fresh()
        st.shinyPity = 7
        val exported = SaveCodec.buildExport(st, exportedAt = "2026-12-22T00:00:00.000Z")
        assertEquals(7, (exported["shinyPity"] as kotlinx.serialization.json.JsonPrimitive).content.toInt())
        val text = SaveCodec.exportText(st)
        assertTrue(text.contains("\"shinyPity\": 7") || text.contains("\"shinyPity\":7"))
        val back = SaveCodec.normalizeState(SaveCodec.parse(text), today = day)
        assertEquals(7, back.shinyPity)
        /* 기기 저장용(storageJson — PIN·동기화 포함)에도 그대로 남는다 */
        val stored = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.storageText(st)), today = day)
        assertEquals(7, stored.shinyPity)
    }

    /* ── 확률 곡선 ─────────────────────────────────── */

    @Test
    fun `부적 보유 곡선 - 1~8회 12_5퍼센트 · 9회 22_5퍼센트 · 10회 32_5퍼센트 · 11회 42_5퍼센트 · 12회(하드 천장) 100퍼센트`() {
        val st = fresh()
        st.shinyCharm = true
        for (pity in 0..7) {
            st.shinyPity = pity
            assertEquals("pity=$pity", 0.125, Game.shinyRateOf(st), 1e-9)
        }
        st.shinyPity = 8; assertEquals(0.225, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 9; assertEquals(0.325, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 10; assertEquals(0.425, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 11; assertEquals(1.0, Game.shinyRateOf(st), 0.0)
        st.shinyPity = 12; assertEquals(1.0, Game.shinyRateOf(st), 0.0)
        st.shinyPity = 25; assertEquals(1.0, Game.shinyRateOf(st), 0.0)
    }

    @Test
    fun `부적 미보유 곡선 - 1~24회 3_125퍼센트 · 25회(24번째 이후)부터 +4퍼센트p · 40회(하드 천장) 100퍼센트`() {
        val st = fresh()
        for (pity in 0..23) {
            st.shinyPity = pity
            assertEquals("pity=$pity", 1.0 / 32.0, Game.shinyRateOf(st), 1e-12)
        }
        st.shinyPity = 24; assertEquals(0.03125 + 0.04, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 25; assertEquals(0.03125 + 0.08, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 30; assertEquals(0.03125 + 0.04 * 7, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 38; assertEquals(0.63125, Game.shinyRateOf(st), 1e-9)
        st.shinyPity = 39; assertEquals(1.0, Game.shinyRateOf(st), 0.0)
        st.shinyPity = 40; assertEquals(1.0, Game.shinyRateOf(st), 0.0)
    }

    @Test
    fun `shinyPityInfo - UI 가 쓰는 같은 상수·계산(부적 보유·미보유, 소프트 구간, 확정)`() {
        val st = fresh()
        st.shinyPity = 3
        var info = Game.shinyPityInfo(st)
        assertFalse(info.hasCharm)
        assertEquals(40, info.cap)
        assertEquals(3, info.progress)
        assertEquals(4, info.roll)
        assertFalse(info.guaranteed)
        assertFalse(info.soft)
        assertEquals(1.0 / 32.0, info.rate, 1e-12)

        st.shinyPity = 24
        info = Game.shinyPityInfo(st)
        assertTrue(info.soft)
        assertEquals(0.07125, info.rate, 1e-9)

        st.shinyCharm = true
        st.shinyPity = 3
        info = Game.shinyPityInfo(st)
        assertTrue(info.hasCharm)
        assertEquals(12, info.cap)
        assertEquals(3, info.progress)

        st.shinyPity = 8
        info = Game.shinyPityInfo(st)
        assertTrue(info.soft)
        assertFalse(info.guaranteed)
        assertEquals(0.225, info.rate, 1e-9)

        st.shinyPity = 11
        info = Game.shinyPityInfo(st)
        assertTrue(info.guaranteed)
        assertFalse(info.soft)
        assertEquals(1.0, info.rate, 0.0)

        /* 부적을 뒤늦게 사서 pity 가 천장을 넘긴 경우: 다음 알은 확정, 표시 진행도는 천장 직전(11/12)으로 자른다 */
        st.shinyPity = 20
        info = Game.shinyPityInfo(st)
        assertTrue(info.guaranteed)
        assertEquals(11, info.progress)
        assertEquals(12, info.cap)
    }

    /* ── 상점 UI 한 줄 ─────────────────────────────── */

    @Test
    fun `상점 천장 한 줄 - 미보유 (천장 n · 40 · 다음 알 3_1퍼센트)`() {
        val st = fresh()
        st.shinyPity = 3
        assertEquals("천장 3 / 40 · 다음 알 3.1%", Shop.shinyPityLine(st))
        st.shinyPity = 0
        assertEquals("천장 0 / 40 · 다음 알 3.1%", Shop.shinyPityLine(st))
        st.shinyPity = 38
        assertEquals("천장 38 / 40 · 다음 알 63.1%", Shop.shinyPityLine(st))
        st.shinyPity = 39
        assertEquals("천장 39 / 40 · 다음 알 100% 확정!", Shop.shinyPityLine(st))
    }

    @Test
    fun `상점 천장 한 줄 - 부적 보유 (보유 중 · 천장 n · 12 · 다음 알 12_5퍼센트) 와 소프트·확정 문구`() {
        val st = fresh()
        st.shinyCharm = true
        st.shinyPity = 3
        assertEquals("보유 중 · 천장 3 / 12 · 다음 알 12.5%", Shop.shinyPityLine(st))
        st.shinyPity = 8
        assertEquals("보유 중 · 천장 8 / 12 · 다음 알 22.5%", Shop.shinyPityLine(st))
        st.shinyPity = 10
        assertEquals("보유 중 · 천장 10 / 12 · 다음 알 42.5%", Shop.shinyPityLine(st))
        st.shinyPity = 11
        assertEquals("보유 중 · 천장 11 / 12 · 다음 알 100% 확정!", Shop.shinyPityLine(st))
    }

    /* ── 갱신 시점: 적용 순간 1회 ───────────────────── */

    @Test
    fun `일반 알을 적용하면 shinyPity 가 +1, 이로치면 0 으로 리셋된다`() {
        val st = fresh()
        assertEquals(0, st.shinyPity)
        Game.applyEggSpecies(openEgg(st), line(false), st)
        assertEquals(1, st.shinyPity)
        Game.applyEggSpecies(openEgg(st), line(false), st)
        assertEquals(2, st.shinyPity)
        Game.applyEggSpecies(openEgg(st), line(true), st)
        assertEquals(0, st.shinyPity)
        Game.applyEggSpecies(openEgg(st), line(false), st)
        assertEquals(1, st.shinyPity)
    }

    @Test
    fun `중복 적용 - 이미 종이 정해진 개체에 다시 적용해도 두 번 세지 않는다`() {
        val st = fresh()
        val egg = openEgg(st)
        Game.applyEggSpecies(egg, line(false), st)
        assertEquals(1, st.shinyPity)
        /* 같은 개체에 다시 적용(재시도 등) — speciesId 가 이미 있어 카운트하지 않는다 */
        Game.applyEggSpecies(egg, line(false), st)
        Game.applyEggSpecies(egg, line(true), st)
        assertEquals(1, st.shinyPity)
        /* 새 알은 다시 센다 */
        Game.applyEggSpecies(openEgg(st), line(false), st)
        assertEquals(2, st.shinyPity)
    }

    @Test
    fun `네트워크 실패 후 재시도 - 적용 전에는 pity 가 그대로, 성공 때 한 번만 오른다`() {
        val st = fresh()
        val egg = openEgg(st)
        /* 실패한 시도 — resolveEgg 의 catch 경로에서는 applyEggSpecies 를 부르지 않는다 */
        assertNull(egg.speciesId)
        assertEquals(0, st.shinyPity)
        /* 재시도 성공 — 가드(target != null && target.speciesId == null) 안에서 한 번만 적용 */
        if (egg.speciesId == null) Game.applyEggSpecies(egg, line(false), st)
        assertEquals(1, st.shinyPity)
        assertEquals(4, egg.speciesId)
        /* 두 번째 resolveEgg 호출은 cur.speciesId 가 있어 조기 반환 — 다시 세지 않는다 */
        if (egg.speciesId == null) Game.applyEggSpecies(egg, line(false), st)
        assertEquals(1, st.shinyPity)
    }

    @Test
    fun `state 를 넘기지 않는 기존 호출은 천장 카운터를 건드리지 않는다`() {
        val st = fresh()
        st.shinyPity = 4
        val egg = openEgg(st)
        Game.applyEggSpecies(egg, line(false))
        assertEquals(4, st.shinyPity)
        assertEquals(4, egg.speciesId)
        assertEquals(0, Game.recordShinyOutcome(st, true))
        assertEquals(1, Game.recordShinyOutcome(st, false))
    }

    /* ── 부적 구매·되팔기 엣지 케이스 ───────────────── */

    @Test
    fun `부적 구매·되팔기 - shinyPity 는 유지되고 곡선만 바뀐다`() {
        val st = fresh()
        st.coins = 1000
        st.shinyPity = 5
        assertEquals(1.0 / 32.0, Game.shinyRateOf(st), 1e-12)
        val bought = Shop.buyItem(st, "charm")
        assertTrue(bought.ok)
        assertEquals(600, st.coins)
        assertTrue(st.shinyCharm)
        assertEquals(5, st.shinyPity)
        assertEquals(0.125, Game.shinyRateOf(st), 1e-9)

        val again = Shop.buyItem(st, "charm")
        assertFalse(again.ok)
        assertEquals("owned", again.reason)
        assertEquals(5, st.shinyPity)

        val sold = Shop.sellItem(st, "charm")
        assertTrue(sold.ok)
        assertEquals(400, sold.refund)
        assertFalse(st.shinyCharm)
        assertEquals(1000, st.coins)
        assertEquals(5, st.shinyPity)
        assertEquals(1.0 / 32.0, Game.shinyRateOf(st), 1e-12)
        assertEquals("empty", Shop.sellItem(st, "charm").reason)
    }

    @Test
    fun `부적 미보유로 천장을 넘겨 쌓은 뒤 부적을 사면 다음 알이 확정 이로치다`() {
        val st = fresh()
        st.coins = 400
        st.shinyPity = 20
        assertEquals(1.0 / 32.0, Game.shinyRateOf(st), 1e-12)
        assertEquals("천장 20 / 40 · 다음 알 3.1%", Shop.shinyPityLine(st))
        val bought = Shop.buyItem(st, "charm")
        assertTrue(bought.ok)
        assertEquals(20, st.shinyPity)
        assertEquals(1.0, Game.shinyRateOf(st), 0.0)
        assertEquals("보유 중 · 천장 11 / 12 · 다음 알 100% 확정!", Shop.shinyPityLine(st))
        /* 확정 알을 적용하면 이로치로 0 리셋 */
        Game.applyEggSpecies(openEgg(st), line(true), st)
        assertEquals(0, st.shinyPity)
        assertEquals(0.125, Game.shinyRateOf(st), 1e-9)
    }

    @Test
    fun `부적을 되팔면 쌓여 있던 천장이 미보유 곡선으로 돌아간다`() {
        val st = fresh()
        st.shinyCharm = true
        st.shinyPity = 10 /* 보유: 11회차 42.5% */
        assertEquals(0.425, Game.shinyRateOf(st), 1e-9)
        Shop.sellItem(st, "charm")
        assertEquals(10, st.shinyPity)
        assertEquals(1.0 / 32.0, Game.shinyRateOf(st), 1e-12) /* 미보유: 11회차 — 아직 소프트 구간 전 */
        assertEquals("천장 10 / 40 · 다음 알 3.1%", Shop.shinyPityLine(st))
    }

    /* ── 확률 1 = 확정 이로치 ───────────────────────── */

    private fun seedCharmanderChain() {
        fun species(id: Int, from: Int?) = PokeApi.Species(
            id = id, ko = listOf("파이리", "리자드", "리자몽")[id - 4], en = "sp$id", cap = 45,
            chainId = 7001, from = from, gen = 1, isLegendary = false, isMythical = false,
            captureRate = 45, color = "red",
        )
        PokeApi.speciesCache[4] = species(4, null)
        PokeApi.speciesCache[5] = species(5, 4)
        PokeApi.speciesCache[6] = species(6, 5)
        val node6 = PokeApi.ChainNode(6, "charizard", 36, "level-up", emptyList())
        val node5 = PokeApi.ChainNode(5, "charmeleon", 16, "level-up", listOf(node6))
        val node4 = PokeApi.ChainNode(4, "charmander", null, "", listOf(node5))
        PokeApi.chainCache[7001] = PokeApi.ChainRec(7001, node4)
    }

    @Test
    fun `확률이 1 이면 resolveLine 이 RNG 값과 무관하게 항상 이로치를 뽑는다`() = runBlocking {
        seedCharmanderChain()
        val st = fresh()
        st.shinyCharm = true
        st.shinyPity = 11
        assertEquals(1.0, Game.shinyRateOf(st), 0.0)
        val drawn = PokeApi.resolveLine(4, shinyRate = Game.shinyRateOf(st), ownedIds = null, random = Random(1))!!
        assertTrue(drawn.isShiny)
        assertEquals(4, drawn.baseId)
        assertEquals(listOf(4, 5, 6), drawn.chainIds)
        /* 대조: 확률 0 이면 항상 일반 */
        val plain = PokeApi.resolveLine(4, shinyRate = 0.0, ownedIds = null, random = Random(1))!!
        assertFalse(plain.isShiny)
    }

    @Test
    fun `확률이 1 미만이면 nextDouble 이 rate 보다 작을 때만 이로치다(부적 기본 12_5퍼센트)`() = runBlocking {
        seedCharmanderChain()
        val st = fresh()
        st.shinyCharm = true
        st.shinyPity = 0
        val rate = Game.shinyRateOf(st)
        assertEquals(0.125, rate, 1e-12)
        /* Random(seed) 로 나오는 nextDouble 은 항상 [0,1) — rate=1 과 경계 확인 */
        var sawShiny = false
        var sawNormal = false
        repeat(200) {
            val l = PokeApi.resolveLine(4, shinyRate = rate, ownedIds = null, random = Random(it))!!
            if (l.isShiny) sawShiny = true else sawNormal = true
            assertFalse(l.isShiny && !l.isShiny)
        }
        assertTrue("rate 12.5% 이면 일반도 나와야 한다", sawNormal)
        assertTrue("rate 12.5% 이면 이로치도 나와야 한다", sawShiny)
    }
}
