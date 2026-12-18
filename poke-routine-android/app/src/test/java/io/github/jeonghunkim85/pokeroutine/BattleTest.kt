package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.BattleRecent
import io.github.jeonghunkim85.pokeroutine.data.BattleSchema
import io.github.jeonghunkim85.pokeroutine.data.BattleSettings
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Battle
import io.github.jeonghunkim85.pokeroutine.game.BattleData
import io.github.jeonghunkim85.pokeroutine.game.BaseStats
import io.github.jeonghunkim85.pokeroutine.game.MoveEffect
import io.github.jeonghunkim85.pokeroutine.game.MoveRec
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.History
import io.github.jeonghunkim85.pokeroutine.game.OpponentMon
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * ⚔️ 배틀 규칙·데이터·보상·세이브 단위 테스트 — 웹앱 `poke-routine/test/battle.test.mjs` 의 핵심 케이스를 그대로 옮겼다.
 * 같은 번들(`assets/battle-data.json`)·같은 수식·같은 기본값인지 JVM 에서 확인한다.
 */
class BattleTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun loadBundle() {
            assertTrue("assets/battle-data.json 을 찾지 못했습니다", BattleData.ensureForTest())
        }
    }

    private fun bundle() = BattleData.get()

    /* ── 도우미 ─────────────────────────────────────── */
    private fun listRng(values: List<Double>, fallback: Double = 0.5): () -> Double {
        val q = ArrayDeque(values)
        return { if (q.isNotEmpty()) q.removeFirst() else fallback }
    }

    private val BASE = BaseStats(80, 80, 80, 80, 80, 80)

    private fun myMon(
        key: String = "k1",
        speciesId: Int = 1,
        name: String = "테스트몬",
        types: List<String> = listOf("normal"),
        base: BaseStats = BASE,
        moves: List<String> = listOf("tackle"),
        rarity: String = "common",
        isShiny: Boolean = false,
        nature: String = "성실",
    ): Battle.BattleMon {
        val entry = DexEntry().apply {
            this.key = key
            this.speciesId = speciesId
            this.name = name
            this.isShiny = isShiny
            this.nature = nature
        }
        val info = Battle.MonInfo(id = speciesId, types = types, stats = base, moves4 = moves, rarity = rarity, fallback = false)
        return Battle.buildMyMon(entry, info)
    }

    private fun oppPreset(
        id: Int = 1,
        name: String = "상대몬",
        types: List<String> = listOf("normal"),
        base: BaseStats = BASE,
        nature: String = "성실",
        rarity: String = "common",
        moves: List<String> = listOf("tackle"),
    ) = OpponentMon(id, name, types, base, nature, rarity, moves, null)

    private fun mkBattle(
        myMons: List<Battle.BattleMon>,
        oppPresets: List<OpponentMon>,
        tier: String = "gym",
    ): Battle.Session = Battle.createBattle(tier = tier, myMons = myMons, oppPreset = oppPresets, dateKey = "2026-12-18", rng = { 0.5 })

    private fun freshState(date: String = "2026-12-18"): SaveState {
        val st = SaveCodec.createDefaultState(today = date)
        st.meta.activeDate = date
        st.battle.date = date
        Game.ensureTodayLog(st, date)
        return st
    }

    private fun checkAll(st: SaveState, status: String = "done") {
        val log = st.dailyLogs[st.meta.activeDate]!!
        for (it in log.items) it.status = status
    }

    private fun testMon(
        types: List<String> = listOf("water", "flying"),
        stats: BaseStats = BaseStats(270, 153, 104, 76, 127, 117),
        status: String? = null,
    ): Battle.BattleMon = Battle.BattleMon(
        key = "t", speciesId = 1, name = "테스트", isShiny = false, isOpponent = false,
        types = types, nature = "성실", rarity = "common", stats = stats,
        maxHp = stats.hp, hp = stats.hp, moves = mutableListOf(), ranks = Battle.zeroRanks(), status = status,
    )

    private fun pools(): JsonObject =
        Json.parseToJsonElement(javaClass.classLoader!!.getResource("fixtures/battle-pools.json")!!.readText()).jsonObject

    private fun poolStats(o: JsonObject): BaseStats {
        val s = o["stats"]!!.jsonObject
        return BaseStats(
            s["hp"].toString().toInt(), s["atk"].toString().toInt(), s["def"].toString().toInt(),
            s["spa"].toString().toInt(), s["spd"].toString().toInt(), s["spe"].toString().toInt(),
        )
    }

    private fun poolList(o: JsonObject): List<String> = o["pool"]!!.let { el ->
        (el as kotlinx.serialization.json.JsonArray).map { it.toString().trim('"') }
    }

    /* ── 1. 번들 ────────────────────────────────────── */
    @Test
    fun `번들 - 기술 938종과 필수 필드, 체크섬`() {
        val d = bundle()
        assertEquals(938, d.moves.size)
        for ((n, m) in d.moves) {
            assertEquals(n, m.n)
            assertTrue("$n 한글명", m.k.isNotEmpty())
            if (!Battle.TYPES.contains(m.t)) {
                assertEquals("$n 알 수 없는 타입 ${m.t}", "shadow", m.t)
                assertEquals(1.0, Battle.typeMult(m.t, "normal"), 0.0)
                assertFalse("$n 섀도 기술은 선별 금지", Battle.selectMoves4(listOf(n), listOf("normal"), BASE).contains(n))
            }
            assertTrue("$n 분류 ${m.c}", m.c == "physical" || m.c == "special" || m.c == "status")
            assertTrue("$n pp", m.pp > 0)
            if (m.c == "status" && m.e != null) {
                assertTrue("$n e 모양", m.e!!.heal != null || m.e!!.boost != null || m.e!!.ailment != null)
            }
            if (m.c != "status" && !(m.p > 0)) {
                assertFalse("$n 위력 없는 공격기는 선별 금지", Battle.selectMoves4(listOf(n), listOf("normal"), BASE).contains(n))
            }
        }
        for (n in listOf(
            "swords-dance", "dragon-dance", "calm-mind", "nasty-plot", "iron-defense", "agility", "recover", "roost",
            "will-o-wisp", "toxic", "thunder-wave", "hypnosis", "sleep-powder", "spore",
        )) {
            assertNotNull("$n 에 효과가 있어야 한다", d.moves[n]?.e)
        }
        assertEquals("burn", d.moves["will-o-wisp"]!!.e!!.ailment)
        assertEquals(mapOf("atk" to 2), d.moves["swords-dance"]!!.e!!.boost)
        assertEquals(50, d.moves["recover"]!!.e!!.heal)
        assertEquals("10만볼트", d.moves["thunderbolt"]!!.k)
        assertEquals(40, d.moves["tackle"]!!.p)
        assertTrue(d.checksum.matches(Regex("^sha256:[0-9a-f]{64}$")))
        assertEquals("sha256:63e4a35f77fa430ab444a96c7bfa9039ba5820b41a25458053a15ad0425678b0", d.checksum)
    }

    @Test
    fun `번들 - 18x18 상성표가 기획서 표와 정확히 같다`() {
        val ref = mapOf(
            "normal" to mapOf("rock" to 0.5, "steel" to 0.5, "ghost" to 0.0),
            "fire" to mapOf("grass" to 2.0, "ice" to 2.0, "bug" to 2.0, "steel" to 2.0, "fire" to 0.5, "water" to 0.5, "rock" to 0.5, "dragon" to 0.5),
            "water" to mapOf("fire" to 2.0, "ground" to 2.0, "rock" to 2.0, "water" to 0.5, "grass" to 0.5, "dragon" to 0.5),
            "electric" to mapOf("water" to 2.0, "flying" to 2.0, "electric" to 0.5, "grass" to 0.5, "dragon" to 0.5, "ground" to 0.0),
            "grass" to mapOf("water" to 2.0, "ground" to 2.0, "rock" to 2.0, "fire" to 0.5, "grass" to 0.5, "poison" to 0.5, "flying" to 0.5, "bug" to 0.5, "dragon" to 0.5, "steel" to 0.5),
            "ice" to mapOf("grass" to 2.0, "ground" to 2.0, "flying" to 2.0, "dragon" to 2.0, "fire" to 0.5, "water" to 0.5, "ice" to 0.5, "steel" to 0.5),
            "fighting" to mapOf("normal" to 2.0, "ice" to 2.0, "rock" to 2.0, "dark" to 2.0, "steel" to 2.0, "poison" to 0.5, "flying" to 0.5, "psychic" to 0.5, "bug" to 0.5, "fairy" to 0.5, "ghost" to 0.0),
            "poison" to mapOf("grass" to 2.0, "fairy" to 2.0, "poison" to 0.5, "ground" to 0.5, "rock" to 0.5, "ghost" to 0.5, "steel" to 0.0),
            "ground" to mapOf("fire" to 2.0, "electric" to 2.0, "poison" to 2.0, "rock" to 2.0, "steel" to 2.0, "grass" to 0.5, "bug" to 0.5, "flying" to 0.0),
            "flying" to mapOf("grass" to 2.0, "fighting" to 2.0, "bug" to 2.0, "electric" to 0.5, "rock" to 0.5, "steel" to 0.5),
            "psychic" to mapOf("fighting" to 2.0, "poison" to 2.0, "psychic" to 0.5, "steel" to 0.5, "dark" to 0.0),
            "bug" to mapOf("grass" to 2.0, "psychic" to 2.0, "dark" to 2.0, "fire" to 0.5, "fighting" to 0.5, "poison" to 0.5, "flying" to 0.5, "ghost" to 0.5, "steel" to 0.5, "fairy" to 0.5),
            "rock" to mapOf("fire" to 2.0, "ice" to 2.0, "flying" to 2.0, "bug" to 2.0, "fighting" to 0.5, "ground" to 0.5, "steel" to 0.5),
            "ghost" to mapOf("psychic" to 2.0, "ghost" to 2.0, "dark" to 0.5, "normal" to 0.0),
            "dragon" to mapOf("dragon" to 2.0, "steel" to 0.5, "fairy" to 0.0),
            "dark" to mapOf("psychic" to 2.0, "ghost" to 2.0, "fighting" to 0.5, "dark" to 0.5, "fairy" to 0.5),
            "steel" to mapOf("ice" to 2.0, "rock" to 2.0, "fairy" to 2.0, "fire" to 0.5, "water" to 0.5, "electric" to 0.5, "steel" to 0.5),
            "fairy" to mapOf("fighting" to 2.0, "dragon" to 2.0, "dark" to 2.0, "fire" to 0.5, "poison" to 0.5, "steel" to 0.5),
        )
        var cells = 0
        for (atk in Battle.TYPES) for (def in Battle.TYPES) {
            val expect = ref[atk]?.get(def) ?: 1.0
            assertEquals("$atk → $def", expect, Battle.typeMult(atk, def), 0.0)
            cells += 1
        }
        assertEquals(324, cells)
    }

    @Test
    fun `번들 - 폴백 기술과 상대 프리셋이 모두 실데이터`() {
        val d = bundle()
        for (ty in Battle.TYPES) {
            val name = d.fallback[ty]
            assertNotNull("fallback $ty", name)
            val m = d.moves[name]
            assertNotNull("fallback $ty move", m)
            assertFalse(d.moves[name]!!.c == "status")
            assertTrue(d.moves[name]!!.p > 0)
        }
        assertEquals(4, d.gyms.size)
        assertEquals(listOf("fire", "grass", "water", "psychic"), d.gyms.map { it.badge })
        for (g in d.gyms) {
            assertEquals(3, g.party.size)
            assertTrue(g.name.isNotEmpty() && g.badgeName.isNotEmpty())
        }
        assertEquals(6, d.champion.party.size)
        assertEquals(4, d.practice.size)
        val all = d.gyms.flatMap { it.party } + d.champion.party + d.practice.flatMap { it.party }
        for (p in all) {
            assertTrue(p.name, p.id > 0 && p.name.isNotEmpty())
            assertTrue("${p.name} types", p.types.isNotEmpty() && p.types.all { Battle.TYPES.contains(it) })
            for (k in listOf("hp", "atk", "def", "spa", "spd", "spe")) {
                val v = when (k) {
                    "hp" -> p.stats.hp; "atk" -> p.stats.atk; "def" -> p.stats.def
                    "spa" -> p.stats.spa; "spd" -> p.stats.spd; else -> p.stats.spe
                }
                assertTrue("${p.name} $k", v > 0)
            }
            assertTrue("${p.name} nature ${p.nature}", Battle.NATURE_TABLE.containsKey(p.nature))
            assertTrue("${p.name} rarity ${p.rarity}", Battle.RARITY_MULT.containsKey(p.rarity))
            assertEquals("${p.name} moves 4", 4, p.moves.size)
            assertEquals(4, p.moves.distinct().size)
            for (m in p.moves) assertNotNull("${p.name} move $m", d.moves[m])
        }
        val zard = d.champion.party.first { it.id == 6 }
        assertEquals(BaseStats(78, 84, 78, 109, 85, 100).toString(), zard.stats.toString())
        assertEquals(160, d.champion.party.first { it.id == 143 }.stats.hp)
    }

    /* ── 2. 스탯·성격·등급 ──────────────────────────── */
    @Test
    fun `스탯 - 기획서 예시 6마리 최종 스탯과 정확히 일치`() {
        val base = mapOf(
            "gyarados" to BaseStats(95, 125, 79, 60, 100, 81),
            "gengar" to BaseStats(60, 65, 60, 130, 75, 110),
            "dragonair" to BaseStats(61, 84, 65, 70, 70, 70),
            "pikachu" to BaseStats(35, 55, 40, 50, 50, 90),
            "arcanine" to BaseStats(90, 110, 80, 100, 80, 95),
            "arbok" to BaseStats(60, 95, 69, 65, 79, 80),
        )
        val rows = listOf(
            Triple("gyarados", "명랑", "rare") to BaseStats(270, 153, 104, 76, 127, 117),
            Triple("gengar", "조심", "rare") to BaseStats(214, 80, 84, 174, 100, 137),
            Triple("dragonair", "고집", "rare") to BaseStats(216, 120, 90, 85, 95, 95),
            Triple("pikachu", "성실", "common") to BaseStats(165, 75, 60, 70, 70, 110),
            Triple("arcanine", "용감", "uncommon") to BaseStats(254, 147, 103, 123, 103, 106),
            Triple("arbok", "장난", "common") to BaseStats(202, 126, 80, 85, 99, 100),
        )
        for ((k, expected) in rows) {
            val (n, nat, rar) = k
            val got = Battle.buildStats(base[n]!!, nat, rar)
            assertEquals(n, expected.toString(), got.toString())
        }
    }

    @Test
    fun `성격 - 25종이 5x5 격자와 무보정 5종을 채운다`() {
        val names = Battle.NATURE_TABLE.keys.toList()
        assertEquals(25, names.size)
        assertEquals(Game.NATURES.sorted(), names.sorted())
        val upCount = mutableMapOf("atk" to 0, "def" to 0, "spa" to 0, "spd" to 0, "spe" to 0)
        val downCount = mutableMapOf("atk" to 0, "def" to 0, "spa" to 0, "spd" to 0, "spe" to 0)
        var neutral = 0
        for (n in names) {
            val mods = Battle.natureMods(n)
            val up = Battle.STAT_KEYS.filter { mods[it] == 1.1 }
            val down = Battle.STAT_KEYS.filter { mods[it] == 0.9 }
            if (up.isEmpty() && down.isEmpty()) neutral += 1
            else {
                assertEquals("$n 상승", 1, up.size)
                assertEquals("$n 하락", 1, down.size)
                assertTrue(up[0] != down[0])
                upCount[up[0]] = upCount.getValue(up[0]) + 1
                downCount[down[0]] = downCount.getValue(down[0]) + 1
            }
        }
        assertEquals(5, neutral)
        for (k in Battle.STAT_KEYS) {
            assertEquals("$k 상승 4", 4, upCount[k])
            assertEquals("$k 하락 4", 4, downCount[k])
        }
        assertEquals(Battle.buildStats(BASE, "용감", "common").hp, Battle.buildStats(BASE, "성실", "common").hp)
        assertEquals("스피드↑ 특수공격↓", Battle.natureEffectText("명랑"))
        assertEquals("무보정", Battle.natureEffectText("성실"))
    }

    @Test
    fun `등급 - 5종 배율과 내림 순서(HP x1만5 포함)`() {
        assertEquals(
            mapOf("common" to 1.00, "uncommon" to 1.03, "rare" to 1.06, "legendary" to 1.09, "mythical" to 1.12),
            Battle.RARITY_MULT,
        )
        val b = BaseStats(95, 125, 79, 60, 100, 81)
        assertEquals(255, Battle.buildStats(b, "성실", "common").hp)
        assertEquals(262, Battle.buildStats(b, "성실", "uncommon").hp)
        assertEquals(270, Battle.buildStats(b, "성실", "rare").hp)
        assertEquals(277, Battle.buildStats(b, "성실", "legendary").hp)
        assertEquals(285, Battle.buildStats(b, "성실", "mythical").hp)
        assertEquals(153, Battle.buildStats(b, "성실", "rare").atk)
        val tiny = Battle.buildStats(BaseStats(1, 1, 1, 1, 1, 1), "성실", "common")
        for (k in Battle.ALL_STATS) {
            val v = when (k) {
                "hp" -> tiny.hp; "atk" -> tiny.atk; "def" -> tiny.def; "spa" -> tiny.spa; "spd" -> tiny.spd; else -> tiny.spe
            }
            assertTrue(k, v >= 1)
        }
    }

    /* ── 3. 상성·자속·배지 ──────────────────────────── */
    @Test
    fun `상성 - 복합 타입 곱연산과 상성 배지 문구`() {
        assertEquals(4.0, Battle.effAgainst("ice", listOf("dragon", "flying")), 0.0)
        assertEquals(0.0, Battle.effAgainst("electric", listOf("ground")), 0.0)
        assertEquals(0.0, Battle.effAgainst("ghost", listOf("normal")), 0.0)
        assertEquals(2.0, Battle.effAgainst("water", listOf("fire")), 0.0)
        assertEquals(0.5, Battle.effAgainst("water", listOf("grass", "poison")), 0.0)
        assertEquals(1.0, Battle.effAgainst("electric", listOf("dragon", "flying")), 0.0)
        assertEquals(4.0, Battle.effAgainst("fire", listOf("grass", "steel")), 0.0)
        assertEquals(0.25, Battle.effAgainst("grass", listOf("fire", "flying")), 0.0)
        assertEquals(0.25, Battle.effAgainst("normal", listOf("rock", "steel")), 0.0)
        assertEquals(
            listOf("💥 효과 굉장! ×4", "🎯 효과 굉장! ×2", "➖ 보통 ×1", "🛡️ 효과 별로 ×0.5", "🛡️ 효과 별로 ×0.25", "🚫 효과 없음 ×0"),
            listOf(4.0, 2.0, 1.0, 0.5, 0.25, 0.0).map { Battle.effBadge(it).text },
        )
        assertEquals("✨ 변화 기술", Battle.effBadge(1.0, status = true).text)
        assertEquals("great", Battle.effBadge(2.0).key)
        assertEquals("none", Battle.effBadge(0.0).key)
    }

    /* ── 4. 데미지 ──────────────────────────────────── */
    @Test
    fun `데미지 - 기획서 예시 얼음엄니 49와 98, 아쿠아테일 67과 50`() {
        val gy = testMon()
        val venu = testMon(types = listOf("grass", "poison"), stats = BaseStats(210, 100, 93, 120, 100, 80))
        val ice = Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        assertEquals(49, ice.base)
        assertEquals(2.0, ice.eff, 0.0)
        assertEquals(1.0, ice.stab, 0.0)
        assertEquals(98, ice.dmg)
        assertEquals("🎯 효과 굉장! ×2", ice.badge.text)
        val aqua = Battle.calcDamage(gy, venu, bundle().moves["aqua-tail"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        assertEquals(67, aqua.base)
        assertEquals(1.5, aqua.stab, 0.0)
        assertEquals(0.5, aqua.eff, 0.0)
        assertEquals(50, aqua.dmg)
        assertEquals("🛡️ 효과 별로 ×0.5", aqua.badge.text)
        val zero = Battle.calcDamage(gy, testMon(types = listOf("ground"), stats = BaseStats(210, 100, 93, 120, 100, 80)), bundle().moves["thunderbolt"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        assertEquals(0, zero.dmg)
        assertEquals(0.0, zero.eff, 0.0)
    }

    @Test
    fun `데미지 - 난수 16단계와 급소 1할24 x1만5, 화상 물리 x0만5`() {
        val gy = testMon()
        val venu = testMon(types = listOf("grass", "poison"), stats = BaseStats(210, 100, 93, 120, 100, 80))
        val rolls = HashSet<Double>()
        for (i in 0 until 16) {
            val r = Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], listRng(listOf(i / 16.0, 0.9)))
            if (!r.crit) rolls.add(r.roll) else rolls.add(Math.round(r.roll * 100) / 100.0)
        }
        assertEquals(16, rolls.size)
        assertTrue(rolls.min() >= 0.85 && rolls.max() <= 1.0)
        val noCrit = Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        val crit = Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = true))
        assertEquals(Math.floor(noCrit.dmg * 1.5).toInt(), crit.dmg)
        assertTrue(Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], listRng(listOf(0.5, (1.0 / 24) - 0.001))).crit)
        assertFalse(Battle.calcDamage(gy, venu, bundle().moves["ice-fang"], listRng(listOf(0.5, (1.0 / 24) + 0.001))).crit)
        val burned = testMon(status = "burn")
        val normal = Battle.calcDamage(burned, venu, bundle().moves["aqua-tail"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        val healthy = Battle.calcDamage(gy, venu, bundle().moves["aqua-tail"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        assertTrue(normal.dmg < healthy.dmg)
        assertEquals(153, Battle.statWithRank(burned, "atk"))
        val special = Battle.calcDamage(burned, venu, bundle().moves["hurricane"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        val specialHealthy = Battle.calcDamage(gy, venu, bundle().moves["hurricane"], { 0.0 }, Battle.DamageOpts(roll = 1.0, crit = false))
        assertEquals(specialHealthy.dmg, special.dmg)
    }

    @Test
    fun `랭크 - +1 x1만5, +2 x2, -1 x2할3, ±6 클램프`() {
        assertEquals(1.0, Battle.rankMult(0), 0.0)
        assertEquals(1.5, Battle.rankMult(1), 0.0)
        assertEquals(2.0, Battle.rankMult(2), 0.0)
        assertEquals(2.5, Battle.rankMult(3), 0.0)
        assertEquals(4.0, Battle.rankMult(6), 0.0)
        assertEquals(2.0 / 3.0, Battle.rankMult(-1), 1e-9)
        assertEquals(0.5, Battle.rankMult(-2), 0.0)
        assertEquals(0.25, Battle.rankMult(-6), 0.0)
        assertEquals(4.0, Battle.rankMult(99), 0.0)
        assertEquals(0.25, Battle.rankMult(-99), 0.0)
        val m = testMon()
        m.ranks["atk"] = 2
        assertEquals(306, Battle.statWithRank(m, "atk"))
        m.ranks["atk"] = -1
        assertEquals(102, Battle.statWithRank(m, "atk"))
    }

    /* ── 5. 순서 ────────────────────────────────────── */
    @Test
    fun `순서 - 교체 최우선, 선공도, 스피드, 동속 50퍼센트`() {
        val slow = myMon(name = "느린", speciesId = 1)
        val fast = myMon(name = "빠른", speciesId = 2)
        val opp = oppPreset(name = "상대", id = 3)
        slow.stats.spe = 50
        fast.stats.spe = 150
        opp.stats.spe = 100
        val b = Battle.createBattle(tier = "gym", myMons = listOf(slow), oppPreset = listOf(opp), dateKey = "2026-12-18", rng = { 0.5 })
        b.oppParty[0].stats.spe = 100
        val ord = Battle.orderActions(b, listOf(Battle.BattleAction("my", "move", 0), Battle.BattleAction("opp", "switch", to = 1)), { 0.5 })
        assertEquals("opp", ord[0].side)
        assertEquals("switch", ord[0].type)

        val bFast = Battle.createBattle(tier = "gym", myMons = listOf(myMon(name = "빠른", speciesId = 2).also { it.stats.spe = 150 }), oppPreset = listOf(oppPreset(name = "상대", id = 3).also { it.stats.spe = 100 }), dateKey = "2026-12-18", rng = { 0.5 })
        val ord2 = Battle.orderActions(bFast, listOf(Battle.BattleAction("my", "move", 0), Battle.BattleAction("opp", "move", 0)), { 0.5 })
        assertEquals("my", ord2[0].side)

        slow.stats.spe = 10
        slow.moves = mutableListOf(Battle.MoveSlot("quick-attack", 30, 30))
        b.oppParty[0].moves = mutableListOf(Battle.MoveSlot("tackle", 35, 35))
        val ord3 = Battle.orderActions(b, listOf(Battle.BattleAction("my", "move", 0), Battle.BattleAction("opp", "move", 0)), { 0.5 })
        assertEquals("my", ord3[0].side)

        val sameA = myMon(name = "A", speciesId = 4)
        val sameB = myMon(name = "B", speciesId = 5)
        val b2 = Battle.createBattle(tier = "gym", myMons = listOf(sameA), oppPreset = listOf(oppPreset(name = "B", id = 5)), dateKey = "2026-12-18", rng = { 0.5 })
        assertEquals("my", Battle.orderActions(b2, listOf(Battle.BattleAction("my", "move", 0), Battle.BattleAction("opp", "move", 0)), { 0.2 })[0].side)
        assertEquals("opp", Battle.orderActions(b2, listOf(Battle.BattleAction("my", "move", 0), Battle.BattleAction("opp", "move", 0)), { 0.8 })[0].side)
        sameA.status = "paralysis"
        assertEquals(Math.floor(sameA.stats.spe * 0.5).toInt(), Battle.effSpeed(sameA))
        sameA.status = null
        sameA.ranks["spe"] = 2
        assertEquals(sameA.stats.spe * 2, Battle.effSpeed(sameA))
    }

    /* ── 6. 전투 흐름 ───────────────────────────────── */
    @Test
    fun `교체 - 자발적 교체는 턴을 쓰고 새 파트너가 공격을 받는다, 랭크 초기화`() {
        val a = myMon(key = "a", name = "에이", speciesId = 1, base = BaseStats(200, 80, 120, 80, 80, 200), moves = listOf("tackle"))
        val c = myMon(key = "c", name = "씨", speciesId = 2, base = BaseStats(200, 80, 80, 80, 80, 10), moves = listOf("tackle"))
        val o = oppPreset(id = 3, name = "오", base = BaseStats(200, 80, 120, 80, 80, 50), moves = listOf("tackle"))
        val b = mkBattle(listOf(a, c), listOf(o), "gym")
        b.myActive = 0
        b.myParty[0].ranks["atk"] = 2
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val res = Battle.takeTurn(b, Battle.BattleAction("my", "switch", to = 1), { 0.5 })
        assertEquals(1, b.myActive)
        assertEquals(0, b.myParty[0].ranks["atk"])
        assertEquals(b.myParty[0].maxHp, b.myParty[0].hp)
        assertTrue(b.myParty[1].hp < b.myParty[1].maxHp)
        assertTrue(res.events.any { it.type == "switch" && it.side == "my" })
        assertFalse(res.events.any { it.type == "damage" && it.side == "opp" })
    }

    @Test
    fun `기절 - 다음 파트너 투입은 턴을 소비하지 않고 새 파트너는 그 턴에 움직이지 않는다`() {
        val weak = myMon(key = "w", name = "약한", speciesId = 1, base = BaseStats(5, 80, 5, 80, 80, 1), moves = listOf("tackle"))
        val reserve = myMon(key = "r", name = "예비", speciesId = 2, base = BaseStats(200, 80, 120, 80, 80, 5), moves = listOf("tackle"))
        val o = oppPreset(id = 3, name = "강한", base = BaseStats(200, 200, 120, 80, 80, 100), moves = listOf("tackle"))
        val b = mkBattle(listOf(weak, reserve), listOf(o), "gym")
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r = Battle.takeTurn(b, Battle.BattleAction("my", "move", index = 0), { 0.5 })
        assertTrue(b.myParty[0].fainted)
        assertEquals(1, b.myActive)
        assertTrue(r.events.any { it.type == "send" && it.side == "my" })
        assertEquals(b.oppParty[0].maxHp, b.oppParty[0].hp)
        assertFalse(b.ended)
        assertEquals(2, b.turn)
    }

    @Test
    fun `이로치 반짝 수호 - 한 판에 한 번 체력 1로 버틴다, 스탯 보너스 없음`() {
        val shiny = myMon(key = "s", name = "반짝", speciesId = 1, isShiny = true, base = BaseStats(200, 80, 10, 80, 80, 1), moves = listOf("splash"))
        val o = oppPreset(id = 3, name = "상대", base = BaseStats(200, 200, 120, 80, 80, 100), moves = listOf("tackle"))
        val b = mkBattle(listOf(shiny), listOf(o), "gym")
        assertEquals(Battle.buildStats(BaseStats(200, 80, 10, 80, 80, 1), "성실", "common").hp, b.myParty[0].stats.hp)
        b.myParty[0].hp = 1
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r1 = Battle.takeTurn(b, Battle.BattleAction("my", "move", index = 0), listRng(listOf(0.5, 0.99, 0.99, 0.99), 0.99))
        assertTrue(r1.events.any { it.type == "guard" })
        assertEquals(1, b.myParty[0].hp)
        assertTrue(b.myParty[0].guardUsed)
        assertFalse(b.ended)
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r2 = Battle.takeTurn(b, Battle.BattleAction("my", "move", index = 0), listRng(listOf(0.5, 0.99, 0.99, 0.99), 0.99))
        assertFalse(r2.events.any { it.type == "guard" })
        assertTrue(b.myParty[0].fainted)
        assertTrue(b.ended)
        assertEquals("lose", b.result)
    }

    @Test
    fun `변화기 - 회복 50퍼센트, 랭크 버프, 상태이상 중복 불가, 잠듦 1에서 2턴, 마비 25퍼센트`() {
        val dummy = oppPreset(id = 2, base = BaseStats(200, 80, 80, 80, 80, 10), moves = listOf("splash"))
        /* 회복 */
        val healer = myMon(key = "h", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("recover"))
        val b1 = mkBattle(listOf(healer), listOf(dummy), "gym")
        b1.myParty[0].hp = 50
        b1.oppPlan = Battle.BattleAction(type = "move", index = 0)
        Battle.takeTurn(b1, Battle.BattleAction("my", "move", index = 0), { 0.5 })
        assertEquals(50 + Math.floor(b1.myParty[0].maxHp * 0.5).toInt(), b1.myParty[0].hp)
        /* 랭크 버프(용의춤) */
        val dancer = myMon(key = "d", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("dragon-dance"))
        val b2 = mkBattle(listOf(dancer), listOf(dummy), "gym")
        b2.oppPlan = Battle.BattleAction(type = "move", index = 0)
        Battle.takeTurn(b2, Battle.BattleAction("my", "move", index = 0), { 0.5 })
        assertEquals(1, b2.myParty[0].ranks["atk"])
        assertEquals(1, b2.myParty[0].ranks["spe"])
        /* 상태이상(도깨비불 → 화상) · 중복 불가 */
        val burner = myMon(key = "b", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("will-o-wisp"))
        val target = oppPreset(id = 2, base = BaseStats(300, 10, 80, 10, 80, 10), moves = listOf("splash"))
        val b3 = mkBattle(listOf(burner), listOf(target), "gym")
        b3.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val rb = Battle.takeTurn(b3, Battle.BattleAction("my", "move", index = 0), { 0.1 })
        assertEquals("burn", b3.oppParty[0].status)
        assertTrue(rb.events.any { it.type == "ailment" && it.status == "burn" })
        val maxHp = b3.oppParty[0].maxHp
        assertEquals(maxHp - Math.floor(maxHp / 16.0).toInt(), b3.oppParty[0].hp)
        b3.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val rb2 = Battle.takeTurn(b3, Battle.BattleAction("my", "move", index = 0), { 0.1 })
        assertTrue(rb2.events.any { it.type == "fail" })
        /* 잠듦 1턴 */
        val sleeper = myMon(key = "sl", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("hypnosis", "splash"))
        val victim = oppPreset(id = 2, base = BaseStats(300, 80, 80, 80, 80, 10), moves = listOf("splash"))
        val b4 = mkBattle(listOf(sleeper), listOf(victim), "gym")
        b4.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val rs1 = Battle.takeTurn(b4, Battle.BattleAction("my", "move", index = 0), { 0.1 })
        assertEquals("sleep", b4.oppParty[0].status)
        assertEquals(1, b4.oppParty[0].sleepTurns)
        assertTrue(rs1.events.any { it.type == "skip" && it.side == "opp" && it.reason == "sleep" })
        b4.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val rs2 = Battle.takeTurn(b4, Battle.BattleAction("my", "move", index = 1), { 0.1 })
        assertNull(b4.oppParty[0].status)
        assertTrue(rs2.events.any { it.type == "wake" && it.side == "opp" })
        /* 잠듦 2턴 */
        val b5 = mkBattle(listOf(sleeper), listOf(victim), "gym")
        b5.oppPlan = Battle.BattleAction(type = "move", index = 0)
        Battle.takeTurn(b5, Battle.BattleAction("my", "move", index = 0), listRng(listOf(0.1, 0.9), 0.1))
        assertEquals(2, b5.oppParty[0].sleepTurns)
        b5.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r2 = Battle.takeTurn(b5, Battle.BattleAction("my", "move", index = 1), { 0.99 })
        assertTrue(r2.events.any { it.type == "skip" && it.side == "opp" })
        b5.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r3 = Battle.takeTurn(b5, Battle.BattleAction("my", "move", index = 1), { 0.99 })
        assertTrue(r3.events.any { it.type == "wake" && it.side == "opp" })
        /* 마비 */
        val para = myMon(key = "p", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("thunder-wave"))
        val pv = oppPreset(id = 2, base = BaseStats(300, 80, 80, 80, 80, 10), moves = listOf("splash"))
        val b6 = mkBattle(listOf(para), listOf(pv), "gym")
        b6.oppPlan = Battle.BattleAction(type = "move", index = 0)
        Battle.takeTurn(b6, Battle.BattleAction("my", "move", index = 0), { 0.5 })
        assertEquals("paralysis", b6.oppParty[0].status)
        b6.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val rp = Battle.takeTurn(b6, Battle.BattleAction("my", "move", index = 0), { 0.1 })
        assertTrue(rp.events.any { it.type == "skip" && it.side == "opp" && it.reason == "paralysis" })
    }

    @Test
    fun `독 턴 끝 피해는 maxHp 나누기 8, 양쪽 마지막이 같은 턴에 기절하면 무승부`() {
        val a = myMon(key = "a", name = "에이", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 100), moves = listOf("splash"))
        val o = oppPreset(id = 2, name = "오", base = BaseStats(200, 80, 80, 80, 80, 50), moves = listOf("splash"))
        val b = mkBattle(listOf(a), listOf(o), "gym")
        val myMax = b.myParty[0].maxHp
        val opMax = b.oppParty[0].maxHp
        b.myParty[0].hp = 1
        b.myParty[0].status = "poison"
        b.oppParty[0].hp = 1
        b.oppParty[0].status = "poison"
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r = Battle.takeTurn(b, Battle.BattleAction("my", "move", index = 0), { 0.9 })
        assertTrue(b.ended)
        assertEquals("draw", b.result)
        assertTrue(r.events.any { it.type == "residual" && it.side == "my" && it.amount == maxOf(1, Math.floor(myMax / 8.0).toInt()) })
        assertTrue(r.events.any { it.type == "residual" && it.side == "opp" && it.amount == maxOf(1, Math.floor(opMax / 8.0).toInt()) })
    }

    /* ── 7. AI ──────────────────────────────────────── */
    @Test
    fun `AI - 연습은 무작위와 기술 예고, 관장과 챔피언은 최선 기술 위주`() {
        val my = myMon(key = "m", name = "내몬", speciesId = 1, types = listOf("fire"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle"))
        val opp = oppPreset(id = 2, name = "상대", types = listOf("water"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle", "water-gun", "aqua-tail", "bite"))
        val bp = mkBattle(listOf(my), listOf(opp), "practice")
        assertNotNull(bp.previewOppMove)
        assertTrue(listOf("tackle", "water-gun", "aqua-tail", "bite").contains(bp.previewOppMove))
        val bc = mkBattle(listOf(my), listOf(opp), "champion")
        assertEquals("move", bc.oppPlan!!.type)
        assertEquals(2, bc.oppPlan!!.index)
        assertNull(bc.previewOppMove)
        val bg1 = Battle.createBattle(
            tier = "gym",
            myMons = listOf(myMon(key = "m1", speciesId = 1, types = listOf("fire"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle"))),
            oppPreset = listOf(oppPreset(id = 2, types = listOf("water"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle", "water-gun", "aqua-tail", "bite"))),
            rng = { 0.5 },
        )
        assertEquals(2, bg1.oppPlan!!.index)
    }

    /* ── 8. 기술 4개 선별 ───────────────────────────── */
    @Test
    fun `기술 선별 - 예시 4마리 골든 결과 고정`() {
        val p = pools()
        val expect = mapOf(
            "130" to listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance"),
            "94" to listOf("shadow-ball", "dark-pulse", "shadow-punch", "hypnosis"),
            "25" to listOf("thunderbolt", "iron-tail", "quick-attack", "agility"),
            "148" to listOf("dragon-rush", "aqua-tail", "slam", "agility"),
        )
        for ((id, keys) in expect) {
            val o = p[id]!!.jsonObject
            val pool = poolList(o)
            assertTrue("fixture $id", pool.size > 5)
            val types = (o["types"] as kotlinx.serialization.json.JsonArray).map { it.toString().trim('"') }
            val got = Battle.selectMoves4(pool, types, poolStats(o))
            assertEquals("species $id", keys, got)
            assertEquals(4, got.distinct().size)
            for (n in got) assertNotNull("$n in bundle", bundle().moves[n])
        }
        assertEquals("physical", bundle().moves["aqua-tail"]!!.c)
        assertNotNull(bundle().moves["dragon-dance"]!!.e!!.boost)
    }

    @Test
    fun `기술 선별 - 조건부와 자폭, 고정 데미지 제외, 중복 없음, 후보 0이면 기본기로 4칸`() {
        val got = Battle.selectMoves4(
            listOf("self-destruct", "explosion", "night-shade", "seismic-toss", "sucker-punch", "counter", "tackle", "ember", "water-gun"),
            listOf("fire"), BASE,
        )
        assertEquals(4, got.size)
        assertEquals(4, got.distinct().size)
        for (bad in listOf("self-destruct", "explosion", "night-shade", "seismic-toss", "sucker-punch", "counter")) {
            assertFalse("$bad 제외", got.contains(bad))
        }
        assertTrue(got.contains("ember"))
        assertEquals(4, Battle.selectMoves4(emptyList(), listOf("fire"), BASE).size)
        val fb = Battle.fallbackMoves(listOf("water"))
        assertEquals(4, fb.size)
        assertEquals("surf", fb[0])
        assertEquals("tackle", Battle.fallbackMoves(listOf("normal"))[0])
    }

    @Test
    fun `후보 풀 추출 - 기준 버전 그룹 scarlet-violet 우선, 5개 미만이면 머신과 튜터 보충`() {
        val fake = listOf(
            Battle.RawMove("a", listOf(
                Battle.RawMoveDetail("scarlet-violet", "level-up", 1),
                Battle.RawMoveDetail("scarlet-violet", "level-up", 60),
                Battle.RawMoveDetail("sword-shield", "level-up", 1),
            )),
            Battle.RawMove("b", listOf(
                Battle.RawMoveDetail("scarlet-violet", "level-up", 5),
                Battle.RawMoveDetail("scarlet-violet", "machine", 0),
            )),
            Battle.RawMove("c", listOf(Battle.RawMoveDetail("scarlet-violet", "tutor", 0))),
        )
        val r = Battle.extractMovePool(fake)
        assertEquals("scarlet-violet", r.vg)
        assertEquals(listOf("a", "b", "c"), r.pool)
        val fake2 = listOf(Battle.RawMove("x", listOf(Battle.RawMoveDetail("sword-shield", "level-up", 1))))
        assertEquals("sword-shield", Battle.extractMovePool(fake2).vg)
        val o130 = pools()["130"]!!.jsonObject
        assertEquals("scarlet-violet", o130["vg"].toString().trim('"'))
        assertTrue(poolList(o130).contains("ice-fang"))
    }

    @Test
    fun `PokéAPI 응답에서 대표 기술 4개를 골라 v2 종 정보로 만든다`() {
        val raw = Json.parseToJsonElement(
            """
            {
              "id": 6, "height": 17, "weight": 905,
              "types": [{"slot": 2, "type": {"name": "flying"}}, {"slot": 1, "type": {"name": "fire"}}],
              "stats": [
                {"base_stat": 78, "stat": {"name": "hp"}}, {"base_stat": 84, "stat": {"name": "attack"}},
                {"base_stat": 78, "stat": {"name": "defense"}}, {"base_stat": 109, "stat": {"name": "special-attack"}},
                {"base_stat": 85, "stat": {"name": "special-defense"}}, {"base_stat": 100, "stat": {"name": "speed"}}
              ],
              "moves": [
                {"move": {"name": "scratch"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "ember"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "flamethrower"}, "version_group_details": [{"level_learned_at": 24, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "dragon-claw"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "machine"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "wing-attack"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "slash"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "fire-fang"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "growl"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]},
                {"move": {"name": "self-destruct"}, "version_group_details": [{"level_learned_at": 1, "move_learn_method": {"name": "level-up"}, "version_group": {"name": "scarlet-violet"}}]}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val info = PokeApi.parsePokemonInfo(6, raw)
        assertEquals(2, info.v)
        assertEquals(listOf("fire", "flying"), info.types)
        assertEquals(4, info.moves4.size)
        assertEquals(4, info.moves4.distinct().size)
        assertEquals("scarlet-violet", info.vg)
        assertTrue(info.moves4.contains("flamethrower"))
        assertFalse(info.moves4.contains("self-destruct"))
        assertTrue(PokeApi.isBattleInfo(info))
        /* 실패 시 폴백 — moveCache 의 4개가 있으면 그것을 쓴다 */
        val fb = Battle.makeFallbackInfo(6, listOf("flamethrower", "wing-attack", "slash", "fire-fang"))
        assertEquals(listOf("flamethrower", "wing-attack", "slash", "fire-fang"), fb.moves4)
        assertTrue(fb.fallback)
        assertEquals(Battle.fallbackMoves(listOf("normal")), Battle.makeFallbackInfo(6, null).moves4)
    }

    /* ── 9. 핸디캡 ──────────────────────────────────── */
    @Test
    fun `핸디캡 - 1점00에서 1점15 클램프, 내 파티가 약해도 상대는 1점00, 강하면 최대 1점15배`() {
        assertEquals(1.0, Battle.handicapScale(4415, 4990), 0.0)
        assertEquals(1.0, Battle.handicapScale(100, 4990), 0.0)
        assertEquals(1.0, Battle.handicapScale(4990, 4990), 0.0)
        assertEquals(1.15, Battle.handicapScale(6000, 4990), 0.0)
        assertEquals(1.1, Battle.handicapScale(5500, 5000), 0.0)
        assertEquals(1.0, Battle.handicapScale(5000, 0), 0.0)
        val weak = myMon(key = "w", speciesId = 1, base = BaseStats(30, 30, 30, 30, 30, 30), moves = listOf("tackle"))
        val strongOpp = oppPreset(id = 2, base = BaseStats(150, 150, 150, 150, 150, 150), moves = listOf("tackle"))
        val b = mkBattle(listOf(weak), listOf(strongOpp), "gym")
        assertEquals(1.0, b.scale, 0.0)
        val raw = Battle.buildStats(BaseStats(150, 150, 150, 150, 150, 150), "성실", "common")
        assertEquals(raw.toString(), b.oppParty[0].stats.toString())
        assertEquals(b.oppParty[0].stats.hp, b.oppParty[0].hp)
        val strongMe = myMon(key = "s", speciesId = 1, base = BaseStats(150, 150, 150, 150, 150, 150), moves = listOf("tackle"))
        val weakOpp = oppPreset(id = 2, base = BaseStats(30, 30, 30, 30, 30, 30), moves = listOf("tackle"))
        val b2 = mkBattle(listOf(strongMe), listOf(weakOpp), "gym")
        assertEquals(1.15, b2.scale, 0.0)
        val raw2 = Battle.buildStats(BaseStats(30, 30, 30, 30, 30, 30), "성실", "common")
        assertEquals(Battle.applyHandicap(raw2, 1.15).toString(), b2.oppParty[0].stats.toString())
        assertEquals(b2.oppParty[0].stats.hp, b2.oppParty[0].hp)
    }

    /* ── 9-B. SP(기력) ──────────────────────────────── */
    @Test
    fun `SP 비용 - 회복기 3, 변화기 2, 공격기 위력 구간 0·2·3·4`() {
        assertEquals(3, Battle.SP_START)
        assertEquals(10, Battle.SP_MAX)
        assertEquals(2, Battle.SP_REGEN)
        for (n in listOf("recover", "roost", "synthesis", "slack-off")) assertEquals("회복기 $n", 3, Battle.moveSpCost(n))
        for (n in listOf("dragon-dance", "swords-dance", "will-o-wisp", "hypnosis", "agility", "splash")) {
            assertEquals("변화기 $n", 2, Battle.moveSpCost(n))
        }
        assertEquals(0, Battle.moveSpCost("tackle"))        // 40
        assertEquals(0, Battle.moveSpCost("quick-attack"))  // 40
        assertEquals(0, Battle.moveSpCost("water-gun"))     // 40
        assertEquals(2, Battle.moveSpCost("bite"))          // 60
        assertEquals(2, Battle.moveSpCost("crunch"))        // 80
        assertEquals(3, Battle.moveSpCost("aqua-tail"))     // 90
        assertEquals(3, Battle.moveSpCost("thunderbolt"))   // 90
        assertEquals(3, Battle.moveSpCost("iron-tail"))     // 100
        assertEquals(3, Battle.moveSpCost("dragon-rush"))   // 100
        assertEquals(4, Battle.moveSpCost("fire-blast"))    // 110
        /* 경계값(레코드 직접) */
        fun mk(p: Int, c: String = "physical") = MoveRec("x", "x", "normal", c, p, 100, 10, 0)
        assertEquals(0, Battle.moveSpCost(mk(50)))
        assertEquals(2, Battle.moveSpCost(mk(51)))
        assertEquals(2, Battle.moveSpCost(mk(80)))
        assertEquals(3, Battle.moveSpCost(mk(81)))
        assertEquals(3, Battle.moveSpCost(mk(105)))
        assertEquals(4, Battle.moveSpCost(mk(106)))
        /* 회복 변화기는 drain 이 없을 때만 3 SP */
        assertEquals(3, Battle.moveSpCost(MoveRec("x", "x", "normal", "status", 0, 100, 10, 0, MoveEffect(heal = 50))))
        assertEquals(2, Battle.moveSpCost(MoveRec("x", "x", "normal", "status", 0, 100, 10, 0, MoveEffect(heal = 50, drain = true))))
    }

    @Test
    fun `SP - 시작 3, 사용만큼 차감, 매 턴 끝 +2(상한 10), 교체한 턴에도 회복`() {
        val a = myMon(key = "a", speciesId = 1, base = BaseStats(200, 80, 80, 80, 80, 200), moves = listOf("aqua-tail", "tackle", "recover"))
        val o = oppPreset(id = 2, base = BaseStats(400, 80, 80, 80, 80, 10), moves = listOf("tackle"))
        val b = mkBattle(listOf(a), listOf(o), "gym")
        assertEquals(3, b.sp.my)
        assertEquals(3, b.sp.opp)
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r1 = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 0), { 0.5 }) // 아쿠아테일 3 SP
        assertTrue(r1.events.any { it.type == "spend" && it.side == "my" && it.amount == 3 && it.sp == 0 })
        assertEquals(2, b.sp.my)   // 3 − 3 + 2 = 2
        assertEquals(5, b.sp.opp)  // 상대는 0 SP 기본기 → 3 + 2 = 5
        assertTrue(r1.events.any { it.type == "sp" && it.side == "my" && it.amount == 2 && it.sp == 2 })
        /* 턴 2: SP 2 로는 아쿠아테일(3 SP) 불가 → 0 SP 몸통박치기 */
        assertFalse(Battle.canUseMove(b, "my", 0))
        assertTrue(Battle.canUseMove(b, "my", 1))
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r2 = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 1), { 0.5 })
        assertFalse(r2.events.any { it.type == "spend" && it.side == "my" })
        assertEquals(4, b.sp.my)   // 2 + 2 = 4
        /* 턴 3: SP 4 → 아쿠아테일 다시 가능 → 4 − 3 + 2 = 3 */
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 0), { 0.5 })
        assertEquals(3, b.sp.my)
        /* 상한 10 — 9 에서 +2 하면 10, 10 에서는 그대로 */
        b.sp.my = 9
        b.sp.opp = 10
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r4 = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 1), { 0.5 })
        assertEquals(10, b.sp.my)
        assertEquals(10, b.sp.opp)
        assertTrue(r4.events.any { it.type == "sp" && it.side == "my" && it.amount == 1 && it.sp == 10 })
        assertFalse(r4.events.any { it.type == "sp" && it.side == "opp" && it.text.isNotEmpty() })
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r4b = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 1), { 0.5 })
        assertEquals(10, b.sp.my)
        assertFalse(r4b.events.any { it.type == "sp" && it.side == "my" && it.text.isNotEmpty() })
        /* 교체한 턴에도 턴 끝 +2 */
        val c = myMon(key = "c", speciesId = 2, base = BaseStats(200, 80, 80, 80, 80, 10), moves = listOf("tackle"))
        val b2 = mkBattle(listOf(a, c), listOf(o), "gym")
        b2.oppPlan = Battle.BattleAction(type = "move", index = 0)
        assertEquals(3, b2.sp.my)
        Battle.takeTurn(b2, Battle.BattleAction(type = "switch", to = 1), { 0.5 })
        assertEquals(5, b2.sp.my)
        /* AI 상대도 같은 규칙 — 2 SP 기술을 쓰면 3 − 2 + 2 = 3 */
        val o2 = oppPreset(id = 3, base = BaseStats(400, 80, 80, 80, 80, 10), moves = listOf("bite"))
        val b3 = mkBattle(listOf(a), listOf(o2), "gym")
        b3.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r5 = Battle.takeTurn(b3, Battle.BattleAction(type = "move", index = 1), { 0.5 })
        assertTrue(r5.events.any { it.type == "spend" && it.side == "opp" && it.amount == 2 })
        assertEquals(3, b3.sp.opp)
    }

    @Test
    fun `SP 부족 - 선택 불가, 엔진은 0 SP 기본 공격으로 폴백(PP도 SP도 소모 없음)`() {
        val a = myMon(key = "a", speciesId = 1, base = BaseStats(300, 80, 80, 80, 80, 200), moves = listOf("aqua-tail", "dragon-dance", "recover", "crunch"))
        val o = oppPreset(id = 2, base = BaseStats(300, 80, 80, 80, 80, 10), moves = listOf("tackle"))
        val b = mkBattle(listOf(a), listOf(o), "gym")
        b.sp.my = 1
        for (i in 0 until 4) assertFalse("SP 1 이면 $i 번 기술 불가", Battle.canUseMove(b, "my", i))
        assertTrue(Battle.canUseMove(b, "my", -1))
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = 0), { 0.5 })
        assertTrue(r.events.any { it.type == "nosp" && it.side == "my" })
        assertFalse(r.events.any { it.type == "spend" && it.side == "my" })
        assertTrue(r.events.any { it.type == "move" && it.side == "my" && it.move == "tackle" })
        assertEquals(b.myParty[0].moves[0].maxPp, b.myParty[0].moves[0].pp)
        assertEquals(3, b.sp.my)
        b.sp.my = 0
        b.oppPlan = Battle.BattleAction(type = "move", index = 0)
        val r2 = Battle.takeTurn(b, Battle.BattleAction(type = "move", index = -1), { 0.5 })
        assertTrue(r2.events.any { it.type == "move" && it.side == "my" && it.move == "tackle" })
        assertEquals(2, b.sp.my)
    }

    @Test
    fun `AI SP - 연습 예고와 관장전·챔피언전 모두 지금 SP로 쓸 수 있는 기술만 고른다`() {
        val my = myMon(key = "m", speciesId = 1, types = listOf("fire"), base = BaseStats(300, 80, 80, 80, 80, 80), moves = listOf("tackle"))
        val opp = oppPreset(id = 2, types = listOf("water"), base = BaseStats(300, 80, 80, 80, 80, 80), moves = listOf("aqua-tail", "bite", "water-gun", "tackle"))
        val bp = mkBattle(listOf(my), listOf(opp), "practice")
        bp.sp.opp = 1
        for (i in 0 until 20) {
            val plan = Battle.aiChoose(bp, { i / 20.0 })
            assertTrue("SP 1 practice → ${opp.moves[plan.index]}", opp.moves[plan.index] in listOf("water-gun", "tackle"))
        }
        bp.sp.opp = 3
        var sawHigh = false
        for (i in 0 until 40) {
            val plan = Battle.aiChoose(bp, { (i + 0.5) / 40.0 })
            assertTrue(Battle.moveSpCost(opp.moves[plan.index]) <= 3)
            if (plan.index == 0) sawHigh = true
        }
        assertTrue(sawHigh)
        val bgPreview = mkBattle(listOf(my), listOf(opp), "practice")
        bgPreview.sp.opp = 1
        Battle.startTurn(bgPreview, { 0.5 })
        assertTrue("preview ${bgPreview.previewOppMove}", bgPreview.previewOppMove in listOf("water-gun", "tackle"))
        val bg = mkBattle(listOf(my), listOf(opp), "gym")
        bg.sp.opp = 2
        for (i in 0 until 20) {
            val plan = Battle.aiChoose(bg, { (i + 0.3) / 20.0 })
            assertEquals("move", plan.type)
            assertTrue(plan.index == -1 || Battle.moveSpCost(opp.moves[plan.index]) <= 2)
        }
        val bc = mkBattle(listOf(my), listOf(opp), "champion")
        bc.sp.opp = 2
        for (i in 0 until 20) {
            val plan = Battle.aiChoose(bc, { (i + 0.3) / 20.0 })
            if (plan.type == "move") assertTrue(plan.index == -1 || Battle.moveSpCost(opp.moves[plan.index]) <= 2)
            else throw AssertionError("예비가 없으니 교체는 없다")
        }
        val costlyOnly = oppPreset(id = 6, types = listOf("water"), base = BaseStats(300, 80, 80, 80, 80, 80), moves = listOf("aqua-tail", "bite", "recover", "crunch"))
        val bg0 = mkBattle(listOf(my), listOf(costlyOnly), "gym")
        bg0.sp.opp = 0
        val zero = Battle.aiChoose(bg0, { 0.5 })
        assertEquals("move", zero.type)
        assertEquals(-1, zero.index)
        bg0.sp.opp = 2
        for (i in 0 until 10) {
            val plan = Battle.aiChoose(bg0, { (i + 0.2) / 10.0 })
            assertTrue(plan.index == -1 || Battle.moveSpCost(costlyOnly.moves[plan.index]) <= 2)
        }
    }

    @Test
    fun `난이도 상향 - 관장전 최선 0점88, 챔피언전 0점95, 불리하면 45·80퍼센트 교체`() {
        assertEquals(0.88, Battle.AI_BEST_RATE["gym"]!!, 0.0)
        assertEquals(0.95, Battle.AI_BEST_RATE["champion"]!!, 0.0)
        assertEquals(0.45, Battle.AI_SWITCH_RATE["gym"]!!, 0.0)
        assertEquals(0.8, Battle.AI_SWITCH_RATE["champion"]!!, 0.0)
        val my = myMon(key = "m", speciesId = 1, types = listOf("fire"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle"))
        val opp = oppPreset(id = 2, types = listOf("water"), base = BaseStats(200, 80, 80, 80, 80, 80), moves = listOf("tackle", "water-gun", "aqua-tail", "bite"))
        val bg = mkBattle(listOf(my), listOf(opp), "gym")
        assertEquals(2, Battle.aiChoose(bg, { 0.87 }).index) // 관장전 0.88 미만 → 최선(아쿠아테일)
        assertEquals(3, Battle.aiChoose(bg, { 0.89 }).index) // 관장전 0.88 이상 → 무작위
        val bc = mkBattle(listOf(my), listOf(opp), "champion")
        assertEquals(2, Battle.aiChoose(bc, { 0.94 }).index) // 챔피언전 0.95 미만 → 최선
        assertEquals(3, Battle.aiChoose(bc, { 0.96 }).index) // 챔피언전 0.95 이상 → 무작위
        /* 불리한 상성 — 내 물리 공격이 거의 안 통하고 예비가 잘 때리면 교체 확률 45%(관장전) / 80%(챔피언전) */
        val wall = myMon(key = "w", speciesId = 3, types = listOf("grass"), base = BaseStats(200, 80, 200, 80, 200, 80), moves = listOf("tackle"))
        val oppLead = oppPreset(id = 4, types = listOf("water"), base = BaseStats(200, 80, 200, 80, 80, 80), moves = listOf("splash"))
        val oppReserve = oppPreset(id = 5, types = listOf("fire"), base = BaseStats(200, 80, 80, 200, 80, 80), moves = listOf("flamethrower"))
        val bb = mkBattle(listOf(wall), listOf(oppLead, oppReserve), "gym")
        assertEquals("switch", Battle.aiChoose(bb, { 0.44 }).type)
        assertEquals("move", Battle.aiChoose(bb, { 0.46 }).type)
        val bb2 = mkBattle(listOf(wall), listOf(oppLead, oppReserve), "champion")
        assertEquals("switch", Battle.aiChoose(bb2, { 0.79 }).type)
        assertEquals("move", Battle.aiChoose(bb2, { 0.81 }).type)
    }

    /* ── 10. 도전권 ─────────────────────────────────── */
    @Test
    fun `도전권 기본 goal 모드 - 미달성 0장, 목표 달성 2장, 사용, 체크 해제로 회수`() {
        val st = freshState()
        assertEquals("goal", st.settings.battle.ticketMode)
        assertEquals(2, st.settings.battle.maxTickets)
        assertEquals(0, Battle.ticketCount(st))
        checkAll(st)
        assertEquals(2, Battle.ticketCount(st))
        assertTrue(Battle.beginChallenge(st, "gym").ok)
        assertEquals(1, Battle.ticketCount(st))
        Battle.settle(
            st,
            Battle.SettleInfo(
                tier = "gym", result = "win", turns = 5, party = listOf("1"), partyNames = listOf("A"), survivors = 1,
                opponentName = "불꽃이", opponentParty = listOf(37, 58, 59), gymId = "fire", consumeTicket = false,
            ),
        )
        assertEquals(1, Battle.ticketCount(st))
        val log = st.dailyLogs[st.meta.activeDate]!!
        log.items[0].status = "pending"
        for (i in 1 until log.items.size) log.items[i].status = "pending"
        assertEquals(0, Battle.ticketCount(st))
        assertEquals(1, st.battle.usedToday)
        checkAll(st)
        assertEquals(1, Battle.ticketCount(st))
        assertTrue(Battle.beginChallenge(st, "champion").ok)
        assertEquals(0, Battle.ticketCount(st))
        assertFalse(Battle.beginChallenge(st, "champion").ok)
    }

    @Test
    fun `도전권 check 모드 - 체크 1개당 1장, 지각 포함, 한도`() {
        val st = freshState()
        st.settings.battle.ticketMode = "check"
        st.settings.battle.maxTickets = 3
        val log = st.dailyLogs[st.meta.activeDate]!!
        assertEquals(0, Battle.ticketCount(st))
        log.items[0].status = "done"
        assertEquals(1, Battle.ticketCount(st))
        log.items[1].status = "late"
        assertEquals(2, Battle.ticketCount(st))
        assertTrue(Battle.beginChallenge(st, "gym").ok)
        assertEquals(1, Battle.ticketCount(st))
        log.items[2].status = "done"
        assertEquals(2, Battle.ticketCount(st))
        log.items[3].status = "done"
        assertEquals(2, Battle.ticketCount(st))
        log.items[4].status = "done"
        assertEquals(2, Battle.ticketCount(st))
        st.battle.usedToday = 3
        assertEquals(0, Battle.ticketCount(st))
        st.settings.battle.maxTickets = 1
        st.battle.usedToday = 0
        assertEquals(1, Battle.ticketCount(st))
        val st2 = freshState()
        st2.settings.dailyGoalCount = 2
        st2.dailyLogs[st2.meta.activeDate]!!.items[0].status = "done"
        st2.dailyLogs[st2.meta.activeDate]!!.items[1].status = "done"
        assertTrue(Game.dayStats(st2, st2.meta.activeDate).goalAchieved)
        assertEquals(2, Battle.ticketCount(st2))
        st2.dailyLogs[st2.meta.activeDate]!!.items[1].status = "pending"
        assertEquals(0, Battle.ticketCount(st2))
    }

    @Test
    fun `도전권 - 배틀 기능 OFF 면 0장, 설정 값 보정(1에서 5, 0에서 100, 10단위)`() {
        val st = freshState()
        checkAll(st)
        st.settings.battle.enabled = false
        assertEquals(0, Battle.ticketCount(st))
        assertFalse(Battle.beginChallenge(st, "gym").ok)
        val s1 = BattleSchema.makeSettings(BattleSettings().apply {
            maxTickets = 99; dailyCoinCap = 999; ticketMode = "x"; practice = true
        })
        assertEquals(5, s1.maxTickets)
        assertEquals(100, s1.dailyCoinCap)
        assertEquals("goal", s1.ticketMode)
        assertTrue(s1.practice)
        val s2 = BattleSchema.makeSettings(BattleSettings().apply { maxTickets = 0; dailyCoinCap = -10 })
        assertEquals(1, s2.maxTickets)
        assertEquals(0, s2.dailyCoinCap)
        assertEquals(40, BattleSchema.makeSettings(BattleSettings().apply { dailyCoinCap = 37 }).dailyCoinCap)
        val def = BattleSchema.makeSettings(null)
        assertTrue(def.enabled)
        assertEquals("goal", def.ticketMode)
        assertEquals(2, def.maxTickets)
        assertEquals(40, def.dailyCoinCap)
        assertFalse(def.practice)
    }

    /* ── 11. 보상·배지·기록 ─────────────────────────── */
    @Test
    fun `보상 - 관장 15, 챔피언 25, 위로 3, 하루 상한 40, 초과분 0, 반복 승리는 코인만`() {
        val st = freshState()
        st.coins = 0
        var r = Battle.settle(
            st,
            Battle.SettleInfo("gym", "win", 8, listOf("1", "2", "3"), listOf("갸라도스", "팬텀", "신뇽"), 2, "불꽃이", listOf(37, 58, 59), "fire"),
        )
        assertEquals(15, r.coins)
        assertEquals(15, st.coins)
        assertEquals("fire", r.newBadge)
        assertEquals(listOf("fire"), st.battle.badges)
        assertEquals(1, st.battle.usedToday)
        assertEquals("battle", r.history!!.kind)
        assertEquals("관장전 승리", r.history!!.name)
        assertEquals(15, r.history!!.coins)
        assertTrue(r.history!!.note.contains("갸라도스 외 2마리 vs 불꽃이 · 8턴"))
        assertEquals("battle", st.history[0].kind)
        assertEquals(1, st.battle.recent.size)
        r = Battle.settle(st, Battle.SettleInfo("gym", "win", 7, listOf("1"), listOf("갸라도스"), 1, "불꽃이", listOf(37, 58, 59), "fire"))
        assertEquals(15, r.coins)
        assertNull(r.newBadge)
        assertEquals(30, st.coins)
        r = Battle.settle(st, Battle.SettleInfo("champion", "win", 19, listOf("1", "2"), listOf("갸라도스", "팬텀"), 2, "루틴 마스터", listOf(6, 9, 3, 149, 143, 65)))
        assertEquals(25, r.reward)
        assertEquals(10, r.coins)
        assertEquals(40, st.coins)
        assertEquals(40, st.battle.coinsToday)
        assertTrue(r.capped)
        assertTrue(r.newTrophy)
        assertTrue(st.battle.trophy)
        r = Battle.settle(st, Battle.SettleInfo("gym", "lose", 5, listOf("1"), listOf("A"), 0, "새싹", listOf(2, 70, 71), "grass"))
        assertEquals(3, r.reward)
        assertEquals(0, r.coins)
        assertEquals(1, st.battle.lossesToday)
        assertFalse(st.battle.badges.contains("grass"))
        st.settings.battle.dailyCoinCap = 100
        st.battle.coinsToday = 0
        r = Battle.settle(st, Battle.SettleInfo("champion", "win", 12, listOf("1"), listOf("A"), 1, "루틴 마스터", listOf(6)))
        assertEquals(25, r.coins)
        st.battle.coinsToday = 0
        r = Battle.settle(st, Battle.SettleInfo("gym", "draw", 9, listOf("1"), listOf("A"), 0, "미나", listOf(134, 131, 130), "water"))
        assertEquals(3, r.coins)
        assertEquals("관장전 무승부", r.history!!.name)
        st.settings.battle.dailyCoinCap = 0
        st.battle.coinsToday = 0
        val before = st.coins
        r = Battle.settle(st, Battle.SettleInfo("gym", "win", 9, listOf("1"), listOf("A"), 1, "달빛", listOf(97, 196, 80), "psychic"))
        assertEquals(0, r.coins)
        assertEquals(before, st.coins)
        assertEquals("psychic", r.newBadge)
        /* 기록 요약 — 웹 entrySummary 의 battle 문구 */
        assertEquals("배틀", History.KIND_TEXT["battle"])
        val hist = st.history.first { it.kind == HistoryEntry.KIND_BATTLE && it.coins > 0 }
        assertTrue(History.summary(hist).contains("+${hist.coins} 🪙"))
        assertTrue(History.summary(hist).contains(" vs "))
        val zeroHist = st.history.first { it.kind == HistoryEntry.KIND_BATTLE }
        assertFalse(History.summary(zeroHist).contains("🪙"))
    }

    @Test
    fun `연습 정산 - 도전권과 보상, 기록, 전적 아무것도 남기지 않는다`() {
        val st = freshState()
        Game.dayStats(st, st.meta.activeDate) // xpEarned 를 채워 둔 뒤에도 battle 블록이 그대로인지 본다
        val b0 = SaveCodec.storageText(st)
        val h0 = st.history.size
        val r = Battle.settle(st, Battle.SettleInfo("practice", "win", 5, listOf("1"), listOf("A"), 1, "연습 상대 1", listOf(1, 4, 7)))
        assertEquals(0, r.coins)
        assertEquals(h0, st.history.size)
        assertEquals(0, st.coins)
        assertEquals(st.battle.recent.size, 0)
        val beg = Battle.beginChallenge(st, "practice")
        assertTrue(beg.ok)
        assertFalse(beg.used)
        assertEquals(0, beg.remaining)
        assertFalse(st.battle.usedToday > 0)
        /* practice settle 은 state.battle 을 전혀 바꾸지 않는다 */
        val st2 = freshState()
        st2.battle.badges.add("fire")
        fun stable(s: SaveState): String {
            val m = SaveCodec.storageJson(s).toMutableMap()
            m.remove("exportedAt")
            return kotlinx.serialization.json.JsonObject(m).toString()
        }
        val snap = stable(st2)
        Battle.settle(st2, Battle.SettleInfo("practice", "lose", 4, listOf("1"), listOf("A"), 0, "연습 상대 1", listOf(1, 4, 7)))
        assertEquals(snap, stable(st2))
        assertTrue(b0.isNotEmpty())
    }

    @Test
    fun `배지와 트로피 1회, recent 최대 20, 날짜가 바뀌면 일일 값만 초기화`() {
        val st = freshState()
        st.settings.battle.dailyCoinCap = 100
        st.battle.badges = mutableListOf()
        st.battle.trophy = false
        Battle.settle(st, Battle.SettleInfo("gym", "win", 6, listOf("130-s"), listOf("갸라도스 ✨"), 2, "불꽃이", listOf(37, 58, 59), "fire"))
        assertEquals(listOf("fire"), st.battle.badges)
        Battle.settle(st, Battle.SettleInfo("champion", "win", 10, listOf("130-s"), listOf("갸라도스 ✨"), 3, "루틴 마스터", listOf(6, 9, 3, 149, 143, 65)))
        assertTrue(st.battle.trophy)
        val again = Battle.settle(st, Battle.SettleInfo("champion", "win", 10, listOf("130-s"), listOf("갸라도스 ✨"), 3, "루틴 마스터", listOf(6, 9, 3, 149, 143, 65)))
        assertFalse(again.newTrophy)
        for (i in 0 until 25) {
            Battle.settle(st, Battle.SettleInfo("gym", "lose", 3, listOf("130-s"), listOf("A"), 0, "불꽃이", listOf(37), "fire"))
        }
        assertEquals(20, st.battle.recent.size)
        assertEquals("lose", st.battle.recent[0].result)
        st.battle.party = mutableListOf("130-s")
        st.battle.moveCache["130"] = listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance")
        st.meta.activeDate = "2026-12-19"
        assertTrue(Battle.dailyReset(st))
        assertEquals("2026-12-19", st.battle.date)
        assertEquals(0, st.battle.usedToday)
        assertEquals(0, st.battle.coinsToday)
        assertEquals(0, st.battle.winsToday)
        assertEquals(0, st.battle.lossesToday)
        assertTrue(st.battle.trophy)
        assertTrue(st.battle.badges.isNotEmpty())
        assertEquals(20, st.battle.recent.size)
        assertEquals(listOf("130-s"), st.battle.party)
        assertEquals(listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance"), st.battle.moveCache["130"])
        assertFalse(Battle.dailyReset(st))
    }

    /* ── 12. 추천 자동 편성 ─────────────────────────── */
    @Test
    fun `추천 자동 편성 - 전투력과 타입 커버리지, 같은 진화 라인 중복 최소, 결정적`() {
        fun entry(key: String, id: Int, dexNo: Int, name: String, chain: List<Int>) = DexEntry().apply {
            this.key = key
            speciesId = id
            this.dexNo = dexNo
            this.name = name
            nature = "성실"
            chainIds = chain.toMutableList()
        }
        val dex = listOf(
            entry("1", 1, 1, "이상해씨", listOf(1, 2, 3)),
            entry("3", 3, 3, "이상해꽃", listOf(1, 2, 3)),
            entry("130", 130, 130, "갸라도스", listOf(129, 130)),
            entry("25", 25, 25, "피카츄", listOf(172, 25, 26)),
            entry("94", 94, 94, "팬텀", listOf(92, 93, 94)),
        )
        val infos = mapOf(
            "1" to Battle.MonInfo(1, listOf("grass"), BaseStats(45, 49, 49, 65, 65, 45), listOf("vine-whip", "tackle", "growl", "synthesis"), "rare"),
            "3" to Battle.MonInfo(3, listOf("grass", "poison"), BaseStats(80, 82, 83, 100, 100, 80), listOf("energy-ball", "sludge-bomb", "tackle", "synthesis"), "rare"),
            "130" to Battle.MonInfo(130, listOf("water", "flying"), BaseStats(95, 125, 79, 60, 100, 81), listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance"), "rare"),
            "25" to Battle.MonInfo(25, listOf("electric"), BaseStats(35, 55, 40, 50, 50, 90), listOf("thunderbolt", "iron-tail", "quick-attack", "agility"), "common"),
            "94" to Battle.MonInfo(94, listOf("ghost", "poison"), BaseStats(60, 65, 60, 130, 75, 110), listOf("shadow-ball", "dark-pulse", "sludge-bomb", "hypnosis"), "rare"),
        )
        val infoOf = { e: DexEntry -> infos[e.key] }
        val three = Battle.recommendParty(dex, infoOf, 3)
        assertEquals(3, three.size)
        assertEquals(1, three.count { it == "1" || it == "3" })
        assertTrue(three.contains("3"))
        assertFalse(three.contains("1"))
        val keys = Battle.recommendParty(dex, infoOf, 6)
        assertEquals(5, keys.size)
        assertEquals(5, keys.distinct().size)
        assertTrue(keys.contains("130") && keys.contains("94"))
        assertEquals("130", keys[0])
        assertEquals(keys, Battle.recommendParty(dex, infoOf, 6))
        val ids = HashSet<String>()
        for (d in 17..24) {
            val date = "2026-12-${d.toString().padStart(2, '0')}"
            val o = Battle.pickOpponent(date, "gym")
            ids.add(o.opponent!!.id)
            assertEquals(3, o.party.size)
        }
        assertEquals(4, ids.size)
        assertEquals(6, Battle.pickOpponent("2026-12-18", "champion").party.size)
        assertEquals(3, Battle.pickOpponent("2026-12-18", "practice").party.size)
    }

    /* ── 13. 세이브 스키마 v1 → v2 ──────────────────── */
    @Test
    fun `세이브 v1에서 v2 - SCHEMA_VERSION 2, 기존 필드 유지, 기본 배틀 설정과 블록`() {
        assertEquals(2, SaveState.SCHEMA_VERSION)
        val v1 = """
            {"version":1,"routines":[{"title":"옛 루틴","emoji":"✅"}],
             "dailyLogs":{"2026-12-18":{"items":[{"title":"옛 항목","status":"done"}]}},
             "pokemon":{"current":null,"pokedex":[{"key":"130-s","speciesId":130,"dexNo":130,"name":"갸라도스","finalId":130,"isShiny":true,"nature":"명랑","chainIds":[129,130],"names":["잉어킹","갸라도스"],"count":1,"stage":2,"stageCount":2}]},
             "coins":123,"bag":{"candy":2},"shinyCharm":true,"history":[],
             "settings":{"dailyGoalCount":3,"growthMode":"fast","soundEnabled":false,"dexMilestoneUnit":5,"dexMilestoneCoins":100},
             "meta":{"activeDate":"2026-12-18"}}
        """.trimIndent()
        val st = SaveCodec.normalizeState(SaveCodec.parse(v1), today = "2026-12-18")
        assertEquals(2, st.version)
        assertEquals(123, st.coins)
        assertEquals("fast", st.settings.growthMode)
        assertEquals(5, st.settings.dexMilestoneUnit)
        assertEquals(2, st.bag.candy)
        assertEquals("옛 루틴", st.routines[0].title)
        assertEquals("done", st.dailyLogs["2026-12-18"]!!.items[0].status)
        assertEquals("130-s", st.pokemon.pokedex[0].key)
        with(st.settings.battle) {
            assertEquals(true, enabled)
            assertEquals("goal", ticketMode)
            assertEquals(2, maxTickets)
            assertEquals(40, dailyCoinCap)
            assertEquals(false, practice)
        }
        with(st.battle) {
            assertEquals("2026-12-18", date)
            assertEquals(0, usedToday)
            assertEquals(0, coinsToday)
            assertEquals(0, winsToday)
            assertEquals(0, lossesToday)
            assertTrue(badges.isEmpty())
            assertFalse(trophy)
            assertTrue(party.isEmpty())
            assertTrue(moveCache.isEmpty())
            assertTrue(recent.isEmpty())
        }
        val exported = SaveCodec.buildExport(st)
        assertEquals("2", exported["version"].toString())
        val v = SaveCodec.validateSave(SaveCodec.parse(exported.toString()))
        assertTrue(v.errors.joinToString(), v.ok)
        assertEquals(2, v.normalized!!.version)
        val v3 = SaveCodec.parse(exported.toString().replace("\"version\":2", "\"version\":3"))!!
        assertFalse(SaveCodec.validateSave(v3).ok)
        /* history 정규화가 battle 항목을 보존한다 */
        val normHist = SaveCodec.normHistory(
            SaveCodec.parse("""[{"kind":"battle","date":"2026-12-18","time":"19:42","name":"챔피언전 승리","emoji":"⚔️","coins":25,"note":"갸라도스 ✨ vs 루틴 마스터 · 19턴"}]"""),
        )
        assertEquals(1, normHist.size)
        assertEquals("battle", normHist[0].kind)
        assertEquals("배틀", History.KIND_TEXT["battle"])
        assertTrue(History.summary(normHist[0]).contains("+25 🪙"))
    }

    @Test
    fun `세이브 v2 왕복 - 배지와 트로피, 파티, moveCache, recent 보존, 잘못된 값 정리`() {
        val st = freshState()
        st.pokemon.pokedex = mutableListOf(
            DexEntry().apply { key = "130-s"; id = "dx1"; speciesId = 130; dexNo = 130; name = "갸라도스"; finalId = 130; isShiny = true; nature = "명랑"; chainIds = mutableListOf(129, 130); names = mutableListOf("잉어킹", "갸라도스"); count = 1; stage = 2; stageCount = 2 },
            DexEntry().apply { key = "94"; id = "dx2"; speciesId = 94; dexNo = 94; name = "팬텀"; finalId = 94; isShiny = false; nature = "조심"; chainIds = mutableListOf(92, 93, 94); names = mutableListOf("고오스", "고우스트", "팬텀"); count = 1; stage = 3; stageCount = 3 },
        )
        st.battle.party = mutableListOf("130-s", "94", "없는키", "130-s")
        st.battle.badges = mutableListOf("fire", "bogus", "fire")
        st.battle.trophy = true
        st.battle.moveCache["130"] = listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance")
        st.battle.moveCache["94"] = listOf("shadow-ball", "dark-pulse", "hypnosis")
        st.battle.moveCache["bad"] = listOf("a", "b", "c", "d")
        st.battle.recent.add(BattleRecent().apply {
            at = "2026-12-18T10:00:00+09:00"; date = "2026-12-18"; time = "10:00"; tier = "gym"; result = "win"
            turns = 8; coins = 15; party = mutableListOf("130-s"); survivors = 1; opponent = "불꽃이"
            opponentParty = mutableListOf(37, 58, 59); badge = "fire"
        })
        val text = SaveCodec.exportText(st)
        val back = SaveCodec.normalizeState(SaveCodec.parse(text), today = "2026-12-18")
        assertEquals(listOf("130-s", "94"), back.battle.party)
        assertEquals(listOf("fire"), back.battle.badges)
        assertTrue(back.battle.trophy)
        assertEquals(mapOf("130" to listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance")), back.battle.moveCache)
        assertEquals(1, back.battle.recent.size)
        assertEquals("불꽃이", back.battle.recent[0].opponent)
        assertEquals("fire", back.battle.recent[0].badge)
        /* 7번째 칸과 중복은 잘라낸다 */
        val many = StringBuilder("""{"version":2,"pokemon":{"pokedex":[""")
        val entries = (0 until 10).joinToString(",") { i -> """{"key":"k$i","speciesId":${i + 1},"dexNo":${i + 1},"name":"포$i","finalId":${i + 1},"isShiny":false,"nature":"성실"}""" }
        many.append(entries).append("""]},"battle":{"party":[""")
        many.append((0 until 10).joinToString(",") { i -> "\"k$i\"" })
        many.append("]}}")
        val st2 = SaveCodec.normalizeState(SaveCodec.parse(many.toString()), today = "2026-12-18")
        assertEquals(listOf("k0", "k1", "k2", "k3", "k4", "k5"), st2.battle.party)
        /* 다른 날짜의 일일 값은 불러올 때 0으로 초기화 */
        val st3 = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":2,"meta":{"activeDate":"2026-12-19"},"battle":{"date":"2026-12-18","usedToday":2,"coinsToday":30,"winsToday":2,"badges":["water"],"trophy":true}}"""),
            today = "2026-12-19",
        )
        assertEquals("2026-12-19", st3.battle.date)
        assertEquals(0, st3.battle.usedToday)
        assertEquals(0, st3.battle.coinsToday)
        assertEquals(listOf("water"), st3.battle.badges)
        assertTrue(st3.battle.trophy)
        /* 설정 보정 — 웹 store.makeBattleSettings 와 같은 값 */
        val st4 = SaveCodec.normalizeState(
            SaveCodec.parse("""{"version":2,"settings":{"battle":{"enabled":false,"ticketMode":"check","maxTickets":9,"dailyCoinCap":37,"practice":1}}}"""),
            today = "2026-12-18",
        )
        assertFalse(st4.settings.battle.enabled)
        assertEquals("check", st4.settings.battle.ticketMode)
        assertEquals(5, st4.settings.battle.maxTickets)
        assertEquals(40, st4.settings.battle.dailyCoinCap)
        assertTrue(st4.settings.battle.practice)
    }

    /* ── 15. 웹앱 v1.6.0 이 직접 쓴 배틀 세이브 픽스처 ── */
    @Test
    fun `웹앱이 쓴 배틀 세이브를 필드 손실 없이 읽고 같은 모양으로 다시 쓴다`() {
        val text = javaClass.classLoader!!.getResource("fixtures/web-save-battle.json")!!.readText()
        val raw = SaveCodec.parse(text)!!.jsonObject
        val v = SaveCodec.validateSave(raw)
        assertTrue(v.errors.joinToString(), v.ok)
        val st = v.normalized!!
        with(st.battle) {
            assertEquals("2026-12-18", date)
            assertEquals(2, usedToday)
            assertEquals(40, coinsToday)
            assertEquals(3, winsToday)
            assertEquals(1, lossesToday)
            assertEquals(listOf("fire"), badges)
            assertTrue(trophy)
            assertEquals(listOf("130-s", "94"), party)
            assertEquals(listOf("aqua-tail", "crunch", "ice-fang", "dragon-dance"), moveCache["130"])
            assertEquals(listOf("shadow-ball", "dark-pulse", "shadow-punch", "hypnosis"), moveCache["94"])
            assertEquals(2, recent.size)
            assertEquals("gym", recent[0].tier)
            assertEquals("win", recent[0].result)
            assertEquals(8, recent[0].turns)
            assertEquals(2, recent[0].survivors)
            assertEquals("불꽃이", recent[0].opponent)
            assertEquals(listOf(37, 58, 59), recent[0].opponentParty)
            assertNull(recent[0].badge)
            assertEquals("champion", recent[1].tier)
            assertEquals(25, recent[1].coins)
            assertEquals("trophy", recent[1].badge)
        }
        assertEquals(1, st.history.size)
        val h = st.history[0]
        assertEquals("battle", h.kind)
        assertEquals("관장전 승리", h.name)
        assertEquals("⚔️", h.emoji)
        assertEquals("battle", h.source)
        assertEquals("갸라도스 ✨ 외 1마리 vs 불꽃이 · 8턴", h.note)
        assertEquals(100, st.coins)
        assertFalse(st.settings.battle.practice)
        assertEquals("goal", st.settings.battle.ticketMode)
        /* 다시 내보내도 최상위 필드·설정 필드 집합이 웹앱과 같다 */
        val mine = SaveCodec.buildExport(st)
        assertEquals(raw.keys.sorted(), mine.keys.sorted())
        assertEquals(
            raw["settings"]!!.jsonObject.keys.sorted(),
            mine["settings"]!!.jsonObject.keys.sorted(),
        )
        val webBattle = raw["battle"]!!.jsonObject
        val myBattle = mine["battle"]!!.jsonObject
        assertEquals(webBattle.keys.sorted(), myBattle.keys.sorted())
        assertEquals(
            webBattle["recent"]!!.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject.keys.sorted() },
            myBattle["recent"]!!.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject.keys.sorted() },
        )
        /* 다시 읽어도 값이 그대로 */
        val again = SaveCodec.normalizeState(SaveCodec.parse(SaveCodec.exportText(st)), today = "2026-12-18")
        assertEquals(st.battle.badges, again.battle.badges)
        assertEquals(st.battle.party, again.battle.party)
        assertEquals(st.battle.moveCache, again.battle.moveCache)
        assertEquals(st.battle.recent.size, again.battle.recent.size)
        assertEquals(st.battle.recent[0].opponent, again.battle.recent[0].opponent)
        assertEquals(st.battle.trophy, again.battle.trophy)
        assertEquals(st.history.size, again.history.size)
        assertEquals(st.history[0].kind, "battle")
        assertEquals(st.history[0].note, again.history[0].note)
    }

    /* ── 14. 전체 전투 완주(난수 고정 시뮬레이션) ───── */
    @Test
    fun `전투 완주 - 관장전 3대3을 12시드로 끝까지 시뮬레이션해 승패와 로그, 이벤트가 정상`() {
        val p = pools()
        fun monFromPool(id: String, key: String, name: String, nature: String, rarity: String): Battle.BattleMon {
            val o = p[id]!!.jsonObject
            val types = (o["types"] as kotlinx.serialization.json.JsonArray).map { it.toString().trim('"') }
            val stats = poolStats(o)
            val moves = Battle.selectMoves4(poolList(o), types, stats)
            val entry = DexEntry().apply { this.key = key; speciesId = id.toInt(); this.name = name; this.nature = nature }
            return Battle.buildMyMon(entry, Battle.MonInfo(id.toInt(), types, stats, moves, rarity, false))
        }
        fun party() = listOf(
            monFromPool("130", "130", "갸라도스", "명랑", "rare"),
            monFromPool("94", "94", "팬텀", "조심", "rare"),
            monFromPool("25", "25", "피카츄", "성실", "common"),
        )
        for (seed in 1..12) {
            var s = seed * 7919L
            val rng: () -> Double = { s = (s * 16807L) % 2147483647L; (s - 1).toDouble() / 2147483646.0 }
            val opp = Battle.pickOpponent("2026-12-${(10 + seed).toString().padStart(2, '0')}", "gym")
            val b = Battle.createBattle("gym", party(), opp.party, "2026-12-18", rng)
            var guard = 0
            while (!b.ended && guard < 120) {
                val my = Battle.activeMon(b, "my")!!
                val usable = my.moves.indices.filter { my.moves[it].pp > 0 }
                val idx = if (usable.isNotEmpty()) usable[Math.floor(rng() * usable.size).toInt()] else -1
                val res = Battle.takeTurn(b, Battle.BattleAction("my", "move", idx), rng)
                for (e in res.events) assertTrue(e.type.isNotEmpty())
                guard += 1
            }
            assertTrue("seed $seed ended", b.ended)
            assertTrue(listOf("win", "lose", "draw").contains(b.result))
            assertTrue(b.turn <= 120)
            assertTrue(b.log.isNotEmpty())
            for (m in b.myParty) assertTrue(m.hp >= 0 && m.hp <= m.maxHp)
            for (m in b.oppParty) assertTrue(m.hp >= 0 && m.hp <= m.maxHp)
            val st = freshState()
            st.settings.battle.dailyCoinCap = 100
            val r = Battle.settle(
                st,
                Battle.SettleInfo(
                    tier = "gym", result = b.result!!, turns = b.turn,
                    party = b.myParty.map { it.key }, partyNames = b.myParty.map { it.name },
                    survivors = b.myParty.count { !it.fainted }, opponentName = opp.opponent!!.name,
                    opponentParty = b.oppParty.map { it.speciesId }, gymId = opp.opponent!!.badge,
                ),
            )
            assertEquals("gym", r.tier)
            assertTrue(r.coins == 15 || r.coins == 3)
            assertEquals(1, st.battle.recent.size)
        }
    }
}
