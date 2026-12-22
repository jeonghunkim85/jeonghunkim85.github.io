package io.github.jeonghunkim85.pokeroutine.game

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Settings
import io.github.jeonghunkim85.pokeroutine.data.Util

/**
 * 코인 상점·가방 — poke-routine/js/shop.js 를 그대로 옮긴 것.
 * 1 XP = 1 코인, 하루 목표 100% 달성 +30 코인 + 이상한 사탕 1개, 가방 되팔기는 구매가 100% 환불.
 */
object Shop {
    const val COIN_PER_XP = Game.COIN_PER_XP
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
     *
     * 체크할 때는 Game.toggleItem 이 이미 지급하면서 기록(coin_xp)까지 남기고,
     * 여기서 새로 늘어나는 몫은 성장 설정·항목 추가/삭제 같은 바깥 변화(또는 예전 세이브 소급)다 —
     * 그것도 '오늘 루틴 XP 정산' 한 줄로 기록한다(웹 shop.js 와 같은 규칙).
     */
    fun reconcileCoins(state: SaveState): CoinResult {
        val key = state.meta.activeDate
        val log = state.dailyLogs[key] ?: return CoinResult()
        val stats = Game.dayStats(state, key)
        var gained = 0
        val add = Game.grantRoutineCoins(state)
        if (add > 0) {
            gained = add
            History.add(
                state = state,
                kind = HistoryEntry.KIND_COIN_XP,
                name = "오늘 루틴 XP 정산",
                emoji = "🪙",
                qty = 1,
                xp = add.toDouble(),
                coins = add,
                source = "routine",
                note = "루틴 설정·항목 변경 반영",
            )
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

    /* ── 도감 마일스톤 보너스 ─────────────────────────
     * 웹앱 js/shop.js 와 같은 규칙. 도감(컬렉션)의 고유 포켓몬 등록 수(pokedex.size — 도감 화면·통계의
     * '도감 N종' 카운트와 같고 이로치는 별도 항목으로 한 마리씩 센다)가 설정된 단위(기본 10마리)에
     * 도달할 때마다(10·20·30…) 보너스 코인(기본 200)을 지급한다.
     * state.dexMilestone.reached 에 마지막으로 정산한 도감 수(단위 배수)를 두어 중복 지급을 막고,
     * 기존 세이브·단위 설정 변경 때는 소급 폭주 없이 현재 이하 기준으로만 맞춘다. */
    data class DexMilestoneConfig(val unit: Int, val coins: Int)

    data class DexMilestoneResult(
        val granted: Int = 0,
        val coins: Int = 0,
        val milestones: List<Int> = emptyList(),
        val count: Int = 0,
    )

    fun dexCount(state: SaveState): Int = state.pokemon.pokedex.size

    fun dexMilestoneConfig(state: SaveState): DexMilestoneConfig {
        val unit = Util.clamp(state.settings.dexMilestoneUnit, Settings.DEX_MILESTONE_UNIT_MIN, Settings.DEX_MILESTONE_UNIT_MAX)
        val coins = Util.clamp(state.settings.dexMilestoneCoins, 0, Settings.DEX_MILESTONE_COINS_MAX)
        return DexMilestoneConfig(unit, coins)
    }

    /** 지금 도감 수에서 이미 지나온 단위(예: 도감 27마리·단위 10 → 20) */
    fun dexMilestoneFloor(count: Int, unit: Int): Int {
        val u = maxOf(1, unit)
        return (maxOf(0, count) / u) * u
    }

    /** 다음 보너스를 받을 단위(예: 도감 27마리·단위 10 → 30) */
    fun nextDexMilestone(count: Int, unit: Int): Int {
        val u = maxOf(1, unit)
        return (maxOf(0, count) / u + 1) * u
    }

    /** 기준점을 현재 도감 수 이하로 다시 맞춘다(지급 없음) — 기존 세이브 마이그레이션·단위/코인 설정 변경 때 */
    fun rebaseDexMilestone(state: SaveState): Int {
        val unit = dexMilestoneConfig(state).unit
        val base = dexMilestoneFloor(dexCount(state), unit)
        state.dexMilestone.reached = base
        return base
    }

    /**
     * 도감이 늘어 새 단위 구간을 넘었으면 그만큼 보너스 코인을 지급하고 기록에 남긴다.
     * · reached 가 현재 단위의 배수가 아니거나 현재보다 크면(다른 기기에서 단위가 바뀐 세이브 등)
     *   소급 폭주 없이 현재 기준으로 맞추기만 한다.
     * · 코인이 0이면 꺼진 설정 — 지급하지 않고 기준만 앞으로 옮긴다.
     */
    fun reconcileDexMilestone(state: SaveState): DexMilestoneResult {
        val cfg = dexMilestoneConfig(state)
        val count = state.pokemon.pokedex.size
        val current = dexMilestoneFloor(count, cfg.unit)
        var reached = maxOf(0, state.dexMilestone.reached)
        if (reached % cfg.unit != 0 || reached > current) reached = current
        var granted = 0
        val milestones = mutableListOf<Int>()
        if (current > reached) {
            val steps = (current - reached) / cfg.unit
            for (i in 1..steps) {
                val milestone = reached + cfg.unit * i
                if (cfg.coins > 0) {
                    state.coins = coinBalance(state) + cfg.coins
                    granted += cfg.coins
                    milestones.add(milestone)
                    History.addItem(
                        state = state,
                        kind = HistoryEntry.KIND_ITEM_GET,
                        name = "도감 ${milestone}마리 달성 보너스",
                        emoji = "🏅",
                        qty = 1,
                        coins = cfg.coins,
                        itemId = null,
                        source = "dex_milestone",
                        note = "도감 ${milestone}마리 달성",
                    )
                }
            }
            reached = current
        }
        state.dexMilestone.reached = reached
        return DexMilestoneResult(granted = granted, coins = cfg.coins, milestones = milestones, count = count)
    }

    /**
     * 도감 마일스톤 알림 문구 — 코인이 실제로 지급된 단위마다 한 줄씩(오름차순). v2.1.4.
     * 예: ["🎉 도감 10마리 달성! +200 🪙"] · 한 번에 여러 단위를 건너뛰면 ["🎉 도감 10마리 달성! +200 🪙", "🎉 도감 20마리 달성! +200 🪙"]
     * 웹앱 js/shop.js dexMilestoneMessages 와 같은 규칙·같은 문구를 쓴다.
     */
    fun dexMilestoneMessages(res: DexMilestoneResult): List<String> {
        if (res.milestones.isEmpty() || res.coins <= 0) return emptyList()
        return res.milestones.sorted().map { "🎉 도감 ${it}마리 달성! +${res.coins} 🪙" }
    }

    /**
     * 상점 '빛나는 부적' 카드·보유 섹션에 보여 줄 이로치 천장 한 줄 — 웹앱 shop.js shinyPityLine 과 같은 문구.
     * 예: 부적 보유 "보유 중 · 천장 3 / 12 · 다음 알 12.5%" · 미보유 "천장 3 / 40 · 다음 알 3.1%"
     * 하드 천장 직전(확률 100%)이면 "다음 알 100% 확정!". 확률·상수는 Game.shinyPityInfo 를 그대로 쓴다.
     */
    fun shinyPityLine(state: SaveState): String {
        val info = Game.shinyPityInfo(state)
        val next = if (info.guaranteed) "다음 알 100% 확정!"
        else "다음 알 ${String.format(java.util.Locale.US, "%.1f", info.rate * 100)}%"
        return "${if (info.hasCharm) "보유 중 · " else ""}천장 ${info.progress} / ${info.cap} · $next"
    }

    /** 부모님 설정 — 단위·코인을 바꾸고 기준점을 현재 도감 수 이하로 맞춘다(소급 지급 없음) */
    fun setDexMilestoneSettings(state: SaveState, unit: Int, coins: Int): DexMilestoneConfig {
        state.settings.dexMilestoneUnit = Util.clamp(unit, Settings.DEX_MILESTONE_UNIT_MIN, Settings.DEX_MILESTONE_UNIT_MAX)
        state.settings.dexMilestoneCoins = Util.clamp(coins, 0, Settings.DEX_MILESTONE_COINS_MAX)
        rebaseDexMilestone(state)
        return dexMilestoneConfig(state)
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
