package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * '도감 미보유 우선' 단위 테스트 — 웹앱 `poke-routine/test/branch.test.mjs` 와 같은 기대값.
 *  - 알에서 종 뽑기(pickRandomSpeciesId·pickEggSpeciesId): 도감에 없는 종 우선, 다 모으면 전체 fallback
 *  - 분기 진화(pickEvolutionBranch): 직접 미보유 + 하위에 미보유가 있는 분기 우선, 다 모으면 전체 fallback
 */
class OwnedPriorityTest {

    private fun species(id: Int, cap: Int = 45) = PokeApi.Species(
        id = id,
        ko = "종$id",
        en = "sp$id",
        cap = cap,
        chainId = 1,
        from = null,
        gen = 1,
        isLegendary = false,
        isMythical = false,
        captureRate = cap,
        color = "red",
    )

    private fun node(id: Int, vararg children: PokeApi.ChainNode) =
        PokeApi.ChainNode(id = id, en = "n$id", lvl = 16, trig = "level-up", to = children.toList())

    private val eeveeBranches = listOf(134, 135, 136, 196, 197, 470, 471, 700).map { node(it) }

    @After
    fun tearDown() {
        PokeApi.speciesCache.clear()
    }

    /* ── 알 종 뽑기 ──────────────────────────────── */

    @Test
    fun `pickRandomSpeciesId — 일부 보유면 도감에 없는 종만 뽑는다`() {
        for (id in 1..5) PokeApi.speciesCache[id] = species(id, cap = 45)
        val owned = setOf(1, 2, 4, 5)
        repeat(50) {
            assertEquals(3, PokeApi.pickRandomSpeciesId(maxCap = 45, ownedIds = owned))
        }
    }

    @Test
    fun `pickRandomSpeciesId — 도감을 다 모으면 전체에서 뽑는다(fallback)`() {
        for (id in 1..5) PokeApi.speciesCache[id] = species(id, cap = 45)
        val owned = setOf(1, 2, 3, 4, 5)
        val picked = mutableSetOf<Int>()
        repeat(50) {
            val id = PokeApi.pickRandomSpeciesId(maxCap = 45, ownedIds = owned)
            assertTrue("뽑힌 번호: $id", id in 1..5)
            picked.add(id)
        }
        assertTrue("fallback 이면 여러 종이 나와야 한다: $picked", picked.size > 1)
    }

    @Test
    fun `pickRandomSpeciesId — 등급 조건에 미보유 종이 없으면 보유 종으로 fallback`() {
        /* 1·2·4·5 는 포획률 45, 3 은 120 → 희귀 알(45) 후보에서 3 은 빠진다 */
        for (id in listOf(1, 2, 4, 5)) PokeApi.speciesCache[id] = species(id, cap = 45)
        PokeApi.speciesCache[3] = species(3, cap = 120)
        val owned = setOf(1, 2, 3, 4, 5)
        repeat(30) {
            val id = PokeApi.pickRandomSpeciesId(maxCap = 45, ownedIds = owned)
            assertTrue("등급 조건(포획률 45 이하) 종이어야 함: $id", id in listOf(1, 2, 4, 5))
        }
    }

    @Test
    fun `pickEggSpeciesId — 일반 알에서도 도감에 없는 종을 먼저 뽑는다`() = kotlinx.coroutines.runBlocking {
        /* 종 캐시가 비어 있어도(모르는 종 가중치 110) 25번만 빼고 전부 보유 → 25번만 나온다 */
        val owned = (1..PokeApi.MAX_DEX).filter { it != 25 }.toSet()
        repeat(20) {
            assertEquals(25, PokeApi.pickEggSpeciesId(null, owned))
        }
    }

    @Test
    fun `pickWeightedSpecies — 미보유 우선과 전체 fallback 을 가중치 표에서도 지킨다`() {
        val weights = IntArray(6)
        for (id in 1..5) weights[id] = 10
        repeat(30) {
            assertEquals(5, PokeApi.pickWeightedSpecies(weights, setOf(1, 2, 3, 4)))
        }
        val picked = mutableSetOf<Int>()
        repeat(30) {
            val id = PokeApi.pickWeightedSpecies(weights, setOf(1, 2, 3, 4, 5))
            assertTrue("뽑힌 번호: $id", id in 1..5)
            picked.add(id)
        }
        assertTrue(picked.size > 1)
        /* 가중치 0 인 종은 미보유여도 후보가 아니다 — 1번(가중치 0)만 미보유면 보유 종으로 fallback */
        weights[1] = 0
        repeat(20) {
            val id = PokeApi.pickWeightedSpecies(weights, setOf(2, 3, 4, 5))
            assertTrue("가중치 0 인 1번이 나오면 안 된다: $id", id in 2..5)
        }
    }

    /* ── 분기 진화 ──────────────────────────────── */

    @Test
    fun `pickEvolutionBranch — 이브이 8갈래 중 일부 보유면 미보유 진화형만 고른다`() {
        val owned = setOf(134, 135, 136)
        val fresh = setOf(196, 197, 470, 471, 700)
        val picked = mutableSetOf<Int>()
        repeat(50) {
            val branch = PokeApi.pickEvolutionBranch(eeveeBranches, owned)!!
            assertTrue("미보유 진화형이어야 함: ${branch.id}", branch.id in fresh)
            picked.add(branch.id)
        }
        assertTrue("미보유 후보 여러 갈래가 나와야 한다: $picked", picked.size > 1)
    }

    @Test
    fun `pickEvolutionBranch — 이브이 8종을 다 모으면 전체에서 고른다`() {
        val owned = setOf(134, 135, 136, 196, 197, 470, 471, 700)
        val picked = mutableSetOf<Int>()
        repeat(50) {
            val branch = PokeApi.pickEvolutionBranch(eeveeBranches, owned)!!
            assertTrue("분기 안의 종이어야 함: ${branch.id}", branch.id in owned)
            picked.add(branch.id)
        }
        assertTrue(picked.size > 1)
        /* 항상 0 을 돌려주는 난수 → 첫 갈래 */
        val firstOnly = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
        }
        assertEquals(134, PokeApi.pickEvolutionBranch(eeveeBranches, owned, firstOnly)!!.id)
    }

    @Test
    fun `pickEvolutionBranch — 3단계 분기는 다음 단계가 보유여도 하위에 미보유가 있으면 그 갈래를 고른다`() {
        val c903 = node(903)
        val c904 = node(904)
        val c905 = node(905)
        val c901 = node(901, c903, c904)
        val c902 = node(902, c905)
        val options = listOf(c901, c902)
        /* 900·901·902·904·905 보유, 903 만 미보유 → 901 갈래(하위 903) */
        val owned = setOf(900, 901, 902, 904, 905)
        repeat(30) {
            assertEquals(901, PokeApi.pickEvolutionBranch(options, owned)!!.id)
        }
        /* 903 까지 모으면 전체에서 무작위 */
        val all = owned + 903
        val picked = mutableSetOf<Int>()
        repeat(50) {
            val id = PokeApi.pickEvolutionBranch(options, all)!!.id
            assertTrue("분기 안: $id", id in setOf(901, 902))
            picked.add(id)
        }
        assertTrue(picked.size > 1)
    }

    @Test
    fun `pickEvolutionBranch — ownedIds 가 없으면 예전처럼 전체 분기에서 고른다`() {
        val picked = mutableSetOf<Int>()
        repeat(50) {
            val id = PokeApi.pickEvolutionBranch(eeveeBranches, null)!!.id
            assertTrue("분기 안: $id", id in setOf(134, 135, 136, 196, 197, 470, 471, 700))
            picked.add(id)
        }
        assertTrue(picked.size > 1)
        assertEquals(null, PokeApi.pickEvolutionBranch(emptyList(), setOf(1)))
    }

    /* ── Game.ownedSpeciesIds ───────────────────── */

    @Test
    fun `ownedSpeciesIds — 도감 항목의 speciesId 만 모은다`() {
        val st = io.github.jeonghunkim85.pokeroutine.data.SaveCodec.createDefaultState(
            now = "2026-12-17T00:00:00.000Z",
            today = "2026-12-17",
        )
        st.pokemon.pokedex.add(DexEntry().apply { speciesId = 133 })
        st.pokemon.pokedex.add(DexEntry().apply { speciesId = 134; isShiny = true })
        st.pokemon.pokedex.add(DexEntry().apply { speciesId = 0 })
        assertEquals(setOf(133, 134), Game.ownedSpeciesIds(st))
        assertEquals(emptySet<Int>(), Game.ownedSpeciesIds(
            io.github.jeonghunkim85.pokeroutine.data.SaveCodec.createDefaultState(
                now = "2026-12-17T00:00:00.000Z",
                today = "2026-12-17",
            ),
        ))
    }
}
