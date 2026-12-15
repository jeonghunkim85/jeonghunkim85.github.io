package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 포켓몬 등급(일반·고급·희귀·전설·환상) 단위 테스트.
 * 웹앱 `poke-routine/test/rarity.test.mjs` 와 같은 기준·같은 기대값을 쓴다.
 * 기준: PokéAPI pokemon-species 의 is_mythical → 환상, is_legendary → 전설,
 *       capture_rate ≤ 45 → 희귀, ≤ 120 → 고급, 그 외 → 일반.
 */
class RarityTest {

    private fun species(
        id: Int = 1,
        cap: Int = 255,
        isLegendary: Boolean = false,
        isMythical: Boolean = false,
        captureRate: Int = cap,
    ) = PokeApi.Species(
        id = id,
        ko = "테스트",
        en = "test",
        cap = cap,
        chainId = 1,
        from = null,
        gen = 1,
        isLegendary = isLegendary,
        isMythical = isMythical,
        captureRate = captureRate,
        color = "red",
    )

    @Test
    fun `등급 다섯 가지와 한글 라벨`() {
        assertEquals(
            listOf("common", "uncommon", "rare", "legendary", "mythical"),
            PokeApi.Rarity.entries.map { it.key },
        )
        assertEquals(
            listOf("일반", "고급", "희귀", "전설", "환상"),
            PokeApi.Rarity.entries.map { it.label },
        )
    }

    @Test
    fun `환상이 전설보다 먼저 — 둘 다면 환상`() {
        assertEquals(PokeApi.Rarity.MYTHICAL, PokeApi.Rarity.of(species(isLegendary = true, isMythical = true, captureRate = 3)))
        assertEquals(PokeApi.Rarity.LEGENDARY, PokeApi.Rarity.of(species(isLegendary = true, captureRate = 3)))
        assertEquals(PokeApi.Rarity.MYTHICAL, PokeApi.Rarity.of(species(isMythical = true, captureRate = 45)))
    }

    @Test
    fun `포획률 경계 — 45 이하 희귀, 46~120 고급, 121 이상 일반`() {
        fun of(cap: Int) = PokeApi.Rarity.of(species(cap = cap, captureRate = cap))
        assertEquals(PokeApi.Rarity.RARE, of(3))
        assertEquals(PokeApi.Rarity.RARE, of(45))
        assertEquals(PokeApi.Rarity.UNCOMMON, of(46))
        assertEquals(PokeApi.Rarity.UNCOMMON, of(120))
        assertEquals(PokeApi.Rarity.COMMON, of(121))
        assertEquals(PokeApi.Rarity.COMMON, of(255))
    }

    @Test
    fun `종 정보가 없으면 일반`() {
        assertEquals(PokeApi.Rarity.COMMON, PokeApi.Rarity.of(null))
    }

    @Test
    fun `전설·환상이면 legendary 편의 속성도 참 — 알 뽑기 가중치가 그대로 동작`() {
        assertTrue(species(isLegendary = true, captureRate = 3).legendary)
        assertTrue(species(isMythical = true, captureRate = 3).legendary)
        assertFalse(species(captureRate = 200).legendary)
    }

    @Test
    fun `Species 의 rarity 속성은 Rarity of 와 같다`() {
        val sp = species(isMythical = true, captureRate = 45)
        assertEquals(PokeApi.Rarity.MYTHICAL, sp.rarity)
        assertEquals(PokeApi.Rarity.LEGENDARY, species(isLegendary = true, captureRate = 3).rarity)
    }

    @Test
    fun `예전 디스크 캐시(등급 필드 없음)는 캐시 미스로 본다 — PokéAPI 재조회로 보강`() {
        val legacy = buildJsonObject {
            put("ko", "뮤")
            put("en", "mew")
            put("cap", 45)
            put("chainId", 68)
            put("gen", 1)
            put("legendary", "true")
            put("color", "pink")
        }
        assertFalse(PokeApi.isRarityComplete(legacy))

        val fresh = buildJsonObject {
            put("ko", "뮤")
            put("en", "mew")
            put("cap", 45)
            put("chainId", 68)
            put("gen", 1)
            put("legendary", "true")
            put("isLegendary", "false")
            put("isMythical", "true")
            put("captureRate", 45)
            put("color", "pink")
        }
        assertTrue(PokeApi.isRarityComplete(fresh))
    }
}
