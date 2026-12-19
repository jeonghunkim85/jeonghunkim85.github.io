package io.github.jeonghunkim85.pokeroutine.game

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 활동 기록 — poke-routine/js/history.js 를 그대로 옮긴 것.
 *
 * 세이브(state.history)에 최신이 앞으로 쌓고, 보관 규칙도 웹앱과 같다.
 *  · [KEEP_DAYS] 보다 오래된 기록은 버린다.
 *  · 전체 [MAX] 를 넘으면 최근 [MIN_DAYS] 는 절대 자르지 않고, 그보다 오래된 것부터 덜어 낸다.
 *  · kind: item_get | item_use | item_sell | pokemon | battle | coin_xp
 *    coin_xp — 루틴 체크/해제·소급 등으로 코인·XP가 늘거나 줄었을 때(coins·xp 는 부호 있는 증감).
 */
object History {
    const val KEEP_DAYS = 7
    const val MIN_DAYS = 3
    /** 전체 보관 상한 — v2.1.2: 루틴 체크마다 코인·XP 줄이 쌓이므로 200 → 500 (웹 v1.6.2 와 같은 값) */
    const val MAX = 500

    val EGG_TIER_TEXT = mapOf("normal" to "일반 알", "great" to "고급 알", "rare" to "희귀 알")
    val KIND_TEXT = mapOf(
        HistoryEntry.KIND_ITEM_GET to "아이템 획득",
        HistoryEntry.KIND_ITEM_USE to "아이템 사용",
        HistoryEntry.KIND_ITEM_SELL to "아이템 판매",
        HistoryEntry.KIND_POKEMON to "포켓몬 획득",
        HistoryEntry.KIND_BATTLE to "배틀",
        HistoryEntry.KIND_COIN_XP to "코인·XP",
    )

    /** 기록 보기 필터 칩 — 전체 / 코인·XP / 포켓몬 / 아이템 / 배틀 (웹 HISTORY_FILTERS 와 같다) */
    data class HistoryFilter(val id: String, val label: String)

    val FILTERS = listOf(
        HistoryFilter("all", "전체"),
        HistoryFilter("coin_xp", "코인·XP"),
        HistoryFilter("pokemon", "포켓몬"),
        HistoryFilter("item", "아이템"),
        HistoryFilter("battle", "배틀"),
    )

    /** 테스트에서 시각·난수를 고정하기 위한 갈고리 */
    var clock: () -> java.time.LocalDateTime = { java.time.LocalDateTime.now() }
    var random: kotlin.random.Random = kotlin.random.Random.Default

    private fun nowIso(): String {
        val d = clock()
        /* 기기 시간대의 now → UTC ISO (웹의 new Date().toISOString() 과 같은 모양) */
        val utc = d.atZone(java.time.ZoneId.systemDefault()).toInstant().atOffset(ZoneOffset.UTC)
        return utc.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"))
    }

    private fun nowHHMM(): String = Util.nowHHMM(clock().toLocalTime())

    private fun today(state: SaveState): String = state.meta.activeDate.ifEmpty { Util.dateKey(clock().toLocalDate()) }

    /**
     * 기록 한 줄을 맨 앞에 넣는다. date·time 을 주지 않으면 오늘 날짜와 지금 시각을 쓴다.
     * 넣은 뒤 바로 [prune] 해서 최근 3일은 언제나 남고 전체 상한도 지킨다.
     */
    fun add(
        state: SaveState,
        kind: String,
        name: String,
        emoji: String,
        qty: Int = 1,
        coins: Int = 0,
        xp: Double = 0.0,
        itemId: String? = null,
        speciesId: Int? = null,
        stage: Int = 0,
        isNew: Boolean = false,
        isShiny: Boolean = false,
        source: String? = null,
        note: String = "",
        pending: Boolean = false,
        pokemonId: String? = null,
        date: String? = null,
        time: String? = null,
        at: String? = null,
    ): HistoryEntry {
        val day = date ?: today(state)
        val entry = HistoryEntry().apply {
            id = Util.uid("hi", random)
            this.at = at ?: nowIso()
            this.date = day
            this.time = time ?: nowHHMM()
            this.kind = if (HistoryEntry.KINDS.contains(kind)) kind else HistoryEntry.KIND_ITEM_GET
            this.name = name.trim().ifEmpty {
                when (kind) {
                    HistoryEntry.KIND_POKEMON -> "포켓몬"
                    HistoryEntry.KIND_COIN_XP -> "코인·XP"
                    else -> "아이템"
                }
            }.take(40)
            this.emoji = emoji.take(8).ifEmpty {
                when (kind) {
                    HistoryEntry.KIND_POKEMON -> "🐣"
                    HistoryEntry.KIND_COIN_XP -> "🪙"
                    else -> "🎁"
                }
            }
            this.qty = Util.clamp(qty, 1, 99)
            this.coins = coins
            this.xp = Util.round1(xp)
            this.itemId = itemId
            this.speciesId = speciesId
            this.stage = Util.clamp(stage, 0, 3)
            this.isNew = isNew
            this.isShiny = isShiny
            this.source = source
            this.note = note.take(80)
            this.pending = pending
            this.pokemonId = pokemonId
        }
        state.history.add(0, entry)
        prune(state)
        return entry
    }

    /** 아이템 획득·사용·판매 기록 */
    fun addItem(
        state: SaveState,
        kind: String,
        name: String,
        emoji: String,
        qty: Int = 1,
        coins: Int = 0,
        xp: Double = 0.0,
        itemId: String? = null,
        source: String? = null,
        note: String = "",
    ): HistoryEntry = add(
        state = state,
        kind = kind,
        name = name,
        emoji = emoji,
        qty = qty,
        coins = coins,
        xp = xp,
        itemId = itemId,
        source = source,
        note = note,
    )

    /** 포켓몬 획득 기록 — stage(1·2·3) 칸의 종 이름으로 남긴다. 종이 아직 없으면 pending 으로 두고 나중에 채운다. */
    fun addPokemon(
        state: SaveState,
        p: CurrentPokemon?,
        stage: Int = 1,
        source: String? = null,
        isNew: Boolean = false,
        note: String = "",
        emoji: String? = null,
    ): HistoryEntry? {
        if (p == null) return null
        val chainLen = maxOf(1, minOf(3, p.chainIds.size))
        val st = Util.clamp(stage, 1, 3)
        val idx = minOf(maxOf(st - 1, 0), chainLen - 1)
        val name = p.names.getOrNull(idx)?.takeIf { it.isNotEmpty() }
            ?: if (p.name.isNotEmpty() && p.name != "알") p.name else "알"
        val src = source ?: if (st == 1) "hatch" else "evolve"
        return add(
            state = state,
            kind = HistoryEntry.KIND_POKEMON,
            name = name,
            emoji = emoji ?: when {
                src == "graduate" -> "🎓"
                st == 1 -> "🐣"
                else -> "✨"
            },
            qty = 1,
            speciesId = p.speciesId,
            stage = st,
            isNew = isNew,
            isShiny = p.isShiny,
            source = src,
            note = note,
            pending = p.speciesId == null,
            pokemonId = p.id,
        )
    }

    /**
     * 종이 늦게 정해진 알의 기록을 채운다 — 알 부화 시점에 종을 몰라 '알'로 남은 항목을
     * 지금 포켓몬의 종 이름·도감 번호로 고친다(알 종 확정 직후).
     */
    fun resolvePendingPokemon(state: SaveState, p: CurrentPokemon?): Int {
        if (p == null || p.speciesId == null) return 0
        val chainLen = maxOf(1, minOf(3, p.chainIds.size))
        var fixed = 0
        for (e in state.history) {
            if (e.kind != HistoryEntry.KIND_POKEMON || !e.pending) continue
            if (!e.pokemonId.isNullOrEmpty() && p.id.isNotEmpty() && e.pokemonId != p.id) continue
            val idx = minOf(maxOf(e.stage - 1, 0), chainLen - 1)
            val name = p.names.getOrNull(idx)?.takeIf { it.isNotEmpty() }
                ?: if (p.name.isNotEmpty() && p.name != "알") p.name else null
            if (name != null) e.name = name
            e.speciesId = p.speciesId
            e.pending = false
            fixed += 1
        }
        return fixed
    }

    /**
     * 보관 규칙 — ① [KEEP_DAYS]일보다 오래된 기록은 버린다.
     * ② 그래도 [MAX]개를 넘으면 최근 [MIN_DAYS]일은 그대로 두고 오래된 것부터 상한에 맞게 덜어 낸다.
     */
    fun prune(state: SaveState): Int {
        val before = state.history.size
        val today = today(state)
        val oldest = Util.addDays(today, -(KEEP_DAYS - 1).toLong())
        var kept = state.history.filter { it.date >= oldest }

        if (kept.size > MAX) {
            val keepFrom = Util.addDays(today, -(MIN_DAYS - 1).toLong())
            val recent = kept.filter { it.date >= keepFrom }
            val older = kept.filter { it.date < keepFrom }
            val room = maxOf(0, MAX - recent.size)
            val keepIds = recent.map { it.id }.toMutableSet()
            older.take(room).forEach { keepIds.add(it.id) }
            kept = kept.filter { keepIds.contains(it.id) }
        }
        state.history = kept.toMutableList()
        return before - kept.size
    }

    /** 최근 days일(기본 보관 기간) 기록 — 최신이 먼저 */
    fun recent(state: SaveState, days: Int = KEEP_DAYS): List<HistoryEntry> {
        val today = today(state)
        val from = Util.addDays(today, -(maxOf(1, days) - 1).toLong())
        return state.history.filter { it.date >= from && it.date <= today }
    }

    /** '오늘 · 어제 · 그제 · 12월 14일 (일)' — 날짜 묶음 제목 */
    fun dayLabel(date: String, today: String = Util.dateKey()): String = when (date) {
        today -> "오늘"
        Util.addDays(today, -1) -> "어제"
        Util.addDays(today, -2) -> "그제"
        else -> Util.formatDateShort(date)
    }

    data class DayGroup(val date: String, val label: String, val entries: List<HistoryEntry>)

    /** 날짜별로 묶는다 — 최신 날짜가 먼저 */
    fun groupByDate(entries: List<HistoryEntry>, today: String = Util.dateKey()): List<DayGroup> {
        val order = entries.map { it.date }.distinct().sortedDescending()
        return order.map { d ->
            DayGroup(d, dayLabel(d, today), entries.filter { it.date == d })
        }
    }

    /** '+20 XP' / '−10 XP' / '' — 경험치 증감 표시(부호 포함, 늘면 +, 줄면 −) */
    fun xpText(xp: Double): String {
        val v = Util.round1(xp)
        if (v == 0.0) return ""
        val num = if (v == Math.floor(v)) Math.round(Math.abs(v)).toString() else Math.abs(v).toString()
        return "${if (v > 0) "+" else "−"}$num XP"
    }

    /** '+20 🪙' / '−100 🪙' / '' — 코인 증감 표시(부호 포함) */
    fun coinText(coins: Int): String {
        if (coins == 0) return ""
        return "${if (coins > 0) "+" else "−"}${Math.abs(coins)} 🪙"
    }

    /** 증감(코인·XP)을 뺀 설명 — '×2 · 상점에서 구매', '도감 새 등록 · 고급 알에서 부화' */
    fun noteText(e: HistoryEntry): String {
        val parts = mutableListOf<String>()
        if (e.kind == HistoryEntry.KIND_POKEMON) {
            if (e.isNew) parts.add("도감 새 등록")
            if (e.isShiny) parts.add("이로치")
        } else if (e.kind != HistoryEntry.KIND_BATTLE && e.kind != HistoryEntry.KIND_COIN_XP && e.qty > 1) {
            parts.add("×${e.qty}")
        }
        if (e.note.isNotEmpty()) parts.add(e.note)
        return parts.joinToString(" · ")
    }

    /** 한 줄 설명 — '×2 · 상점에서 구매 · −120 🪙', '루틴 완료 · +20 XP · +20 🪙' 처럼 붙여 쓴다 */
    fun summary(e: HistoryEntry): String = listOf(noteText(e), xpText(e.xp), coinText(e.coins))
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

    /* ── 필터 ───────────────────────────────────────── */
    /** 코인·XP 가 움직인 줄인지 — 코인·XP 종류이거나, 코인/XP 값이 0이 아니면 */
    fun hasCoinXp(e: HistoryEntry): Boolean =
        e.kind == HistoryEntry.KIND_COIN_XP || e.coins != 0 || Util.round1(e.xp) != 0.0

    /** 필터 칩(id)으로 기록을 거른다 — all · coin_xp · pokemon · item · battle */
    fun filter(entries: List<HistoryEntry>, id: String = "all"): List<HistoryEntry> = when (id) {
        "coin_xp" -> entries.filter { hasCoinXp(it) }
        "pokemon" -> entries.filter { it.kind == HistoryEntry.KIND_POKEMON }
        "item" -> entries.filter {
            it.kind == HistoryEntry.KIND_ITEM_GET || it.kind == HistoryEntry.KIND_ITEM_USE || it.kind == HistoryEntry.KIND_ITEM_SELL
        }
        "battle" -> entries.filter { it.kind == HistoryEntry.KIND_BATTLE }
        else -> entries
    }

    /** 포켓몬 획득 기록의 짧은 설명 — 부화/진화/졸업 + 알 등급 */
    fun pokemonNote(source: String?, stage: Int, eggTier: String?): String = when {
        source == "graduate" -> "100% 졸업 · 도감 등록"
        source == "hatch" || stage == 1 -> EGG_TIER_TEXT[eggTier]?.let { "${it}에서 부화" } ?: "알 부화"
        stage == 2 -> "1차 진화"
        stage == 3 -> "2차 진화"
        else -> "진화"
    }

    /** 화면 제목용 — '오늘 · 어제 · 그제' 를 포함한 최근 3일 요약 */
    fun recentCountText(state: SaveState): String {
        val list = recent(state, MIN_DAYS)
        return if (list.isEmpty()) "최근 3일 기록이 없어요" else "최근 3일 ${list.size}건"
    }

    /** 아직 오늘 날짜가 바뀌지 않은 세이브에서도 하루 전 기록이 남아 있는지 확인할 때 쓴다 */
    fun oldestDate(state: SaveState): String = state.history.minOfOrNull { it.date } ?: ""

    /** 테스트 도우미 — 지금 시각을 고정 */
    fun fixedClock(date: LocalDate, hour: Int, minute: Int) {
        clock = { date.atTime(hour, minute) }
    }
}
