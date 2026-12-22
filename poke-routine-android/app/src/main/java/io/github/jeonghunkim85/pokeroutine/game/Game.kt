package io.github.jeonghunkim85.pokeroutine.game

import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.DailyLog
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.random.Random

/**
 * 게임 규칙 — poke-routine/js/game.js 를 그대로 옮긴 것.
 * 웹앱과 같은 XP 계산·성장 단계·도감 등록·소급 지급 규칙을 쓴다.
 * 안드로이드에 기대지 않는 순수 코틀린이라 JVM 단위 테스트로 검증한다.
 */
object Game {
    const val GRADUATE_XP = 100.0
    /** 루틴 XP → 코인 비율(1 XP = 1 코인) — Shop 과 기록이 같은 값을 쓴다 */
    const val COIN_PER_XP = 1
    val THRESHOLDS = listOf(30.0, 60.0, 85.0)
    val STAGE_KEYS = listOf(
        CurrentPokemon.STAGE_EGG,
        CurrentPokemon.STAGE_HATCHED,
        CurrentPokemon.STAGE_EVOLVED1,
        CurrentPokemon.STAGE_EVOLVED2,
    )
    val BUDGET = mapOf("relaxed" to 40.0, "evolve" to 100.0, "fast" to 200.0)
    const val SHINY_RATE = 1.0 / 32.0
    const val SHINY_CHARM_RATE = 1.0 / 8.0

    /**
     * 이로치 천장(pity) 확률 곡선 — 웹 game.js SHINY_PITY_CHARM / SHINY_PITY_NORMAL 과 같은 값.
     * 빛나는 부적 보유: 1~8회 12.5% → 9회 22.5% → 10회 32.5% → 11회 42.5% → 12회 100%
     * 부적 미보유:      1~24회 3.125% → 25회부터 +4%p씩 → 40회 100%
     */
    data class ShinyPityConfig(val base: Double, val softStart: Int, val step: Double, val hardCap: Int)
    val SHINY_PITY_CHARM = ShinyPityConfig(SHINY_CHARM_RATE, 9, 0.10, 12)
    val SHINY_PITY_NORMAL = ShinyPityConfig(SHINY_RATE, 25, 0.04, 40)

    /** 천장 곡선 선택 — 빛나는 부적 보유 여부에 따른다 */
    fun shinyPityConfig(state: SaveState): ShinyPityConfig =
        if (state.shinyCharm) SHINY_PITY_CHARM else SHINY_PITY_NORMAL

    /**
     * 이로치 부화 확률 — 부적 보유 여부와 천장(shinyPity)에 따른 소프트/하드 천장 곡선.
     * 이번에 굴릴 회차 roll = max(0, shinyPity) + 1.
     * · roll >= hardCap  → 1 (확정 이로치 — PokeApi.resolveLine 은 random.nextDouble() < 1 이라 항상 이로치)
     * · roll >= softStart → min(1, base + (roll - softStart + 1) * step)
     * · 그 외 → base
     */
    fun shinyRateOf(state: SaveState): Double {
        val cfg = shinyPityConfig(state)
        val roll = maxOf(0, state.shinyPity) + 1
        if (roll >= cfg.hardCap) return 1.0
        if (roll >= cfg.softStart) return minOf(1.0, cfg.base + (roll - cfg.softStart + 1) * cfg.step)
        return cfg.base
    }

    data class ShinyPityInfo(
        val hasCharm: Boolean,
        val pity: Int,
        val roll: Int,
        val cap: Int,
        val progress: Int,
        val rate: Double,
        val guaranteed: Boolean,
        val soft: Boolean,
        val base: Double,
        val softStart: Int,
        val step: Double,
        val hardCap: Int,
    )

    /** 상점 UI·테스트가 같은 상수·계산을 재사용하는 천장 정보(웹 game.js shinyPityInfo 와 같다) */
    fun shinyPityInfo(state: SaveState): ShinyPityInfo {
        val cfg = shinyPityConfig(state)
        val pity = maxOf(0, state.shinyPity)
        val roll = pity + 1
        val rate = shinyRateOf(state)
        val guaranteed = rate >= 1.0
        return ShinyPityInfo(
            hasCharm = state.shinyCharm,
            pity = pity,
            roll = roll,
            cap = cfg.hardCap,
            /* 표시용 진행도 — 부적을 뒤늦게 사서 pity 가 천장을 넘겨도 '천장 직전'으로 보여 준다 */
            progress = minOf(pity, cfg.hardCap - 1),
            rate = rate,
            guaranteed = guaranteed,
            soft = !guaranteed && roll >= cfg.softStart,
            base = cfg.base,
            softStart = cfg.softStart,
            step = cfg.step,
            hardCap = cfg.hardCap,
        )
    }

    /** 이로치 결과를 천장 카운터에 반영한다 — 이로치면 0으로 초기화, 일반이면 +1 */
    fun recordShinyOutcome(state: SaveState, isShiny: Boolean): Int {
        val cur = maxOf(0, state.shinyPity)
        state.shinyPity = if (isShiny) 0 else cur + 1
        return state.shinyPity
    }
    val STAGE_LABEL = listOf("알", "부화", "1진화", "2진화")

    val NATURES = listOf(
        "명랑", "조심", "대담", "차분", "용감", "온순", "장난", "느긋", "수줍", "의젓",
        "총명", "쾌활", "성실", "냉정", "유순", "겁쟁이", "발랄", "고집", "덤벙", "애교",
        "무사태평", "혼란", "천진난만", "외강내유", "냉소",
    )

    /** 테스트에서 시각·난수를 고정하기 위한 갈고리 */
    var clock: () -> LocalTime = { LocalTime.now() }
    var random: Random = Random.Default

    fun growthBudget(state: SaveState): Double = BUDGET[state.settings.growthMode] ?: BUDGET.getValue("evolve")

    fun goalCount(state: SaveState, total: Int): Int {
        val raw = state.settings.dailyGoalCount
        if (raw > 0) return maxOf(1, minOf(raw, maxOf(total, 1)))
        return maxOf(total, 1)
    }

    data class Stats(
        val log: DailyLog?,
        val budget: Double,
        val goal: Int,
        val per: Double,
        val total: Int,
        val done: Int,
        val late: Int,
        val pending: Int,
        val missed: Int,
        val xpEarned: Double,
        val ratio: Double,
        val percent: Int,
        val percentActual: Int,
        val xpOver: Double,
        val goalAchieved: Boolean,
    )

    /** 오늘(또는 지정 날짜)의 XP·달성률 계산. 각 항목의 xpEarned/xpMax 도 함께 갱신한다. */
    fun dayStats(state: SaveState, key: String): Stats {
        val log = state.dailyLogs[key]
        val items = log?.items ?: emptyList()
        val total = items.size
        val budget = growthBudget(state)
        val goal = goalCount(state, total)
        val per = budget / goal
        var done = 0
        var late = 0
        var pending = 0
        var missed = 0
        var earned = 0.0
        for (it in items) {
            val itemPer = per * (if (it.doubleXp) 2 else 1)
            var e = 0.0
            when (it.status) {
                LogItem.STATUS_DONE -> { e = itemPer; done += 1 }
                LogItem.STATUS_LATE -> { e = itemPer * 0.7; late += 1 }
                LogItem.STATUS_MISSED -> missed += 1
                else -> pending += 1
            }
            earned += e
            it.xpMax = Util.round1(itemPer)
            it.xpEarned = Util.round1(e)
        }
        val xpEarned = Util.round1(earned)
        val ratio = if (total > 0) (done + late).toDouble() / total else 0.0
        val goalAchieved = (done + late) >= goal || xpEarned >= budget - 0.001
        if (log != null) {
            log.goal = goal
            log.goalAchieved = goalAchieved
        }
        return Stats(
            log = log,
            budget = budget,
            goal = goal,
            per = per,
            total = total,
            done = done,
            late = late,
            pending = pending,
            missed = missed,
            xpEarned = xpEarned,
            ratio = ratio,
            percent = if (budget > 0) minOf(100, Math.round((xpEarned / budget) * 100).toInt()) else 0,
            percentActual = if (budget > 0) Math.round((xpEarned / budget) * 100).toInt() else 0,
            xpOver = if (budget > 0) Util.round1(maxOf(0.0, xpEarned - budget)) else Util.round1(maxOf(0.0, xpEarned)),
            goalAchieved = goalAchieved,
        )
    }

    data class Summary(val total: Int, val done: Int, val ratio: Double, val achieved: Boolean, val goalReached: Boolean, val hasData: Boolean, val xp: Double)

    /** 달력/통계용 요약 — 상태를 건드리지 않는다. */
    fun summarize(state: SaveState, log: DailyLog?): Summary {
        if (log == null || log.items.isEmpty()) {
            return Summary(0, 0, 0.0, false, false, false, 0.0)
        }
        val total = log.items.size
        val budget = growthBudget(state)
        val per = budget / goalCount(state, total)
        var done = 0
        var earned = 0.0
        for (it in log.items) {
            val itemPer = per * (if (it.doubleXp) 2 else 1)
            when (it.status) {
                LogItem.STATUS_DONE -> { done += 1; earned += itemPer }
                LogItem.STATUS_LATE -> { done += 1; earned += itemPer * 0.7 }
            }
        }
        return Summary(
            total = total,
            done = done,
            ratio = if (total > 0) done.toDouble() / total else 0.0,
            achieved = total > 0 && done >= total,
            goalReached = earned >= budget - 0.001,
            hasData = true,
            xp = Util.round1(earned),
        )
    }

    fun stageIndexFor(xp: Double): Int = when {
        xp < THRESHOLDS[0] -> 0
        xp < THRESHOLDS[1] -> 1
        xp < THRESHOLDS[2] -> 2
        else -> 3
    }

    fun liveXp(p: CurrentPokemon?, key: String, dayXp: Double): Double {
        if (p == null) return 0.0
        val base = p.xpBase
        val diff = if (p.xpBaseDate == key) dayXp - p.xpBaseDayValue else dayXp
        return maxOf(0.0, base + diff)
    }

    data class Visual(
        val stageIndex: Int,
        val spriteId: Int,
        val name: String,
        val chainNames: List<String>,
        val chainIds: List<Int>,
        val maxStage: Int,
    )

    fun stageVisual(p: CurrentPokemon): Visual {
        val idx = maxOf(0, STAGE_KEYS.indexOf(p.stage))
        val ids = if (p.chainIds.isNotEmpty()) p.chainIds else listOfNotNull(p.speciesId)
        val names = if (p.names.isNotEmpty()) p.names else if (p.name.isNotEmpty() && p.name != "알") listOf(p.name) else emptyList()
        val lastIdx = maxOf(ids.size - 1, 0)
        val i = minOf(maxOf(idx - 1, 0), lastIdx)
        return Visual(
            stageIndex = idx,
            spriteId = ids.getOrNull(i) ?: p.speciesId ?: 0,
            name = if (idx == 0) "알" else (names.getOrNull(i) ?: p.name.ifEmpty { "포켓몬" }),
            chainNames = names.take(3),
            chainIds = ids.take(3),
            maxStage = minOf(maxOf(ids.size, 1), 3),
        )
    }

    data class Line(val baseId: Int, val chainIds: List<Int>, val names: List<String>, val isShiny: Boolean)

    fun newEgg(
        state: SaveState,
        xpBase: Double = 0.0,
        xpBaseDate: String? = null,
        xpBaseDayValue: Double = 0.0,
        eggTier: String? = null,
    ): CurrentPokemon {
        val base = maxOf(0.0, xpBase)
        state.pokemon.counter += 1
        return CurrentPokemon().apply {
            id = Util.uid("pk", random)
            stage = CurrentPokemon.STAGE_EGG
            speciesId = null
            dexNo = 0
            name = "알"
            chainIds = mutableListOf()
            names = mutableListOf()
            isShiny = false
            nature = NATURES[random.nextInt(NATURES.size)]
            xp = Util.round1(base)
            nextThreshold = 100
            hatchedAt = null
            placedAt = Util.nowIso()
            this.xpBase = base
            this.xpBaseDate = xpBaseDate
            this.xpBaseDayValue = xpBaseDayValue
            pending = true
            this.eggTier = eggTier?.takeIf { SaveState.EGG_TIERS.contains(it) }
            dexStages = mutableListOf()
        }
    }

    /**
     * 알의 진화 라인을 확정 적용한다. state 를 주면 **알이 아직 종이 없던 순간(speciesId == null)** 에만
     * 이로치 천장 카운터를 한 번 갱신한다 — 네트워크 재시도·중복 호출로 두 번 세지 않는다.
     */
    fun applyEggSpecies(p: CurrentPokemon?, line: Line?, state: SaveState? = null) {
        if (p == null || line == null) return
        val firstApply = p.speciesId == null
        p.speciesId = line.baseId
        p.dexNo = line.baseId
        p.chainIds = line.chainIds.take(3).toMutableList()
        p.names = line.names.take(3).toMutableList()
        p.isShiny = line.isShiny
        p.name = p.names.firstOrNull() ?: "알"
        p.pending = false
        if (state != null && firstApply) recordShinyOutcome(state, line.isShiny)
    }

    /* ── 도감: 진화 단계별 등록 ──────────────────────── */

    fun dexKeyOf(speciesId: Int, isShiny: Boolean): String = "$speciesId${if (isShiny) "-s" else ""}"

    /**
     * 도감에 이미 등록된 종 id 집합 — 알에서 새 종 뽑기·분기 진화에서 '미보유 우선'에 쓴다.
     * 웹앱 `js/game.js` 의 ownedSpeciesIds 와 같다(이로치 여부와 상관없이 speciesId 기준).
     */
    fun ownedSpeciesIds(state: SaveState): Set<Int> =
        state.pokemon.pokedex.mapNotNull { it.speciesId.takeIf { id -> id > 0 } }.toSet()

    /** 1·2·3단계가 진화 라인의 몇 번째 칸인지(2단계 라인은 마지막 칸으로 모인다) */
    fun dexStageIndexFor(stageIdx: Int, chainLen: Int): Int {
        if (chainLen <= 0) return -1
        return minOf(maxOf(stageIdx - 1, 0), chainLen - 1)
    }

    /**
     * 한 개체의 해당 진화 단계(chainIdx = 0부터)를 도감에 등록한다.
     * 같은 단계를 다시 등록해도 이 개체에서는 count 를 두 번 올리지 않고 lastSeenAt 만 갱신한다.
     */
    fun registerDexStage(
        state: SaveState,
        p: CurrentPokemon,
        chainIdx: Int,
        graduated: Boolean = false,
        source: String? = null,
    ): DexEntry? {
        val speciesId = p.chainIds.getOrNull(chainIdx) ?: return null
        if (speciesId <= 0) return null
        val now = state.meta.activeDate
        val key = dexKeyOf(speciesId, p.isShiny)
        val firstForThisPokemon = !p.dexStages.contains(chainIdx)
        val pokedex = state.pokemon.pokedex
        var entry = pokedex.firstOrNull { dexKeyOf(it.speciesId, it.isShiny) == key || it.key == key }
        if (entry != null) {
            if (firstForThisPokemon) entry.count = maxOf(1, entry.count) + 1
            entry.lastSeenAt = now
            if (entry.firstSeenAt == null) entry.firstSeenAt = now
            entry.key = key
            if (entry.stage <= 0) entry.stage = chainIdx + 1
            if (entry.stageCount <= 0) entry.stageCount = maxOf(1, p.chainIds.size)
            if (graduated) {
                if (entry.graduatedAt == null) entry.graduatedAt = now
                entry.lastGraduatedAt = now
            }
        } else {
            entry = DexEntry().apply {
                this.key = key
                id = Util.uid("dx", random)
                this.speciesId = speciesId
                dexNo = speciesId
                name = p.names.getOrNull(chainIdx) ?: p.name.ifEmpty { "포켓몬" }
                finalId = speciesId
                isShiny = p.isShiny
                nature = p.nature
                generation = Util.generationOf(speciesId)
                hatchedAt = p.hatchedAt
                graduatedAt = if (graduated) now else null
                lastGraduatedAt = if (graduated) now else null
                chainIds = p.chainIds.take(3).toMutableList()
                names = p.names.take(3).toMutableList()
                count = 1
                stage = chainIdx + 1
                stageCount = maxOf(1, p.chainIds.size)
                firstSeenAt = now
                lastSeenAt = now
                this.source = source ?: if (chainIdx == 0) "hatch" else "evolve"
            }
            pokedex.add(entry)
        }
        if (firstForThisPokemon) p.dexStages.add(chainIdx)
        return entry
    }

    /** 지금 단계까지의 모든 진화형을 도감에 올린다(부화·진화·종 정보 지연 도착 모두 커버) */
    fun registerStagesUpTo(state: SaveState, p: CurrentPokemon, stageIdx: Int): List<DexEntry> {
        if (p.speciesId == null) return emptyList()
        val out = mutableListOf<DexEntry>()
        for (s in 1..minOf(3, stageIdx)) {
            val idx = dexStageIndexFor(s, p.chainIds.size)
            if (idx < 0) continue
            val e = registerDexStage(state, p, idx)
            if (e != null) out.add(e)
        }
        return out
    }

    /** 졸업(100%) — 마지막 진화형을 도감에 등록하고 졸업 기록을 남긴다 */
    fun addToPokedex(state: SaveState, p: CurrentPokemon): DexEntry? {
        val ids = p.chainIds
        val lastIdx = if (ids.isNotEmpty()) minOf(ids.size, 3) - 1 else 0
        registerStagesUpTo(state, p, if (ids.isNotEmpty()) ids.size else 1)
        return registerDexStage(state, p, lastIdx, graduated = true, source = "graduate")
    }

    private fun laterKey(a: String?, b: String?): String? {
        if (a == null) return b
        if (b == null) return a
        return if (a > b) a else b
    }

    /**
     * 기존 세이브 보정: 예전에는 졸업할 때 최종 진화형 1마리만 등록되어 앞단계가 비어 있었다.
     * ① 옛 항목을 최종형 항목으로 바로잡고 ② 앞 단계 항목을 만들어 채운다. ③ 같은 종+이로치 항목은 하나로 합친다.
     */
    fun migrateDexStages(state: SaveState): Int {
        if (state.pokemon.pokedex.isEmpty()) return 0
        val now = state.meta.activeDate
        var added = 0

        for (e in state.pokemon.pokedex) {
            val ids = e.chainIds
            if (ids.size > 1 && e.finalId != 0 && ids.contains(e.finalId) && e.speciesId != e.finalId) {
                val i = ids.indexOf(e.finalId)
                e.speciesId = e.finalId
                e.dexNo = e.finalId
                if (e.names.getOrNull(i) != null) e.name = e.names[i]
                e.stage = i + 1
                e.stageCount = ids.size
            }
            if (e.stage <= 0) e.stage = maxOf(1, ids.indexOf(e.speciesId) + 1)
            if (e.stageCount <= 0) e.stageCount = maxOf(1, ids.size)
            e.key = dexKeyOf(e.speciesId, e.isShiny)
            if (e.firstSeenAt == null) e.firstSeenAt = e.hatchedAt ?: e.graduatedAt ?: now
            if (e.lastSeenAt == null) e.lastSeenAt = e.lastGraduatedAt ?: e.graduatedAt ?: e.hatchedAt ?: now
        }

        /* 같은 종+이로치 항목 합치기 */
        val byKey = LinkedHashMap<String, DexEntry>()
        for (e in state.pokemon.pokedex) {
            val hit = byKey[e.key]
            if (hit == null) {
                byKey[e.key] = e
                continue
            }
            hit.count = maxOf(1, hit.count) + maxOf(1, e.count)
            hit.firstSeenAt = laterKey(hit.firstSeenAt, e.firstSeenAt)
            hit.lastSeenAt = laterKey(hit.lastSeenAt, e.lastSeenAt)
            hit.graduatedAt = laterKey(hit.graduatedAt, e.graduatedAt)
            hit.lastGraduatedAt = laterKey(hit.lastGraduatedAt, e.lastGraduatedAt)
        }
        state.pokemon.pokedex = byKey.values.toMutableList()

        /* 앞 단계 채우기 */
        val have = state.pokemon.pokedex.map { it.key }.toMutableSet()
        for (e in state.pokemon.pokedex.toList()) {
            val ids = e.chainIds
            val stage = maxOf(1, e.stage)
            for (i in 0 until minOf(stage - 1, ids.size)) {
                val key = dexKeyOf(ids[i], e.isShiny)
                if (have.contains(key)) continue
                val seenAt = e.firstSeenAt ?: e.hatchedAt ?: e.graduatedAt ?: now
                state.pokemon.pokedex.add(DexEntry().apply {
                    this.key = key
                    id = Util.uid("dx", random)
                    speciesId = ids[i]
                    dexNo = ids[i]
                    name = e.names.getOrNull(i) ?: "포켓몬"
                    finalId = ids[i]
                    isShiny = e.isShiny
                    nature = e.nature
                    generation = Util.generationOf(ids[i])
                    hatchedAt = e.hatchedAt
                    graduatedAt = null
                    lastGraduatedAt = null
                    chainIds = ids.take(3).toMutableList()
                    names = e.names.take(3).toMutableList()
                    count = 1
                    this.stage = i + 1
                    stageCount = maxOf(1, ids.size)
                    firstSeenAt = seenAt
                    lastSeenAt = seenAt
                    source = "migrate"
                })
                have.add(key)
                added += 1
            }
        }

        /* 현재 키우는 포켓몬이 이미 지나온 단계는 다시 세지 않도록 표시한다(알 단계는 건드리지 않는다) */
        val cur = state.pokemon.current
        if (cur != null) {
            val reached = STAGE_KEYS.indexOf(cur.stage)
            if (cur.dexStages.isEmpty() && reached > 0) {
                cur.chainIds.forEachIndexed { idx, sid ->
                    if (idx + 1 > reached) return@forEachIndexed
                    val exists = state.pokemon.pokedex.any { it.speciesId == sid && it.isShiny == cur.isShiny }
                    if (exists) cur.dexStages.add(idx)
                }
            }
        }
        return added
    }

    /* ── 진행 처리 ─────────────────────────────────── */

    data class EventPokemon(
        val name: String,
        val spriteId: Int,
        val isShiny: Boolean,
        val nature: String,
        val dexNo: Int,
        val stageIndex: Int,
        val chainNames: List<String>,
        val generation: Int,
    )

    data class Event(val type: String, val stageIndex: Int, val pokemon: EventPokemon, val xp: Double)

    private fun snapshotForEvent(p: CurrentPokemon, v: Visual): EventPokemon = EventPokemon(
        name = v.name,
        spriteId = v.spriteId,
        isShiny = p.isShiny,
        nature = p.nature,
        dexNo = v.spriteId.takeIf { it != 0 } ?: p.dexNo.takeIf { it != 0 } ?: (p.speciesId ?: 0),
        stageIndex = v.stageIndex,
        chainNames = v.chainNames,
        generation = Util.generationOf(v.spriteId.takeIf { it != 0 } ?: (p.speciesId ?: 0)),
    )

    /** 오늘 XP를 반영해 단계 전환·졸업을 처리하고 연출용 이벤트 목록을 돌려준다. */
    fun reconcileProgression(state: SaveState): List<Event> {
        val key = state.meta.activeDate
        val stats = dayStats(state, key)
        val dayXp = stats.xpEarned
        if (state.pokemon.current == null) {
            state.pokemon.current = newEgg(state, xpBaseDate = key, xpBaseDayValue = dayXp)
        }
        val events = mutableListOf<Event>()
        var guard = 0
        val guardMax = 12 + ceil(maxOf(0.0, dayXp) / GRADUATE_XP).toInt()

        while (guard < guardMax) {
            guard += 1
            val p = state.pokemon.current ?: break
            val xp = liveXp(p, key, dayXp)
            val graduating = xp >= GRADUATE_XP - 0.001
            val idx = if (graduating) 3 else stageIndexFor(xp)
            val cur = maxOf(0, STAGE_KEYS.indexOf(p.stage))
            p.xp = Util.round1(xp)

            if (idx > cur) {
                for (i in (cur + 1)..idx) {
                    /* 기록: 이 단계 포켓몬이 도감에 처음 들어가는지 먼저 확인한다(신규 등록/이미 등록 구분) */
                    val stageIdx = dexStageIndexFor(i, p.chainIds.size)
                    val stageSpecies = p.chainIds.getOrNull(stageIdx) ?: p.speciesId
                    val stageKey = stageSpecies?.let { dexKeyOf(it, p.isShiny) }
                    val hadDex = stageKey != null && state.pokemon.pokedex.any {
                        it.key == stageKey || dexKeyOf(it.speciesId, it.isShiny) == stageKey
                    }
                    p.stage = STAGE_KEYS[i]
                    if (i == 1 && p.hatchedAt == null) p.hatchedAt = key
                    registerStagesUpTo(state, p, i)
                    History.addPokemon(
                        state = state,
                        p = p,
                        stage = i,
                        source = if (i == 1) "hatch" else "evolve",
                        isNew = !hadDex,
                        note = History.pokemonNote(if (i == 1) "hatch" else "evolve", i, p.eggTier),
                    )
                    events.add(Event(
                        type = if (i == 1) "hatch" else "evolve",
                        stageIndex = i,
                        pokemon = snapshotForEvent(p, stageVisual(p)),
                        xp = Util.round1(xp),
                    ))
                }
            } else if (idx < cur) {
                p.stage = STAGE_KEYS[idx]
                if (idx == 0) p.hatchedAt = null
            }
            if (idx > 0) registerStagesUpTo(state, p, idx)

            if (graduating) {
                // 종 정보가 아직 도착하지 않은 알은 도감에 넣지 않는다(다음 갱신 때 처리)
                if (p.speciesId == null) break
                val chainLen = maxOf(1, minOf(3, p.chainIds.size))
                val finalSpecies = p.chainIds.getOrNull(chainLen - 1) ?: p.speciesId
                val finalKey = finalSpecies?.let { dexKeyOf(it, p.isShiny) }
                val hadFinal = finalKey != null && state.pokemon.pokedex.any {
                    it.key == finalKey || dexKeyOf(it.speciesId, it.isShiny) == finalKey
                }
                events.add(Event("graduate", stageVisual(p).stageIndex, snapshotForEvent(p, stageVisual(p)), GRADUATE_XP))
                addToPokedex(state, p)
                History.addPokemon(
                    state = state,
                    p = p,
                    stage = chainLen,
                    source = "graduate",
                    isNew = !hadFinal,
                    note = History.pokemonNote("graduate", chainLen, p.eggTier),
                )
                val leftover = maxOf(0.0, xp - GRADUATE_XP)
                state.pokemon.current = newEgg(state, xpBase = leftover, xpBaseDate = key, xpBaseDayValue = dayXp)
                continue
            }
            break
        }

        state.pokemon.current?.let { it.xp = Util.round1(liveXp(it, key, dayXp)) }
        return events
    }

    fun normalizePokemonForNewDay(state: SaveState, prevKey: String, newKey: String) {
        val p = state.pokemon.current ?: return
        val prevStats = dayStats(state, prevKey)
        val xp = liveXp(p, prevKey, prevStats.xpEarned)
        p.xpBase = minOf(xp, GRADUATE_XP - 0.1)
        p.xpBaseDate = newKey
        p.xpBaseDayValue = 0.0
        p.xp = p.xpBase
    }

    /* ── 오늘 체크리스트 ───────────────────────────── */

    fun buildLog(state: SaveState, key: String, carried: List<LogItem> = emptyList()): DailyLog {
        val wd = Util.weekdayOf(key)
        val items = state.routines
            .filter { it.active && it.days.contains(wd) }
            .map { r ->
                LogItem().apply {
                    id = Util.uid("it", random)
                    routineId = r.id
                    title = r.title
                    emoji = r.emoji
                    deadline = r.deadline
                    isAdHoc = false
                    carryOver = false
                    doubleXp = r.doubleXp
                    status = LogItem.STATUS_PENDING
                    completedAt = null
                    xpEarned = 0.0
                    xpMax = 0.0
                }
            }.toMutableList()
        for (c in carried) {
            items.add(LogItem().apply {
                id = Util.uid("it", random)
                routineId = null
                title = c.title
                emoji = c.emoji.ifEmpty { "📌" }
                deadline = c.deadline
                isAdHoc = true
                carryOver = true
                /* 이월된 할 일도 ⭐ 2배 XP 설정을 그대로 이어 받는다 */
                doubleXp = c.doubleXp
                status = LogItem.STATUS_PENDING
                completedAt = null
                xpEarned = 0.0
                xpMax = 0.0
            })
        }
        return DailyLog().apply {
            date = key
            this.items = items
            goal = 0
            goalAchieved = false
            confirmed = false
            createdAt = Util.nowIso()
        }
    }

    fun ensureTodayLog(state: SaveState, key: String = state.meta.activeDate, carried: List<LogItem> = emptyList()): DailyLog {
        val existing = state.dailyLogs[key]
        if (existing != null) return existing
        val log = buildLog(state, key, carried)
        state.dailyLogs[key] = log
        return log
    }

    fun finalizeLog(state: SaveState, key: String): DailyLog? {
        val log = state.dailyLogs[key] ?: return null
        if (log.confirmed) return null
        val before = dayStats(state, key)
        for (it in log.items) if (it.status == LogItem.STATUS_PENDING) it.status = LogItem.STATUS_MISSED
        val after = dayStats(state, key)
        log.goal = before.goal
        log.goalAchieved = after.goalAchieved
        log.confirmed = true
        return log
    }

    /** 체크/해제. 지각 판정은 마감 시각과 지금 시각을 비교한다.
     *  체크·지각 완료는 1 XP = 1 코인도 함께 늘어나므로 한 줄(+20 XP · +20 🪙)로 기록하고,
     *  체크 해제는 줄어든 XP를 음수로 남긴다(이미 준 코인은 회수하지 않는다 — 웹 game.js 와 같은 규칙). */
    fun toggleItem(state: SaveState, itemId: String, now: LocalTime = clock()): LogItem? {
        val key = state.meta.activeDate
        val log = state.dailyLogs[key] ?: return null
        val it = log.items.firstOrNull { it.id == itemId } ?: return null
        /* 체크·해제로 오늘 XP가 얼마나 달라지는지 먼저 재 둔다(기록용) */
        val beforeXp = dayStats(state, key).xpEarned
        val prevStatus = it.status
        val wasChecked = prevStatus == LogItem.STATUS_DONE || prevStatus == LogItem.STATUS_LATE
        if (!wasChecked) {
            val nowText = Util.nowHHMM(now)
            val deadline = it.deadline ?: "23:59"
            val late = Util.hhmmToMin(nowText) > Util.hhmmToMin(deadline)
            it.status = if (late) LogItem.STATUS_LATE else LogItem.STATUS_DONE
            it.completedAt = nowText
        } else {
            it.status = LogItem.STATUS_PENDING
            it.completedAt = null
        }
        val afterXp = dayStats(state, key).xpEarned
        val dXp = Util.round1(afterXp - beforeXp)
        if (!wasChecked) {
            /* 체크·지각 완료 — 1 XP = 1 코인도 함께 늘어나므로 한 줄에 같이 남긴다 */
            val dCoins = grantRoutineCoins(state)
            if (dXp != 0.0 || dCoins > 0) {
                History.add(
                    state = state,
                    kind = HistoryEntry.KIND_COIN_XP,
                    name = it.title,
                    emoji = it.emoji,
                    qty = 1,
                    xp = dXp,
                    coins = dCoins,
                    source = if (it.status == LogItem.STATUS_LATE) "late" else "check",
                    note = if (it.status == LogItem.STATUS_LATE) "지각 완료" else "루틴 완료",
                )
            }
        } else if (dXp < 0.0) {
            /* 체크 해제 — 줄어든 XP를 음수로 남긴다(이미 준 코인은 회수하지 않는다) */
            History.add(
                state = state,
                kind = HistoryEntry.KIND_COIN_XP,
                name = it.title,
                emoji = it.emoji,
                qty = 1,
                xp = dXp,
                coins = 0,
                source = "uncheck",
                note = if (prevStatus == LogItem.STATUS_LATE) "지각 체크 해제" else "체크 해제",
            )
        }
        return it
    }

    /**
     * 오늘 루틴 XP 와 같은 양(1 XP = 1 코인)을 코인으로 지급한다.
     * 하루 XP 상한이 없으므로 코인도 상한 없이 쌓인다 — 목표 개수를 넘겨 완료한 만큼 그대로.
     * log.coinsGranted 에 지금까지 준 몫을 남겨 체크 해제→재체크로 무한 파밍되지 않게 한다.
     * 예전 상한 코드로 100 XP(100 코인)까지만 받아 둔 세이브도 target - already 만큼 자동으로 소급된다.
     * @return 이번에 새로 지급한 코인
     */
    fun grantRoutineCoins(state: SaveState): Int {
        val key = state.meta.activeDate
        val log = state.dailyLogs[key] ?: return 0
        val stats = dayStats(state, key)
        val target = Math.round(stats.xpEarned * COIN_PER_XP).toInt()
        val already = maxOf(0, log.coinsGranted)
        if (target <= already) return 0
        val add = target - already
        state.coins = maxOf(0, state.coins) + add
        log.coinsGranted = already + add
        return add
    }

    fun addAdHoc(state: SaveState, title: String, emoji: String, deadline: String?, carryOver: Boolean, doubleXp: Boolean = false): LogItem {
        val key = state.meta.activeDate
        val log = ensureTodayLog(state, key)
        val item = LogItem().apply {
            id = Util.uid("it", random)
            routineId = null
            this.title = title.trim().take(80).ifEmpty { "할 일" }
            this.emoji = emoji.ifEmpty { "📌" }
            this.deadline = deadline
            isAdHoc = true
            this.carryOver = carryOver
            this.doubleXp = doubleXp
            status = LogItem.STATUS_PENDING
            completedAt = null
            xpEarned = 0.0
            xpMax = 0.0
        }
        log.items.add(item)
        return item
    }

    fun removeItem(state: SaveState, itemId: String): Boolean {
        val log = state.dailyLogs[state.meta.activeDate] ?: return false
        return log.items.removeAll { it.id == itemId }
    }

    fun syncRoutineToToday(state: SaveState, routine: Routine) {
        val log = state.dailyLogs[state.meta.activeDate] ?: return
        for (it in log.items) {
            if (it.routineId == routine.id && it.status == LogItem.STATUS_PENDING) {
                it.title = routine.title
                it.emoji = routine.emoji
                it.deadline = routine.deadline
                it.doubleXp = routine.doubleXp
            }
        }
    }

    fun addRoutine(
        state: SaveState,
        title: String,
        emoji: String,
        deadline: String?,
        days: List<Int>,
        active: Boolean,
        doubleXp: Boolean,
    ): Routine {
        val r = Routine().apply {
            id = Util.uid("rt", random)
            this.title = title.trim().take(60).ifEmpty { "새 루틴" }
            this.emoji = emoji.ifEmpty { "✅" }
            this.deadline = deadline
            this.days = (if (days.isNotEmpty()) days.distinct().sorted() else listOf(0, 1, 2, 3, 4, 5, 6)).toMutableList()
            this.active = active
            this.doubleXp = doubleXp
            createdAt = Util.nowIso()
        }
        state.routines.add(r)
        val key = state.meta.activeDate
        if (r.active && r.days.contains(Util.weekdayOf(key))) {
            val log = ensureTodayLog(state, key)
            log.items.add(LogItem().apply {
                id = Util.uid("it", random)
                routineId = r.id
                this.title = r.title
                this.emoji = r.emoji
                this.deadline = r.deadline
                isAdHoc = false
                carryOver = false
                this.doubleXp = r.doubleXp
                status = LogItem.STATUS_PENDING
                completedAt = null
                xpEarned = 0.0
                xpMax = 0.0
            })
        }
        return r
    }

    /** 바꾸지 않는 값은 null 로 둔다. deadline 은 "지움"과 "그대로"를 구분하려고 별도 플래그를 쓴다. */
    data class RoutineUpdate(
        val id: String,
        val title: String? = null,
        val emoji: String? = null,
        val deadline: String? = null,
        val setDeadline: Boolean = false,
        val days: List<Int>? = null,
        val active: Boolean? = null,
        val doubleXp: Boolean? = null,
    )

    fun updateRoutine(state: SaveState, u: RoutineUpdate): Routine? {
        val r = state.routines.firstOrNull { it.id == u.id } ?: return null
        u.title?.let { r.title = it.trim().take(60).ifEmpty { r.title } }
        u.emoji?.let { r.emoji = it.take(8).ifEmpty { r.emoji } }
        if (u.setDeadline) r.deadline = u.deadline
        u.days?.let { if (it.isNotEmpty()) r.days = it.distinct().sorted().toMutableList() }
        u.active?.let { r.active = it }
        u.doubleXp?.let { r.doubleXp = it }
        syncRoutineToToday(state, r)
        return r
    }

    fun deleteRoutine(state: SaveState, id: String): Boolean {
        val removed = state.routines.removeAll { it.id == id }
        if (!removed) return false
        state.dailyLogs[state.meta.activeDate]?.let { log ->
            log.items.removeAll { it.routineId == id && it.status == LogItem.STATUS_PENDING }
        }
        return true
    }

    fun streak(state: SaveState): Int {
        var count = 0
        var key = state.meta.activeDate
        val today = key
        for (i in 0 until 800) {
            val log = state.dailyLogs[key] ?: break
            val s = summarize(state, log)
            if (!s.achieved) {
                if (key == today) {
                    key = Util.addDays(key, -1)
                    continue
                }
                break
            }
            count += 1
            key = Util.addDays(key, -1)
        }
        return count
    }

    fun totalRecordedDays(state: SaveState): Int = state.dailyLogs.values.count { it.confirmed || it.items.any { i -> i.status != LogItem.STATUS_PENDING } }

    data class NextThreshold(val at: Double, val label: String)

    fun nextThresholdFor(xp: Double): NextThreshold = when {
        xp < THRESHOLDS[0] -> NextThreshold(THRESHOLDS[0], "부화")
        xp < THRESHOLDS[1] -> NextThreshold(THRESHOLDS[1], "진화")
        xp < THRESHOLDS[2] -> NextThreshold(THRESHOLDS[2], "진화")
        else -> NextThreshold(GRADUATE_XP, "도감 등록")
    }

    fun levelOf(xp: Double): Int = Util.clamp(5 + Math.floor(xp / 5.0).toInt(), 1, 25)

    /* ── 기본 체크리스트 5개 적용 ───────────────────── */
    fun applyDefaultRoutines(state: SaveState): Int {
        val key = state.meta.activeDate
        val log = state.dailyLogs[key]
        val adHoc = log?.items?.filter { it.isAdHoc }?.toList() ?: emptyList()
        val prevByTitle = mutableMapOf<String, LogItem>()
        if (log != null) for (it in log.items) if (!it.isAdHoc) prevByTitle[it.title] = it
        state.routines = SaveState.DEFAULT_ROUTINES.map { (title, emoji, deadline) ->
            Routine().apply {
                id = Util.uid("rt", random)
                this.title = title
                this.emoji = emoji
                this.deadline = deadline
                days = mutableListOf(0, 1, 2, 3, 4, 5, 6)
                active = true
                this.doubleXp = false
                createdAt = Util.nowIso()
            }
        }.toMutableList()
        val wd = Util.weekdayOf(key)
        val items = mutableListOf<LogItem>()
        for (r in state.routines) {
            if (!r.active || !r.days.contains(wd)) continue
            val prev = prevByTitle[r.title]
            val keep = prev != null && listOf(
                LogItem.STATUS_DONE, LogItem.STATUS_LATE, LogItem.STATUS_MISSED,
            ).contains(prev.status)
            items.add(LogItem().apply {
                id = Util.uid("it", random)
                routineId = r.id
                title = r.title
                emoji = r.emoji
                deadline = r.deadline
                isAdHoc = false
                carryOver = false
                doubleXp = r.doubleXp
                status = if (keep) prev!!.status else LogItem.STATUS_PENDING
                completedAt = if (keep) prev!!.completedAt else null
                retro = if (keep) prev!!.retro else false
                xpEarned = 0.0
                xpMax = 0.0
            })
        }
        if (log != null) {
            log.items = (items + adHoc).toMutableList()
        } else if (items.isNotEmpty()) {
            state.dailyLogs[key] = DailyLog().apply {
                date = key
                this.items = items.toMutableList()
                goal = 0
                goalAchieved = false
                confirmed = false
                createdAt = Util.nowIso()
            }
        }
        dayStats(state, key)
        return state.routines.size
    }

    /* ── 과거 기록 소급 적용(부모님 전용) ───────────── */
    private val RETRO_STATUSES = listOf(LogItem.STATUS_PENDING, LogItem.STATUS_DONE, LogItem.STATUS_LATE)

    fun setRetroStatus(state: SaveState, key: String, itemId: String, status: String): LogItem? {
        if (!RETRO_STATUSES.contains(status)) return null
        val log = state.dailyLogs[key] ?: return null
        val it = log.items.firstOrNull { it.id == itemId } ?: return null
        it.status = status
        it.retro = true
        it.completedAt = null
        log.editedAt = Util.nowIso()
        return it
    }

    fun setRetroAll(state: SaveState, key: String, complete: Boolean): DailyLog? {
        if (state.dailyLogs[key] == null) state.dailyLogs[key] = buildLog(state, key)
        val log = state.dailyLogs[key] ?: return null
        if (log.items.isEmpty()) return null
        for (it in log.items) {
            it.status = if (complete) LogItem.STATUS_DONE else LogItem.STATUS_PENDING
            it.retro = true
            it.completedAt = null
        }
        log.editedAt = Util.nowIso()
        return log
    }

    /** 히스토리만 다시 계산해 기록 확정 상태를 유지한다(오늘 날짜는 확정하지 않는다). */
    fun refreshRetroLog(state: SaveState, key: String): DailyLog? {
        val log = state.dailyLogs[key] ?: return null
        dayStats(state, key)
        if (key < state.meta.activeDate) log.confirmed = true
        return log
    }

    /** 과거 기록에서 늘어난 XP를 현재 포켓몬에게 실제로 지급한다(중복 지급 방지는 차분 계산). */
    fun grantXp(state: SaveState, delta: Double): Double {
        val add = Util.round1(delta)
        if (!(add > 0)) return 0.0
        val key = state.meta.activeDate
        val stats = dayStats(state, key)
        if (state.pokemon.current == null) {
            state.pokemon.current = newEgg(state, xpBaseDate = key, xpBaseDayValue = stats.xpEarned)
        }
        val p = state.pokemon.current ?: return 0.0
        val before = liveXp(p, key, stats.xpEarned)
        val next = maxOf(0.0, Util.round1(before + add))
        p.xpBase = next
        p.xpBaseDate = key
        p.xpBaseDayValue = stats.xpEarned
        p.xp = next
        return Util.round1(next - before)
    }

    /**
     * 과거 기록 소급으로 얻은 XP를 현재 포켓몬에게 지급한다.
     * log.xpGranted(이 날짜에서 지금까지 지급한 누적 XP)와 비교해 차분만 준다.
     * 완료를 잠갔다 다시 켜도 이미 준 몫은 다시 주지 않는다(중복 지급 방지).
     * 실제로 지급했으면 기록(coin_xp)에도 한 줄 남긴다.
     * name·emoji·note 를 주지 않으면 '과거 기록 소급' + 날짜 표시로 남긴다.
     */
    fun creditRetroXp(
        state: SaveState,
        key: String,
        afterXp: Double,
        name: String? = null,
        emoji: String? = null,
        note: String? = null,
    ): Double {
        val log = state.dailyLogs[key] ?: return 0.0
        val already = log.xpGranted
        val delta = Util.round1(afterXp - already)
        if (!(delta > 0)) return 0.0
        val granted = grantXp(state, delta)
        log.xpGranted = Util.round1(already + granted)
        if (granted > 0) {
            History.add(
                state = state,
                kind = HistoryEntry.KIND_COIN_XP,
                name = (name ?: "과거 기록 소급").take(40),
                emoji = (emoji ?: "🛠").take(8),
                qty = 1,
                xp = granted,
                coins = 0,
                source = "retro",
                note = (note ?: Util.formatDateShort(key)).take(80),
            )
        }
        return granted
    }

    fun remainingToGoal(state: SaveState): Int {
        val s = dayStats(state, state.meta.activeDate)
        return maxOf(0, s.goal - s.done - s.late)
    }

    /* ── 위젯용 요약 ────────────────────────────────── */
    data class WidgetSnap(
        val pokemonName: String,
        val stageLabel: String,
        val stageIndex: Int,
        val isEgg: Boolean,
        val spriteId: Int,
        val isShiny: Boolean,
        val xp: Int,
        val xpTarget: Int,
        val progressPct: Int,
        val todayDone: Int,
        val todayTotal: Int,
        val coins: Int,
        val date: String,
    )

    /** 위젯용 요약 — 화면(renderStage)과 같은 기준으로 이름·단계·XP·진행률·오늘 완료를 계산한다. */
    fun widgetSnapshot(state: SaveState, key: String = state.meta.activeDate.ifEmpty { Util.dateKey() }): WidgetSnap {
        val k = key.ifEmpty { Util.dateKey() }
        val p = state.pokemon.current
        val stats = dayStats(state, k)
        val xp = if (p != null) liveXp(p, k, stats.xpEarned) else 0.0
        val visualIdx = if (p != null && p.speciesId != null) stageIndexFor(xp) else 0
        val isEgg = visualIdx == 0
        val ids = when {
            p == null -> emptyList()
            p.chainIds.isNotEmpty() -> p.chainIds
            p.speciesId != null -> listOf(p.speciesId!!)
            else -> emptyList()
        }
        val names = when {
            p == null -> emptyList()
            p.names.isNotEmpty() -> p.names
            p.name.isNotEmpty() && p.name != "알" -> listOf(p.name)
            else -> emptyList()
        }
        val i = minOf(maxOf(visualIdx - 1, 0), maxOf(ids.size - 1, 0))
        return WidgetSnap(
            pokemonName = if (isEgg) "신비한 알" else (names.getOrNull(i) ?: p?.name ?: "포켓몬"),
            stageLabel = STAGE_LABEL.getOrElse(visualIdx) { STAGE_LABEL[0] },
            stageIndex = visualIdx,
            isEgg = isEgg,
            spriteId = if (isEgg) 0 else (ids.getOrNull(i) ?: p?.speciesId ?: 0),
            isShiny = p?.isShiny == true && !isEgg,
            xp = Math.round(xp).toInt(),
            xpTarget = GRADUATE_XP.toInt(),
            progressPct = maxOf(0, minOf(100, Math.round((xp / GRADUATE_XP) * 100).toInt())),
            todayDone = stats.done + stats.late,
            todayTotal = stats.total,
            coins = maxOf(0, state.coins),
            date = k,
        )
    }
}
