package io.github.jeonghunkim85.pokeroutine.data

/**
 * ⚔️ 배틀 세이브 스키마(v2) — 웹앱 `poke-routine/js/store.js` 의 BATTLE_* 상수·clamp·make* 를 그대로 옮긴 것.
 * 규칙 계산(game/Battle.kt)과 세이브 읽기/쓰기(SaveCodec.kt)가 같은 기본값·범위를 쓰도록 한 곳에 모은다.
 */
object BattleSchema {
    val TICKET_MODES = listOf("goal", "check")
    val BADGES = listOf("fire", "grass", "water", "psychic")
    val TIERS = listOf("practice", "gym", "champion")
    val RESULTS = listOf("win", "lose", "draw")

    const val TICKET_MIN = 1
    const val TICKET_MAX = 5
    const val COIN_CAP_MIN = 0
    const val COIN_CAP_MAX = 100
    const val MOVE_CACHE_MAX = 120
    const val RECENT_MAX = 20

    const val DEFAULT_ENABLED = true
    const val DEFAULT_TICKET_MODE = "goal"
    const val DEFAULT_MAX_TICKETS = 2
    const val DEFAULT_DAILY_COIN_CAP = 40
    const val DEFAULT_PRACTICE = false

    /** 웹 clampBattleTickets — null·빈 값은 기본값(2), 숫자는 반올림 후 1~5 */
    fun clampTickets(v: Int?): Int {
        if (v == null) return DEFAULT_MAX_TICKETS
        return Util.clamp(v, TICKET_MIN, TICKET_MAX)
    }

    /** 웹 clampBattleCoinCap — 0~100, 10 단위로 반올림(예: 37 → 40) */
    fun clampCoinCap(v: Int?): Int {
        if (v == null) return DEFAULT_DAILY_COIN_CAP
        val rounded = Math.round(v / 10.0).toInt() * 10
        return Util.clamp(rounded, COIN_CAP_MIN, COIN_CAP_MAX)
    }

    /** 웹 makeBattleSettings 와 같은 기본값·범위 보정 */
    fun makeSettings(src: BattleSettings?): BattleSettings {
        val s = src ?: BattleSettings()
        return BattleSettings().apply {
            enabled = s.enabled
            ticketMode = if (TICKET_MODES.contains(s.ticketMode)) s.ticketMode else DEFAULT_TICKET_MODE
            maxTickets = clampTickets(s.maxTickets)
            dailyCoinCap = clampCoinCap(s.dailyCoinCap)
            practice = s.practice
        }
    }

    /** 웹 makeBattleState 와 같은 정리 — 없는 key·중복·7번째 파티 칸을 버리고 날짜가 다르면 일일 값만 0으로 */
    fun normalizeBattleState(
        src: BattleState?,
        activeDate: String?,
        pokedexKeys: Set<String>? = null,
    ): BattleState {
        val raw = src ?: BattleState()
        val today = if (Util.isDateKey(activeDate)) activeDate!! else Util.dateKey()
        val sameDay = raw.date == today
        val party = mutableListOf<String>()
        for (k in raw.party) {
            val key = k
            if (party.contains(key)) continue
            if (pokedexKeys != null && !pokedexKeys.contains(key)) continue
            party.add(key)
            if (party.size >= 6) break
        }
        val moveCache = LinkedHashMap<String, List<String>>()
        var n = 0
        for ((sid, list) in raw.moveCache) {
            if (n >= MOVE_CACHE_MAX) break
            if (!Regex("^\\d+$").matches(sid)) continue
            if (list.size != 4) continue
            val moves = list.map { it.take(40) }
            if (moves.distinct().size != 4) continue
            moveCache[sid] = moves
            n += 1
        }
        val badges = mutableListOf<String>()
        for (b in raw.badges) if (BADGES.contains(b) && !badges.contains(b)) badges.add(b)
        val recent = mutableListOf<BattleRecent>()
        for (r in raw.recent) {
            val norm = normalizeRecent(r) ?: continue
            recent.add(norm)
            if (recent.size >= RECENT_MAX) break
        }
        return BattleState().apply {
            date = today
            usedToday = if (sameDay) maxOf(0, raw.usedToday) else 0
            coinsToday = if (sameDay) maxOf(0, minOf(COIN_CAP_MAX, raw.coinsToday)) else 0
            winsToday = if (sameDay) maxOf(0, raw.winsToday) else 0
            lossesToday = if (sameDay) maxOf(0, raw.lossesToday) else 0
            this.badges = badges
            trophy = raw.trophy
            this.party = party
            this.moveCache = moveCache
            this.recent = recent
        }
    }

    /** 웹 normRecentBattle — tier·result 가 정해진 값이 아니면 버린다 */
    fun normalizeRecent(raw: BattleRecent?): BattleRecent? {
        val r = raw ?: return null
        if (!TIERS.contains(r.tier)) return null
        if (!RESULTS.contains(r.result)) return null
        return BattleRecent().apply {
            at = r.at
            date = r.date?.takeIf { Util.isDateKey(it) }
            time = r.time.takeIf { Util.isTimeString(it) } ?: "00:00"
            tier = r.tier
            result = r.result
            turns = maxOf(0, r.turns)
            coins = maxOf(0, r.coins)
            party = r.party.take(6).map { it }.toMutableList()
            survivors = maxOf(0, r.survivors)
            opponent = r.opponent.take(40)
            opponentParty = r.opponentParty.take(6).toMutableList()
            badge = r.badge?.take(20)
        }
    }

    /** 세이브 v1 → v2: 없는 battle 블록·설정을 기본값으로 채운다 */
    fun defaultSettings(): BattleSettings = makeSettings(null)

    fun defaultState(today: String): BattleState = normalizeBattleState(null, today, emptySet())
}
