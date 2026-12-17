package io.github.jeonghunkim85.pokeroutine.game

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util

/**
 * 코인 상점·가방 — poke-routine/js/shop.js 를 그대로 옮긴 것.
 * 1 XP = 1 코인, 하루 목표 100% 달성 +30 코인 + 이상한 사탕 1개, 가방 되팔기는 구매가 100% 환불.
 */
object Shop {
    const val COIN_PER_XP = 1
    const val DAILY_GOAL_BONUS_COINS = 30
    const val DAILY_GOAL_BONUS_CANDY = 1
    const val CANDY_XP = 25.0

    data class Item(
        val id: String,
        val emoji: String,
        val name: String,
        val price: Int,
        val desc: String,
        val unique: Boolean = false,
        val egg: String? = null,
    )

    val SHOP_ITEMS = listOf(
        Item("candy", "🍬", "이상한 사탕", 60, "가방에서 쓰면 지금 키우는 포켓몬에게 +25 XP (부화·진화도 바로 돼요)"),
        Item("mint", "🌿", "성격 민트", 80, "부화한 포켓몬의 성격을 다른 성격으로 바꿔요 (알 상태에서는 쓸 수 없어요)"),
        Item("eggNormal", "🥚", "일반 알", 50, "아무 포켓몬이나 나오는 새 알 · 가방에서 쓰면 지금 알/포켓몬이 새 알로 바뀌어요", egg = "normal"),
        Item("eggGreat", "🥚", "고급 알", 150, "포획률 120 이하(희귀한 편)에서 나오는 알", egg = "great"),
        Item("eggRare", "🥚", "희귀 알", 300, "포획률 45 이하(스타터·준전설·전설)에서 나오는 알", egg = "rare"),
        Item("charm", "✨", "빛나는 부적", 400, "한 번 사면 영구 보유 · 이로치 부화 확률이 1/32 → 1/8로 올라요", unique = true),
    )

    fun itemOf(id: String): Item? = SHOP_ITEMS.firstOrNull { it.id == id }

    fun coinBalance(state: SaveState): Int = maxOf(0, state.coins)

    fun bagCount(state: SaveState, id: String): Int = maxOf(0, state.bag.get(id))

    fun bagTotal(state: SaveState): Int = SaveState.BAG_KEYS.sumOf { bagCount(state, it) }

    fun addBagItem(state: SaveState, id: String, n: Int): Int {
        if (!SaveState.BAG_KEYS.contains(id)) return 0
        val next = maxOf(0, minOf(999, bagCount(state, id) + n))
        state.bag.set(id, next)
        return next
    }

    data class CoinResult(val gained: Int = 0, val bonus: Int = 0, val candy: Int = 0)

    /**
     * 오늘 루틴 XP 와 같은 양(1 XP = 1 코인)을 코인으로 지급한다.
     * 하루 XP 상한이 없으므로 코인도 상한 없이 쌓인다.
     * log.coinsGranted 에 지금까지 준 몫을 남겨 체크 해제→재체크로 무한 파밍되지 않게 한다.
     * 하루 목표 100% 달성 시 보너스 코인 + 이상한 사탕 1개(하루 한 번).
     */
    fun reconcileCoins(state: SaveState): CoinResult {
        val key = state.meta.activeDate
        val log = state.dailyLogs[key] ?: return CoinResult()
        val stats = Game.dayStats(state, key)
        val target = Math.round(stats.xpEarned * COIN_PER_XP).toInt()
        val already = maxOf(0, log.coinsGranted)
        var gained = 0
        if (target > already) {
            val add = target - already
            state.coins = coinBalance(state) + add
            log.coinsGranted = already + add
            gained = add
        }
        val cleared = stats.total > 0 && (stats.done + stats.late) >= stats.goal
        var bonus = 0
        var candy = 0
        if ((cleared || stats.goalAchieved) && !log.goalBonusGranted) {
            state.coins = coinBalance(state) + DAILY_GOAL_BONUS_COINS
            log.goalBonusGranted = true
            addBagItem(state, "candy", DAILY_GOAL_BONUS_CANDY)
            bonus = DAILY_GOAL_BONUS_COINS
            candy = DAILY_GOAL_BONUS_CANDY
            val candyItem = itemOf("candy")
            History.addItem(
                state = state,
                kind = HistoryEntry.KIND_ITEM_GET,
                name = candyItem?.name ?: "이상한 사탕",
                emoji = candyItem?.emoji ?: "🍬",
                qty = DAILY_GOAL_BONUS_CANDY,
                coins = DAILY_GOAL_BONUS_COINS,
                itemId = "candy",
                source = "bonus",
                note = "하루 목표 100% 달성 보너스",
            )
        }
        return CoinResult(gained, bonus, candy)
    }

    data class BuyResult(
        val ok: Boolean,
        val reason: String? = null,
        val item: Item? = null,
        val count: Int = 0,
        val cost: Int = 0,
        val coins: Int = 0,
    )

    fun buyItem(state: SaveState, id: String, qty: Int = 1): BuyResult {
        val item = itemOf(id) ?: return BuyResult(false, "unknown")
        if (item.unique && state.shinyCharm) return BuyResult(false, "owned")
        val n = if (item.unique) 1 else maxOf(1, minOf(99, qty))
        val cost = item.price * n
        val coins = coinBalance(state)
        if (coins < cost) return BuyResult(false, "coins", item, n, cost, coins)
        state.coins = coins - cost
        if (item.unique) state.shinyCharm = true else addBagItem(state, item.id, n)
        History.addItem(
            state = state,
            kind = HistoryEntry.KIND_ITEM_GET,
            name = item.name,
            emoji = item.emoji,
            qty = n,
            coins = -cost,
            itemId = item.id,
            source = "shop",
            note = "상점에서 구매",
        )
        return BuyResult(true, null, item, n, cost, state.coins)
    }

    data class SellResult(
        val ok: Boolean,
        val reason: String? = null,
        val item: Item? = null,
        val count: Int = 0,
        val refund: Int = 0,
    )

    /** 가방 아이템 되팔기 — 구매가를 100% 그대로 코인으로 돌려받는다. 빛나는 부적은 보유 플래그를 끈다. */
    fun sellItem(state: SaveState, id: String, n: Int = 1): SellResult {
        val item = itemOf(id) ?: return SellResult(false, "unknown")
        if (item.unique) {
            if (!state.shinyCharm) return SellResult(false, "empty", item)
            state.shinyCharm = false
            state.coins = coinBalance(state) + item.price
            History.addItem(
                state = state, kind = HistoryEntry.KIND_ITEM_SELL, name = item.name, emoji = item.emoji,
                qty = 1, coins = item.price, itemId = item.id, source = "sell", note = "되팔기",
            )
            return SellResult(true, null, item, 1, item.price)
        }
        val have = bagCount(state, id)
        if (have < 1) return SellResult(false, "empty", item)
        val count = maxOf(1, minOf(n, have))
        val refund = item.price * count
        addBagItem(state, id, -count)
        state.coins = coinBalance(state) + refund
        History.addItem(
            state = state, kind = HistoryEntry.KIND_ITEM_SELL, name = item.name, emoji = item.emoji,
            qty = count, coins = refund, itemId = item.id, source = "sell", note = "되팔기",
        )
        return SellResult(true, null, item, count, refund)
    }

    data class UseResult(
        val ok: Boolean,
        val reason: String? = null,
        val granted: Double = 0.0,
        val from: String? = null,
        val to: String? = null,
        val tier: String? = null,
        val prevName: String? = null,
    )

    /** 🍬 이상한 사탕 — 현재 포켓몬에게 +25 XP (부화·진화·졸업은 다음 reconcileProgression 에서 처리) */
    fun useCandy(state: SaveState): UseResult {
        if (bagCount(state, "candy") < 1) return UseResult(false, "empty")
        if (state.pokemon.current == null) return UseResult(false, "no-pokemon")
        addBagItem(state, "candy", -1)
        val granted = Game.grantXp(state, CANDY_XP)
        val candy = itemOf("candy")
        History.addItem(
            state = state, kind = HistoryEntry.KIND_ITEM_USE, name = candy?.name ?: "이상한 사탕",
            emoji = candy?.emoji ?: "🍬", qty = 1, xp = granted, itemId = "candy", source = "use",
            note = "지금 포켓몬에게 XP",
        )
        return UseResult(true, null, granted)
    }

    /** 🌿 성격 민트 — 부화한 포켓몬의 성격을 25종 중 다른 성격으로 바꾼다 */
    fun useMint(state: SaveState): UseResult {
        if (bagCount(state, "mint") < 1) return UseResult(false, "empty")
        val p = state.pokemon.current
        if (p == null || p.stage == CurrentPokemon.STAGE_EGG || p.speciesId == null) return UseResult(false, "egg")
        val pool = Game.NATURES.filter { it != p.nature }
        if (pool.isEmpty()) return UseResult(false, "egg")
        addBagItem(state, "mint", -1)
        val from = p.nature
        val to = pool[Game.random.nextInt(pool.size)]
        p.nature = to
        val mint = itemOf("mint")
        History.addItem(
            state = state, kind = HistoryEntry.KIND_ITEM_USE, name = mint?.name ?: "성격 민트",
            emoji = mint?.emoji ?: "🌿", qty = 1, itemId = "mint", source = "use", note = "성격 $from → $to",
        )
        return UseResult(true, null, 0.0, from, to)
    }

    /**
     * 🥚 등급별 알 — 가방의 알을 하나 써서 지금 알/포켓몬을 새 알로 교체한다.
     * (이미 도감에 등록된 진화 단계는 도감에 그대로 남는다.)
     */
    fun useEgg(state: SaveState, id: String): UseResult {
        val item = itemOf(id)
        if (item == null || item.egg == null) return UseResult(false, "unknown")
        if (bagCount(state, id) < 1) return UseResult(false, "empty")
        val key = state.meta.activeDate
        val stats = Game.dayStats(state, key)
        val prev = state.pokemon.current
        addBagItem(state, id, -1)
        val egg = Game.newEgg(state, xpBaseDate = key, xpBaseDayValue = stats.xpEarned, eggTier = item.egg)
        state.pokemon.current = egg
        History.addItem(
            state = state, kind = HistoryEntry.KIND_ITEM_USE, name = item.name, emoji = item.emoji,
            qty = 1, itemId = item.id, source = "use",
            note = if (prev != null) "${if (prev.stage == CurrentPokemon.STAGE_EGG) "알" else prev.name.ifEmpty { "포켓몬" }} → 새 알" else "새 알로 교체",
        )
        return UseResult(
            ok = true,
            tier = item.egg,
            prevName = prev?.let { if (it.stage == CurrentPokemon.STAGE_EGG) "알" else it.name.ifEmpty { "포켓몬" } },
        )
    }

    /** 화면에서 "몇 개 완료"만 세는 데 쓰는 작은 도우미 */
    fun doneCount(log: io.github.jeonghunkim85.pokeroutine.data.DailyLog?): Int =
        log?.items?.count { it.status == LogItem.STATUS_DONE || it.status == LogItem.STATUS_LATE } ?: 0
}
