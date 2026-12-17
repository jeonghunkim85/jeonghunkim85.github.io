package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import io.github.jeonghunkim85.pokeroutine.ui.dexMatches
import io.github.jeonghunkim85.pokeroutine.ui.dexRarityId
import io.github.jeonghunkim85.pokeroutine.ui.rarityMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 도감 필터 단위 테스트 — 세대·등급·이로치·검색 AND 조건.
 * 웹앱 `poke-routine/test/rarity.test.mjs` 의 dexMatches 와 같은 규칙·기대값을 쓴다.
 */
class DexFilterTest {

    private fun entry(
        speciesId: Int = 39,
        dexNo: Int = 39,
        name: String = "푸린",
        finalId: Int = 40,
        isShiny: Boolean = false,
        stage: Int = 2,
        stageCount: Int = 3,
    ) = DexEntry().apply {
        this.key = "$speciesId"
        this.id = "dx$speciesId"
        this.speciesId = speciesId
        this.dexNo = dexNo
        this.name = name
        this.finalId = finalId
        this.isShiny = isShiny
        this.stage = stage
        this.stageCount = stageCount
    }

    private fun match(
        e: DexEntry,
        gen: Int = 0,
        shinyOnly: Boolean = false,
        rarityFilter: String = "all",
        rarityKey: String? = null,
        query: String = "",
    ) = dexMatches(e, gen, shinyOnly, rarityFilter, rarityKey, query)

    @Test
    fun `등급 필터 - 전체는 모두 통과하고 지정 등급만 남는다`() {
        assertTrue(match(entry(), rarityFilter = "all", rarityKey = "uncommon"))
        assertTrue(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon"))
        assertFalse(match(entry(), rarityFilter = "rare", rarityKey = "uncommon"))
        // 등급을 아직 모르면(null) 등급 필터에서는 빠진다
        assertFalse(match(entry(), rarityFilter = "uncommon", rarityKey = null))
        assertTrue(match(entry(), rarityFilter = "all", rarityKey = null))
        assertTrue(rarityMatches("legendary", "legendary"))
        assertFalse(rarityMatches(null, "legendary"))
    }

    @Test
    fun `등급 다섯 값이 모두 동작한다`() {
        for (r in PokeApi.Rarity.entries) {
            assertTrue("${r.key} 불일치", match(entry(), rarityFilter = r.key, rarityKey = r.key))
        }
        assertTrue(rarityMatches("mythical", "mythical"))
        assertFalse(rarityMatches("legendary", "mythical"))
    }

    @Test
    fun `등급 필터는 세대·이로치·검색과 AND 로 함께 걸린다`() {
        val mew = entry(speciesId = 151, dexNo = 151, name = "뮤", finalId = 151)
        assertTrue(match(mew, gen = 1, rarityFilter = "mythical", rarityKey = "mythical"))
        assertFalse(match(mew, gen = 2, rarityFilter = "mythical", rarityKey = "mythical"))

        assertFalse(match(entry(isShiny = false), shinyOnly = true, rarityFilter = "uncommon", rarityKey = "uncommon"))
        assertTrue(match(entry(isShiny = true), shinyOnly = true, rarityFilter = "uncommon", rarityKey = "uncommon"))

        assertTrue(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon", query = "푸린"))
        assertTrue(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon", query = "0039"))
        assertTrue(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon", query = "39"))
        assertTrue(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon", query = "No.0039"))
        assertFalse(match(entry(), rarityFilter = "uncommon", rarityKey = "uncommon", query = "뮤"))
    }

    @Test
    fun `등급 기준 종은 배지와 같이 최종형이다`() {
        assertEquals(40, dexRarityId(entry(finalId = 40, speciesId = 39)))
        // 최종형 id 가 없으면 자기 종으로 본다
        assertEquals(39, dexRarityId(entry(finalId = 0, speciesId = 39)))
        // 종을 모르는 알 단계 항목
        assertEquals(0, dexRarityId(entry(finalId = 0, speciesId = 0)))
    }
}
