package io.github.jeonghunkim85.pokeroutine.game

import io.github.jeonghunkim85.pokeroutine.data.BattleRecent
import io.github.jeonghunkim85.pokeroutine.data.BattleSchema
import io.github.jeonghunkim85.pokeroutine.data.BattleSettings
import io.github.jeonghunkim85.pokeroutine.data.BattleState
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import java.time.LocalDate
import kotlin.math.floor
import kotlin.random.Random

/**
 * ⚔️ 포켓루틴 배틀 엔진 — 웹앱 `poke-routine/js/battle.js` 를 한 줄씩 옮긴 것.
 *
 *  · 50레벨 스탯(종족값 · 성격 25종 ±10% · 등급 ×1.00~1.12 · HP×1.5)
 *  · 18타입 상성(복합 타입 곱연산) · 자속 ×1.5 · 물리/특수 · 명중 · PP · 선공도 · 랭크 · 상태이상
 *  · 대표 기술 4개 자동 선별(selectMoves4) · 후보 풀 추출(extractMovePool)
 *  · 도전권(목표 달성 시 기본 2장 / 체크 1개당) · 보상 · 일일 초기화 · settle()
 *  · SP(기력) — 팀 단위 풀(시작 3 · 최대 10 · 매 턴 끝 +2) · 기술별 SP 비용 · 0 SP 기본 공격 폴백
 *  · AI(연습·관장전·챔피언전) · 파워 맞춤(핸디캡 1.00~1.15) · 추천 자동 편성
 *
 * 난수는 모두 인자(rng: () -> Double, 0 이상 1 미만)로 주입한다 — 단위 테스트에서 고정할 수 있다.
 * 순수 코틀린이라 JVM 단위 테스트로 웹과 같은 계산을 확인한다.
 */
object Battle {
    /* ── 상수 ───────────────────────────────────────── */
    const val HP_MULT = 1.5
    const val DMG_SCALE = 1.0
    const val CRIT_RATE = 1.0 / 24.0
    const val CRIT_MULT = 1.5
    const val STAB = 1.5
    const val LEVEL = 50

    val TYPES = listOf(
        "normal", "fire", "water", "electric", "grass", "ice", "fighting", "poison", "ground", "flying",
        "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy",
    )
    val STAT_KEYS = listOf("atk", "def", "spa", "spd", "spe")
    val ALL_STATS = listOf("hp", "atk", "def", "spa", "spd", "spe")
    val STAT_KO = mapOf(
        "hp" to "HP", "atk" to "공격", "def" to "방어", "spa" to "특수공격", "spd" to "특수방어", "spe" to "스피드",
    )
    val BADGES = BattleSchema.BADGES
    val BADGE_NAME = mapOf(
        "fire" to "🔥 불꽃 배지", "grass" to "🌿 풀 배지", "water" to "💧 물 배지", "psychic" to "🌙 에스퍼 배지",
    )
    val BADGE_ICON = mapOf("fire" to "🔥", "grass" to "🌿", "water" to "💧", "psychic" to "🌙")

    val RARITY_MULT = mapOf(
        "common" to 1.00, "uncommon" to 1.03, "rare" to 1.06, "legendary" to 1.09, "mythical" to 1.12,
    )
    val RARITY_LABEL = mapOf(
        "common" to "일반", "uncommon" to "고급", "rare" to "희귀", "legendary" to "전설", "mythical" to "환상",
    )
    fun rarityLabel(key: String): String = RARITY_LABEL[key] ?: "일반"

    /* SP(기력) — 플레이어·AI 각각 팀 단위 풀: 시작 3 · 최대 10 · 매 턴 끝 +2(교체한 턴에도) */
    const val SP_START = 3
    const val SP_MAX = 10
    const val SP_REGEN = 2
    /* AI 최선 수 선택 확률 — 관장전 0.88 · 챔피언전 0.95 */
    val AI_BEST_RATE = mapOf("gym" to 0.88, "champion" to 0.95)
    /* 불리한 판단 기준 — 기대 데미지가 상대 HP의 30% 미만이면 교체를 살핀다 */
    const val AI_SWITCH_RATIO = 0.3
    val AI_SWITCH_RATE = mapOf("gym" to 0.45, "champion" to 0.8)

    /** 앱 성격 25종 ↔ 실제 포켓몬 ±10% (5×5 격자 + 무보정 5종) */
    class NatureDef(val up: String?, val down: String?)

    val NATURE_TABLE: Map<String, NatureDef> = linkedMapOf(
        /* 공격 ↑ */
        "용감" to NatureDef("atk", "spe"),
        "장난" to NatureDef("atk", "def"),
        "고집" to NatureDef("atk", "spa"),
        "외강내유" to NatureDef("atk", "spd"),
        /* 방어 ↑ */
        "대담" to NatureDef("def", "atk"),
        "느긋" to NatureDef("def", "spe"),
        "애교" to NatureDef("def", "spa"),
        "무사태평" to NatureDef("def", "spd"),
        /* 특수공격 ↑ */
        "조심" to NatureDef("spa", "atk"),
        "차분" to NatureDef("spa", "spe"),
        "의젓" to NatureDef("spa", "def"),
        "총명" to NatureDef("spa", "spd"),
        /* 특수방어 ↑ */
        "냉정" to NatureDef("spd", "atk"),
        "유순" to NatureDef("spd", "def"),
        "냉소" to NatureDef("spd", "spa"),
        "천진난만" to NatureDef("spd", "spe"),
        /* 스피드 ↑ */
        "명랑" to NatureDef("spe", "spa"),
        "겁쟁이" to NatureDef("spe", "atk"),
        "쾌활" to NatureDef("spe", "spd"),
        "덤벙" to NatureDef("spe", "def"),
        /* 무보정 */
        "온순" to NatureDef(null, null),
        "수줍" to NatureDef(null, null),
        "성실" to NatureDef(null, null),
        "발랄" to NatureDef(null, null),
        "혼란" to NatureDef(null, null),
    )

    val AILMENT_KO = mapOf("burn" to "화상", "poison" to "독", "paralysis" to "마비", "sleep" to "잠듦")

    /** 보상 — 관장 승리 +15 · 챔피언 승리 +25 · 패배/무승부 위로 +3 · 연습 0 */
    val REWARDS = mapOf(
        "gym" to mapOf("win" to 15, "lose" to 3, "draw" to 3),
        "champion" to mapOf("win" to 25, "lose" to 3, "draw" to 3),
        "practice" to mapOf("win" to 0, "lose" to 0, "draw" to 0),
    )
    val TIER_LABEL = mapOf("gym" to "관장전", "champion" to "챔피언전", "practice" to "연습")
    val TIER_SIZE = mapOf("gym" to 3, "champion" to 6, "practice" to 3)

    /** 기준 버전 그룹 우선순위 — 기획서 3-3 */
    val VG_ORDER = listOf("scarlet-violet", "sword-shield", "ultra-sun-ultra-moon", "black-2-white-2")

    /** 일회성·조건부·고정 데미지·자폭·반동·두 턴 기술 — 대표 기술 후보에서 뺀다 */
    val EXCLUDED_MOVES: Set<String> = setOf(
        /* 자폭·희생 */
        "self-destruct", "explosion", "misty-explosion", "final-gambit", "memento", "healing-wish", "lunar-dance", "revival-blessing",
        /* 고정 데미지·반사 */
        "night-shade", "seismic-toss", "dragon-rage", "sonic-boom", "super-fang", "endeavor", "psywave", "counter",
        "mirror-coat", "metal-burst", "bide", "comeuppance", "ruination", "nature's-madness",
        /* 일격필살 */
        "guillotine", "horn-drill", "fissure", "sheer-cold",
        /* 조건부 */
        "sucker-punch", "fake-out", "first-impression", "focus-punch", "revenge", "avalanche", "payback", "assurance",
        "electro-ball", "gyro-ball", "fling", "natural-gift", "present", "spit-up", "trump-card", "stored-power",
        "power-trip", "punishment", "wake-up-slap", "dream-eater", "snore", "sleep-talk", "hex", "venoshock", "brine",
        "acrobatics", "facade", "retaliate", "synchronoise", "hold-back", "false-swipe", "last-resort", "steel-roller",
        "shell-trap", "burn-up", "double-shock", "eruption", "water-spout", "dragon-energy", "crush-grip", "wring-out",
        "grass-knot", "heavy-slam", "heat-crash", "low-kick", "magnitude", "weather-ball", "feint", "sky-drop", "clear-smog",
        "poltergeist", "jaw-lock", "anchor-shot", "thousand-arrows", "sparkling-aria",
        /* 두 턴·반동·재충전(우리 엔진에 없는 규칙은 뺀다) */
        "solar-beam", "solar-blade", "fly", "dig", "dive", "bounce", "phantom-force", "shadow-force", "sky-attack",
        "razor-wind", "skull-bash", "freeze-shock", "ice-burn", "meteor-beam", "electro-shot", "geomancy",
        "hyper-beam", "giga-impact", "blast-burn", "hydro-cannon", "frenzy-plant", "rock-wrecker", "eternabeam",
        "prismatic-laser", "roar-of-time", "uproar", "rollout", "ice-ball", "fury-cutter", "thrash",
        "petal-dance", "outrage", "dark-void", "hyperspace-fury", "hyperspace-hole", "steam-eruption",
        /* 축적 없이 못 쓰거나(꿀꺽) 턴을 건너뛰어 나중에 맞는 기술(미래예측)
           · HP 에 따라 위력이 바뀌는 조건부 기술(조아뜯기·기사회생) */
        "swallow", "future-sight", "doom-desire", "flail", "reversal", "return", "frustration", "beat-up",
    )

    private fun data(): BattleDataBundle = BattleData.get()
    private fun moveOf(name: String?): MoveRec? = if (name == null) null else BattleData.get().moves[name]

    /* ── 후보 기술 풀 추출 (api.js · build 스크립트와 같은 규칙) ── */
    data class RawMoveDetail(val versionGroup: String, val method: String, val level: Int)
    data class RawMove(val name: String, val details: List<RawMoveDetail>)
    data class MovePool(val vg: String?, val pool: List<String>)

    fun extractMovePool(rawMoves: List<RawMove>): MovePool {
        for (vg in VG_ORDER) {
            val levelUp = mutableListOf<String>()
            val other = mutableListOf<String>()
            for (m in rawMoves) {
                for (d in m.details) {
                    if (d.versionGroup != vg) continue
                    val method = d.method
                    val lv = d.level
                    if (method == "level-up" && lv >= 1 && lv <= 50) levelUp.add(m.name)
                    else if (method == "machine" || method == "tutor") other.add(m.name)
                }
            }
            val lu = levelUp.distinct()
            val pool = if (lu.size >= 5) lu else (lu + other.distinct()).distinct()
            if (pool.isNotEmpty()) return MovePool(vg, pool)
        }
        val all = mutableListOf<String>()
        for (m in rawMoves) {
            for (d in m.details) {
                if (d.method == "level-up" && d.level >= 1 && d.level <= 50) all.add(m.name)
            }
        }
        return MovePool(null, all.distinct())
    }

    /* ── 성격·스탯 ──────────────────────────────────── */
    fun natureMods(nature: String): Map<String, Double> {
        val n = NATURE_TABLE[nature]
        val m = mutableMapOf("atk" to 1.0, "def" to 1.0, "spa" to 1.0, "spd" to 1.0, "spe" to 1.0)
        if (n?.up != null) m[n.up] = 1.1
        if (n?.down != null) m[n.down] = 0.9
        return m
    }

    fun natureEffectText(nature: String): String {
        val n = NATURE_TABLE[nature] ?: return "무보정"
        if (n.up == null || n.down == null) return "무보정"
        return "${STAT_KO[n.up]}↑ ${STAT_KO[n.down]}↓"
    }

    private val STAT_NAME_MAP = mapOf(
        "hp" to "hp", "attack" to "atk", "defense" to "def", "special-attack" to "spa",
        "special-defense" to "spd", "speed" to "spe",
        "atk" to "atk", "def" to "def", "spa" to "spa", "spd" to "spd", "spe" to "spe",
    )

    /** PokéAPI stats 배열([{name, v}]) → BaseStats */
    fun baseStatsOf(stats: List<Pair<String, Int>>): BaseStats {
        val out = BaseStats()
        for ((name, v) in stats) {
            when (STAT_NAME_MAP[name]) {
                "hp" -> out.hp = v
                "atk" -> out.atk = v
                "def" -> out.def = v
                "spa" -> out.spa = v
                "spd" -> out.spd = v
                "spe" -> out.spe = v
            }
        }
        return out
    }

    fun baseStatsOf(stats: BaseStats): BaseStats = stats.copy()

    private fun statValue(s: BaseStats, key: String): Int = when (key) {
        "hp" -> s.hp
        "atk" -> s.atk
        "def" -> s.def
        "spa" -> s.spa
        "spd" -> s.spd
        "spe" -> s.spe
        else -> 0
    }

    private fun setStat(s: BaseStats, key: String, v: Int) {
        when (key) {
            "hp" -> s.hp = v
            "atk" -> s.atk = v
            "def" -> s.def = v
            "spa" -> s.spa = v
            "spd" -> s.spd = v
            "spe" -> s.spe = v
        }
    }

    /** 최종 50레벨 스탯 — HP=floor(floor((b+75)×1.5)×등급), 나머지=floor(floor((b+20)×성격)×등급), 최소 1 */
    fun buildStats(base: BaseStats, nature: String = "성실", rarity: String = "common"): BaseStats {
        val rm = RARITY_MULT[rarity] ?: 1.0
        val nm = natureMods(nature)
        val out = BaseStats()
        out.hp = maxOf(1, floor(floor((base.hp + 75) * HP_MULT) * rm).toInt())
        for (k in STAT_KEYS) {
            val mod = nm[k] ?: 1.0
            setStat(out, k, maxOf(1, floor(floor((statValue(base, k) + 20) * mod) * rm).toInt()))
        }
        return out
    }

    fun sumStats(stats: BaseStats): Int = ALL_STATS.sumOf { statValue(stats, it) }

    /** 상대 팀 파워 맞춤 — 내 합 ÷ 상대 합을 1.00~1.15로 자른다.
     *  내 파티가 약해도 상대를 깎지 않고 제 실력(1.00) 그대로, 내 파티가 더 강하면 상대도 최대 1.15배까지 올라간다. */
    fun handicapScale(mySum: Int, oppSum: Int): Double {
        if (!(oppSum > 0)) return 1.0
        val ratio = mySum.toDouble() / oppSum.toDouble()
        val rounded = Math.round(ratio * 1000.0) / 1000.0
        return Util.clamp(if (rounded.isFinite()) rounded else 1.0, 1.00, 1.15)
    }

    fun applyHandicap(stats: BaseStats, scale: Double): BaseStats {
        val out = BaseStats()
        for (k in ALL_STATS) out.let { setStat(it, k, maxOf(1, floor(statValue(stats, k) * scale).toInt())) }
        return out
    }

    /* ── 랭크 ───────────────────────────────────────── */
    fun rankMult(stage: Int): Double {
        val s = Util.clamp(stage, -6, 6)
        return if (s >= 0) (2 + s) / 2.0 else 2.0 / (2 - s)
    }

    fun zeroRanks(): MutableMap<String, Int> = mutableMapOf("atk" to 0, "def" to 0, "spa" to 0, "spd" to 0, "spe" to 0)

    /** 랭크·마비·화상이 반영된 실전 스탯(내림). HP 는 그대로. */
    fun statWithRank(mon: BattleMon, key: String): Int {
        if (key == "hp") return mon.stats.hp
        var v = floor(statValue(mon.stats, key) * rankMult(mon.ranks[key] ?: 0)).toInt()
        if (key == "spe" && mon.status == "paralysis") v = floor(v * 0.5).toInt()
        return maxOf(1, v)
    }

    fun effSpeed(mon: BattleMon): Int = statWithRank(mon, "spe")

    /* ── 18타입 상성 ────────────────────────────────── */
    fun typeMult(atkType: String, defType: String): Double {
        val row = BattleData.get().typeChart[atkType]
        return row?.get(defType) ?: 1.0
    }

    fun effAgainst(moveType: String, defTypes: List<String>): Double {
        var mult = 1.0
        for (t in defTypes) mult *= typeMult(moveType, t)
        return mult
    }

    data class EffBadge(val key: String, val icon: String, val label: String, val text: String, val mult: Double?)

    fun effBadge(mult: Double?, status: Boolean = false): EffBadge {
        if (status) return EffBadge("status", "✨", "변화 기술", "✨ 변화 기술", null)
        val m = mult ?: 1.0
        return when {
            m >= 4 -> EffBadge("great4", "💥", "효과 굉장! ×4", "💥 효과 굉장! ×4", m)
            m >= 2 -> EffBadge("great", "🎯", "효과 굉장! ×2", "🎯 효과 굉장! ×2", m)
            m >= 1 -> EffBadge("normal", "➖", "보통 ×1", "➖ 보통 ×1", m)
            m >= 0.25 -> EffBadge("weak", "🛡️", "효과 별로 ×${numText(m)}", "🛡️ 효과 별로 ×${numText(m)}", m)
            m > 0 -> EffBadge("weak", "🛡️", "효과 별로 ×${numText(m)}", "🛡️ 효과 별로 ×${numText(m)}", m)
            else -> EffBadge("none", "🚫", "효과 없음 ×0", "🚫 효과 없음 ×0", m)
        }
    }

    private fun numText(m: Double): String {
        if (m == floor(m) && !m.isInfinite()) return m.toLong().toString()
        return m.toString()
    }

    /* ── 기술 메타 도우미 ───────────────────────────── */
    fun moveMeta(name: String): MoveRec? = BattleData.get().moves[name]

    /**
     * 기술 SP 비용 —
     *  · 회복기(heal > 0, drain 이 아닌 회복 변화기): 3 SP
     *  · 그 외 변화·버프기(status): 2 SP
     *  · 공격기: 위력 ≤ 50 → 0 / 51~80 → 2 / 81~105 → 3 / ≥ 106 → 4
     */
    fun moveSpCost(move: MoveRec?): Int {
        val rec = move ?: return 0
        if (rec.c == "status") {
            val e = rec.e
            if (e != null && (e.heal ?: 0) > 0 && !e.drain) return 3
            return 2
        }
        val p = rec.p
        return when {
            p <= 50 -> 0
            p <= 80 -> 2
            p <= 105 -> 3
            else -> 4
        }
    }

    fun moveSpCost(moveName: String?): Int = moveSpCost(moveOf(moveName))

    /* ── SP(기력) 상태 ──────────────────────────────── */
    class SpPool(var my: Int = SP_START, var opp: Int = SP_START)

    private fun ensureSp(battle: Session) {
        battle.sp.my = Util.clamp(battle.sp.my, 0, SP_MAX)
        battle.sp.opp = Util.clamp(battle.sp.opp, 0, SP_MAX)
    }

    /** 지금 그 진영의 SP(0~10) — 값이 없으면 시작값 3 */
    fun spOf(battle: Session?, side: String): Int {
        if (battle == null) return SP_START
        val v = if (side == "my") battle.sp.my else battle.sp.opp
        return Util.clamp(v, 0, SP_MAX)
    }

    /** 그 진영의 지금 활성 몬스터가 이 칸의 기술을 쓸 수 있는지(PP 남음 + SP 충분). index -1 은 기본 공격(0 SP)이라 항상 가능 */
    fun canUseMove(battle: Session?, side: String, index: Int): Boolean {
        if (index == -1) return true
        val b = battle ?: return false
        val mon = activeMon(b, side) ?: return false
        val slot = mon.moves.getOrNull(index) ?: return false
        if (slot.pp <= 0) return false
        return moveSpCost(slot.n) <= spOf(b, side)
    }

    /** 타입별 폴백 공격기 + 몸통박치기 기본기로 항상 4개를 채운다 */
    fun fallbackMoves(types: List<String>): List<String> {
        val d = BattleData.get()
        val names = mutableListOf<String>()
        for (t in types) {
            val fb = d.fallback[t]
            if (fb != null && d.moves.containsKey(fb)) names.add(fb)
        }
        for (n in listOf("tackle", "quick-attack", "headbutt", "body-slam")) {
            if (d.moves.containsKey(n)) names.add(n)
        }
        val uniq = names.distinct().filter { d.moves.containsKey(it) }.toMutableList()
        if (uniq.size < 4) {
            for ((n, m) in d.moves) {
                if (m.c != "status" && m.p > 0 && !EXCLUDED_MOVES.contains(n)) uniq.add(n)
                if (uniq.size >= 4) break
            }
        }
        return uniq.take(4)
    }

    /** 배틀에 쓰는 종 정보 — 웹 `infoMemo` 의 {id, types, stats(base), moves4, rarity, fallback} */
    data class MonInfo(
        val id: Int,
        val types: List<String>,
        val stats: BaseStats,
        val moves4: List<String>,
        val rarity: String = "common",
        val fallback: Boolean = false,
    )

    fun makeFallbackInfo(entrySpeciesId: Int, cachedMoves: List<String>? = null): MonInfo {
        val d = BattleData.get()
        val base = fallbackMoves(listOf("normal"))
        val valid = cachedMoves?.filter { d.moves.containsKey(it) }?.distinct() ?: emptyList()
        val moves = if (valid.size == 4) valid else base
        return MonInfo(
            id = entrySpeciesId,
            types = listOf("normal"),
            stats = BaseStats(60, 60, 60, 60, 60, 60),
            moves4 = moves.take(4),
            rarity = "common",
            fallback = true,
        )
    }

    /* ── 대표 기술 4개 자동 선별 ─────────────────────── */
    private data class ScoredMove(val n: String, val rec: MoveRec, val score: Double)

    private fun attackScore(rec: MoveRec, types: List<String>, stats: BaseStats): Double {
        val atk = stats.atk.toDouble()
        val spa = stats.spa.toDouble()
        val best = maxOf(atk, spa, 1.0)
        val acc = if (rec.a == null) 1.0 else rec.a!! / 100.0
        val stab = if (types.contains(rec.t)) STAB else 1.0
        val statRatio = if (rec.c == "physical") atk / best else spa / best
        var twoX = false
        var zeroX = false
        for (def in TYPES) {
            val m = typeMult(rec.t, def)
            if (m >= 2) twoX = true
            if (m == 0.0) zeroX = true
        }
        val coverage = (if (twoX) 1.2 else 1.0) * (if (zeroX) 0.9 else 1.0)
        return rec.p.toDouble() * acc * stab * statRatio * coverage
    }

    private fun statusScore(rec: MoveRec): Int {
        val e = rec.e ?: return -1
        if (e.heal != null) return 3
        if (e.boost != null) return 2
        if (e.ailment != null) return 1
        return -1
    }

    /**
     * 후보 기술 풀에서 대표 기술 4개를 결정적으로 고른다(난수 없음).
     *   ① 주 자속 공격기 ② 보조 자속/견제 공격기 ③ 견제 공격기 ④ 변화기(회복 > 랭크 버프 > 상태이상)
     */
    fun selectMoves4(pool: List<String>, types: List<String>, stats: BaseStats): List<String> {
        val d = BattleData.get()
        val seen = HashSet<String>()
        val attacks = mutableListOf<ScoredMove>()
        val statuses = mutableListOf<ScoredMove>()
        for (name in pool) {
            if (seen.contains(name)) continue
            seen.add(name)
            if (EXCLUDED_MOVES.contains(name)) continue
            val rec = d.moves[name] ?: continue
            if (!TYPES.contains(rec.t)) continue
            if (rec.c == "status") {
                if (statusScore(rec) >= 0) statuses.add(ScoredMove(name, rec, attackScore(rec, types, stats)))
            } else if ((rec.c == "physical" || rec.c == "special") && rec.p > 0) {
                attacks.add(ScoredMove(name, rec, attackScore(rec, types, stats)))
            }
        }
        val picked = mutableListOf<String>()
        fun pick(item: ScoredMove?) {
            if (item != null && !picked.contains(item.n)) picked.add(item.n)
        }
        fun isStab(a: ScoredMove) = types.contains(a.rec.t)
        val byScore = Comparator<ScoredMove> { a, b -> b.score.compareTo(a.score) }

        /* ① 주 자속 공격기 */
        val stabAttacks = attacks.filter { isStab(it) }.sortedWith(byScore)
        pick(stabAttacks.firstOrNull())
        /* ② 보조 자속 공격기 또는 견제 공격기 */
        val restAttacks = attacks.filter { !picked.contains(it.n) }.sortedWith(byScore)
        val firstStab = stabAttacks.firstOrNull()
        val secondType = if (types.size > 1 && firstStab != null) types.firstOrNull { it != firstStab.rec.t } else null
        val secondaryStab = if (secondType != null) restAttacks.firstOrNull { it.rec.t == secondType } else null
        val coverage = restAttacks.firstOrNull { !isStab(it) }
        if (secondaryStab != null && coverage != null) {
            if (secondaryStab.score >= coverage.score) pick(secondaryStab) else pick(coverage)
        } else {
            pick(secondaryStab ?: coverage ?: restAttacks.firstOrNull())
        }
        /* ③ 견제 공격기(비자속) — 없으면 남은 공격기 최고 점수 */
        val rest2 = attacks.filter { !picked.contains(it.n) }.sortedWith(byScore)
        pick(rest2.firstOrNull { !isStab(it) } ?: rest2.firstOrNull())
        /* ④ 변화기 — 회복 > 랭크 버프 > 상태이상, 같은 등급이면 명중 높은 순 → 풀 순서 */
        val statusRanked = statuses.sortedWith(Comparator { a, b ->
            val d1 = statusScore(b.rec) - statusScore(a.rec)
            if (d1 != 0) return@Comparator d1
            val accA = a.rec.a ?: 100
            val accB = b.rec.a ?: 100
            if (accA != accB) return@Comparator accB - accA
            pool.indexOf(a.n) - pool.indexOf(b.n)
        })
        pick(statusRanked.firstOrNull())
        /* 남은 칸 — 남은 공격기 점수 순 → 남은 변화기 → 기본기 */
        for (a in attacks.sortedWith(byScore)) { if (picked.size >= 4) break; pick(a) }
        for (s in statusRanked) { if (picked.size >= 4) break; pick(s) }
        for (n in fallbackMoves(types)) { if (picked.size >= 4) break; if (!picked.contains(n)) picked.add(n) }
        /* 마지막 안전장치: 번들에서 공격기를 채워 항상 4개 */
        if (picked.size < 4) {
            for ((n, m) in d.moves) {
                if (picked.size >= 4) break
                if (m.c != "status" && m.p > 0 && !EXCLUDED_MOVES.contains(n) && !picked.contains(n)) picked.add(n)
            }
        }
        return picked.take(4)
    }

    /* ── 데미지 ─────────────────────────────────────── */
    data class Damage(
        val dmg: Int,
        val eff: Double,
        val stab: Double,
        val crit: Boolean,
        val base: Int,
        val roll: Double,
        val badge: EffBadge,
        val statusMove: Boolean = false,
    )

    data class DamageOpts(val roll: Double? = null, val crit: Boolean? = null)

    /**
     * 데미지 계산(기획서 5-5).
     * opts: roll(0.85~1.00) · crit — 주지 않으면 rng 로 정한다(난수 16단계 · 급소 1/24).
     */
    fun calcDamage(
        att: BattleMon,
        def: BattleMon,
        move: MoveRec?,
        rng: () -> Double = { Random.nextDouble() },
        opts: DamageOpts = DamageOpts(),
    ): Damage {
        val rec = move
        if (rec == null || rec.c == "status" || !(rec.p > 0)) {
            return Damage(0, 1.0, 1.0, false, 0, 1.0, effBadge(1.0), statusMove = true)
        }
        val eff = effAgainst(rec.t, def.types)
        if (eff == 0.0) return Damage(0, 0.0, 1.0, false, 0, 1.0, effBadge(0.0))
        val physical = rec.c == "physical"
        val atkKey = if (physical) "atk" else "spa"
        val defKey = if (physical) "def" else "spd"
        var A = statWithRank(att, atkKey)
        if (physical && att.status == "burn") A = maxOf(1, floor(A * 0.5).toInt())
        val D = maxOf(1, statWithRank(def, defKey))
        val base = floor(floor((22.0 * rec.p * A) / D) / 50.0).toInt() + 2
        val stab = if (att.types.contains(rec.t)) STAB else 1.0
        val roll = opts.roll ?: ((85 + floor(rng() * 16).toInt()) / 100.0)
        val crit = opts.crit ?: (rng() < CRIT_RATE)
        var dmg = floor(base * stab).toInt()
        dmg = floor(dmg * eff).toInt()
        dmg = floor(dmg * roll).toInt()
        dmg = floor(dmg * (if (crit) CRIT_MULT else 1.0)).toInt()
        dmg = floor(dmg * DMG_SCALE).toInt()
        dmg = maxOf(1, dmg)
        return Damage(dmg, eff, stab, crit, base, roll, effBadge(eff))
    }

    /** 난수·급소 없이 기대 데미지(난수 1.00) — AI 판단·상성 힌트용 */
    fun estimateDamage(att: BattleMon, def: BattleMon, move: MoveRec?): Int {
        val rec = move ?: return 0
        if (rec.c == "status" || !(rec.p > 0)) return 0
        val eff = effAgainst(rec.t, def.types)
        if (eff == 0.0) return 0
        return calcDamage(att, def, rec, { 0.0 }, DamageOpts(roll = 1.0, crit = false)).dmg
    }

    /* ── 몬스터 ─────────────────────────────────────── */
    class MoveSlot(var n: String, var pp: Int, var maxPp: Int)

    class BattleMon(
        var key: String,
        var speciesId: Int,
        var name: String,
        var isShiny: Boolean,
        var isOpponent: Boolean,
        var types: List<String>,
        var nature: String,
        var rarity: String,
        var stats: BaseStats,
        var maxHp: Int,
        var hp: Int,
        var moves: MutableList<MoveSlot>,
        var ranks: MutableMap<String, Int>,
        var status: String? = null,
        var sleepTurns: Int = 0,
        var guardUsed: Boolean = false,
        var fainted: Boolean = false,
        var fallback: Boolean = false,
    )

    private fun fillMoveNames(names: List<String>, types: List<String>): List<String> {
        val d = BattleData.get()
        val out = mutableListOf<String>()
        for (n in names) {
            if (out.size >= 4) break
            if (d.moves.containsKey(n) && !out.contains(n)) out.add(n)
        }
        for (n in fallbackMoves(types)) {
            if (out.size >= 4) break
            if (!out.contains(n)) out.add(n)
        }
        return out.take(4)
    }

    private fun moveSlots(names: List<String>, types: List<String>): MutableList<MoveSlot> {
        val d = BattleData.get()
        return fillMoveNames(names, types).map { n ->
            val rec = d.moves[n]
            val pp = maxOf(1, rec?.pp ?: 10)
            MoveSlot(n, pp, pp)
        }.toMutableList()
    }

    /** 도감 항목 + 종 정보 → 배틀용 몬스터 */
    fun buildMyMon(entry: DexEntry, info: MonInfo?): BattleMon {
        val inf = info ?: makeFallbackInfo(entry.speciesId)
        val types = (if (inf.types.isNotEmpty()) inf.types else listOf("normal")).take(2)
        val rarity = inf.rarity.ifEmpty { "common" }
        val nature = entry.nature.ifEmpty { "성실" }
        val stats = buildStats(inf.stats, nature, rarity)
        return BattleMon(
            key = entry.key,
            speciesId = entry.speciesId,
            name = entry.name.ifEmpty { "포켓몬" },
            isShiny = entry.isShiny,
            isOpponent = false,
            types = types,
            nature = nature,
            rarity = rarity,
            stats = stats,
            maxHp = stats.hp,
            hp = stats.hp,
            moves = moveSlots(inf.moves4, types),
            ranks = zeroRanks(),
            guardUsed = false,
            fainted = false,
            fallback = inf.fallback,
        )
    }

    private fun buildOppMon(preset: OpponentMon): BattleMon {
        val types = (if (preset.types.isNotEmpty()) preset.types else listOf("normal")).take(2)
        val rarity = preset.rarity.ifEmpty { "common" }
        val nature = preset.nature.ifEmpty { "성실" }
        val stats = buildStats(preset.stats, nature, rarity)
        return BattleMon(
            key = "opp-${preset.id}",
            speciesId = preset.id,
            name = preset.name.ifEmpty { "포켓몬" },
            isShiny = false,
            isOpponent = true,
            types = types,
            nature = nature,
            rarity = rarity,
            stats = stats,
            maxHp = stats.hp,
            hp = stats.hp,
            moves = moveSlots(preset.moves, types),
            ranks = zeroRanks(),
            guardUsed = true, /* 상대는 반짝 수호 없음(이로치 프리셋이 없다) */
            fainted = false,
        )
    }

    fun activeIndex(battle: Session, side: String): Int = if (side == "my") battle.myActive else battle.oppActive

    fun activeMon(battle: Session, side: String): BattleMon? {
        val party = if (side == "my") battle.myParty else battle.oppParty
        return party.getOrNull(activeIndex(battle, side))
    }

    fun otherSide(side: String): String = if (side == "my") "opp" else "my"

    private fun label(m: BattleMon): String = "${if (m.isShiny) "✨ " else ""}${m.name}"

    /* ── 배틀 세션 ──────────────────────────────────── */
    data class BattleAction(val side: String? = null, val type: String = "move", val index: Int = -1, val to: Int = -1)

    class Session(
        var tier: String,
        var date: String,
        var turn: Int,
        var ended: Boolean,
        var result: String?,
        var myParty: MutableList<BattleMon>,
        var oppParty: MutableList<BattleMon>,
        var myActive: Int,
        var oppActive: Int,
        var scale: Double,
        var sp: SpPool = SpPool(),
        var log: MutableList<String>,
        var oppPlan: BattleAction?,
        var previewOppMove: String?,
    )

    class BattleEvent(
        val type: String,
        var turn: Int = 0,
        var side: String? = null,
        var reason: String? = null,
        var text: String = "",
        var move: String? = null,
        var moveName: String? = null,
        var amount: Int = 0,
        var sp: Int = 0,
        var spMax: Int = 0,
        var eff: Double = 1.0,
        var badge: EffBadge? = null,
        var crit: Boolean = false,
        var hpBefore: Int = 0,
        var hpAfter: Int = 0,
        var maxHp: Int = 0,
        var status: String? = null,
        var target: String? = null,
        var by: String? = null,
        var to: Int = -1,
        var mon: BattleMon? = null,
        var ranks: Map<String, Int>? = null,
        var result: String? = null,
    )

    data class TurnResult(val events: List<BattleEvent>, val ended: Boolean, val result: String?, val turn: Int)

    private fun sumStatsOfParty(party: List<BattleMon>): Int = party.sumOf { sumStats(it.stats) }

    fun createBattle(
        tier: String = "gym",
        myMons: List<BattleMon> = emptyList(),
        oppPreset: List<OpponentMon> = emptyList(),
        dateKey: String? = null,
        rng: () -> Double = { Random.nextDouble() },
    ): Session {
        val t = if (tier in listOf("gym", "champion", "practice")) tier else "gym"
        val size = TIER_SIZE[t] ?: 3
        val myParty = myMons.take(size).toMutableList()
        val oppParty = oppPreset.take(size).map { buildOppMon(it) }.toMutableList()
        val scale = handicapScale(sumStatsOfParty(myParty), sumStatsOfParty(oppParty))
        for (m in oppParty) {
            m.stats = applyHandicap(m.stats, scale)
            m.maxHp = m.stats.hp
            m.hp = m.maxHp
        }
        val battle = Session(
            tier = t,
            date = dateKey ?: Util.dateKey(),
            turn = 1,
            ended = false,
            result = null,
            myParty = myParty,
            oppParty = oppParty,
            myActive = 0,
            oppActive = 0,
            scale = scale,
            sp = SpPool(SP_START, SP_START),
            log = mutableListOf(),
            oppPlan = null,
            previewOppMove = null,
        )
        startTurn(battle, rng)
        return battle
    }

    fun validSwitches(battle: Session, side: String): List<Int> {
        val party = if (side == "my") battle.myParty else battle.oppParty
        val act = activeIndex(battle, side)
        val out = mutableListOf<Int>()
        party.forEachIndexed { i, m -> if (i != act && !m.fainted) out.add(i) }
        return out
    }

    /* ── 상대 정하기(날짜 시드 · 오프라인 동일) ──────── */
    data class PickResult(val tier: String, val opponent: Opponent?, val party: List<OpponentMon>)

    fun pickOpponent(dateStr: String?, tier: String): PickResult {
        val d = BattleData.get()
        val iso = if (Util.isDateKey(dateStr)) dateStr!! else Util.dateKey()
        val days = LocalDate.parse(iso).toEpochDay()
        if (tier == "champion") {
            val ch = d.champion
            return PickResult(tier, ch, ch.party)
        }
        if (tier == "practice") {
            val list = d.practice
            if (list.isEmpty()) return PickResult(tier, null, emptyList())
            val idx = Math.floorMod(days, list.size.toLong()).toInt()
            return PickResult(tier, list[idx], list[idx].party)
        }
        val gyms = d.gyms
        if (gyms.isEmpty()) return PickResult("gym", null, emptyList())
        val idx = Math.floorMod(days, gyms.size.toLong()).toInt()
        return PickResult("gym", gyms[idx], gyms[idx].party)
    }

    /* ── AI ─────────────────────────────────────────── */
    private fun statusPlanScore(me: BattleMon, foe: BattleMon, rec: MoveRec): Double {
        val e = rec.e
        val hpRatio = me.hp.toDouble() / me.maxHp
        if (e != null) {
            if (e.heal != null) {
                if (me.hp >= me.maxHp) return 0.0
                return minOf(0.35, (e.heal / 100.0) * 0.7)
            }
            if (e.boost != null) {
                if (hpRatio <= 0.5) return 0.03
                val allMax = e.boost.keys.all { (me.ranks[it] ?: 0) >= 2 }
                return if (allMax) 0.0 else 0.14
            }
            if (e.ailment != null) {
                if (foe.status != null) return 0.0
                val acc = rec.a ?: 100
                return 0.12 * (acc / 100.0)
            }
        }
        return 0.0
    }

    private data class AttackScore(val index: Int, val ratio: Double)

    private fun bestAttackScore(me: BattleMon, foe: BattleMon, sp: Int = SP_MAX): AttackScore {
        var best = AttackScore(-1, 0.0)
        me.moves.forEachIndexed { i, slot ->
            if (slot.pp <= 0) return@forEachIndexed
            val rec = BattleData.get().moves[slot.n]
            if (rec == null || rec.c == "status") return@forEachIndexed
            if (moveSpCost(rec) > sp) return@forEachIndexed /* 지금 SP로 쓸 수 없는 기술은 후보에서 뺀다 */
            val dmg = estimateDamage(me, foe, rec)
            val ratio = dmg.toDouble() / maxOf(1, foe.maxHp)
            if (ratio > best.ratio) best = AttackScore(i, ratio)
        }
        return best
    }

    private data class Reserve(val to: Int, val ratio: Double)

    private fun bestReserveFor(battle: Session, side: String, foe: BattleMon): Reserve {
        val party = if (side == "my") battle.myParty else battle.oppParty
        val act = activeIndex(battle, side)
        val sp = spOf(battle, side)
        var best = Reserve(-1, 0.0)
        party.forEachIndexed { i, m ->
            if (i == act || m.fainted) return@forEachIndexed
            val r = bestAttackScore(m, foe, sp).ratio
            if (r > best.ratio) best = Reserve(i, r)
        }
        return best
    }

    private data class ScoredAction(val index: Int, val score: Double, val ratio: Double?, val rec: MoveRec?)

    /** 상대 AI의 이번 턴 행동 선택 → BattleAction(type move/switch)
     *  AI도 플레이어와 같은 팀 SP 풀을 쓰므로, 지금 SP로 쓸 수 있는 기술(PP 남음 + 비용 ≤ SP)만 고른다.
     *  쓸 수 있는 기술이 없으면 0 SP 기본 공격(index -1)으로 넘어간다. */
    fun aiChoose(battle: Session, rng: () -> Double = { Random.nextDouble() }): BattleAction {
        val me = activeMon(battle, "opp")
        val foe = activeMon(battle, "my")
        if (me == null || foe == null) return BattleAction(type = "move", index = 0)
        val sp = spOf(battle, "opp")
        val usable = me.moves.indices.filter { me.moves[it].pp > 0 && moveSpCost(me.moves[it].n) <= sp }
        if (usable.isEmpty()) return BattleAction(type = "move", index = -1) /* PP 소진·SP 부족 → 기본 공격(0 SP) */

        if (battle.tier == "practice") {
            /* 연습 — 지금 SP로 쓸 수 있는 수 중 무작위(다음 수 예고도 이 안에서 고른다) */
            val idx = usable[minOf(usable.size - 1, floor(rng() * usable.size).toInt())]
            return BattleAction(type = "move", index = idx)
        }

        val d = BattleData.get()
        /* 기술별 점수(데미지 비율 또는 변화기 점수) — SP로 쓸 수 있는 기술만 */
        val scored = usable.map { i ->
            val rec = d.moves[me.moves[i].n]
            if (rec == null) ScoredAction(i, 0.0, null, null)
            else if (rec.c == "status") ScoredAction(i, statusPlanScore(me, foe, rec), null, rec)
            else {
                val ratio = estimateDamage(me, foe, rec).toDouble() / maxOf(1, foe.maxHp)
                ScoredAction(i, ratio, ratio, rec)
            }
        }.sortedByDescending { it.score }
        val top = scored.first()
        fun randomUsable(): Int = usable[minOf(usable.size - 1, floor(rng() * usable.size).toInt())]

        val hpRatio = me.hp.toDouble() / me.maxHp
        val reserve = bestReserveFor(battle, "opp", foe)
        val bestRatio = top.ratio ?: 0.0

        if (battle.tier == "champion") {
            /* 체력이 낮으면 회복 → 방어 랭크 버프로 버티기 */
            if (hpRatio < 0.4) {
                val heal = scored.firstOrNull {
                    it.rec != null && it.rec.c == "status" && it.rec.e?.heal != null && it.score > 0
                }
                if (heal != null) return BattleAction(type = "move", index = heal.index)
                val guard = scored.firstOrNull {
                    val e = it.rec?.e
                    it.rec != null && it.rec.c == "status" && e?.boost != null &&
                        ((e.boost.containsKey("def")) || (e.boost.containsKey("spd"))) &&
                        (me.ranks["def"] ?: 0) < 2 && (me.ranks["spd"] ?: 0) < 2
                }
                if (guard != null && hpRatio < 0.28) return BattleAction(type = "move", index = guard.index)
            }
            /* 불리하면(기대 데미지 30% 미만) 더 잘 때리는 예비로 교체 — 80% */
            if (bestRatio < AI_SWITCH_RATIO && reserve.to >= 0 && reserve.ratio > bestRatio + 0.1 && rng() < (AI_SWITCH_RATE["champion"] ?: 0.8)) {
                return BattleAction(type = "switch", to = reserve.to)
            }
            if (rng() < (AI_BEST_RATE["champion"] ?: 0.95)) return BattleAction(type = "move", index = top.index)
            return BattleAction(type = "move", index = randomUsable())
        }

        /* 관장전 — 최선 88% · 무작위 12% · 크게 불리하면(기대 데미지 30% 미만) 45% 교체 */
        if (bestRatio < AI_SWITCH_RATIO && reserve.to >= 0 && reserve.ratio > bestRatio + 0.1 && rng() < (AI_SWITCH_RATE["gym"] ?: 0.45)) {
            return BattleAction(type = "switch", to = reserve.to)
        }
        if (rng() < (AI_BEST_RATE["gym"] ?: 0.88)) return BattleAction(type = "move", index = top.index)
        return BattleAction(type = "move", index = randomUsable())
    }

    /** 턴 시작 — 상대 AI 행동을 미리 정하고(연습은 기술 예고) 저장한다 */
    fun startTurn(battle: Session, rng: () -> Double = { Random.nextDouble() }): BattleAction? {
        if (battle.ended) return null
        val plan = aiChoose(battle, rng)
        battle.oppPlan = plan
        val opp = activeMon(battle, "opp")
        if (battle.tier == "practice" && plan.type == "move" && plan.index >= 0 && opp != null && plan.index < opp.moves.size) {
            battle.previewOppMove = opp.moves[plan.index].n
        } else {
            battle.previewOppMove = null
        }
        return plan
    }

    /* ── 행동 순서 ──────────────────────────────────── */
    private data class OrderedAction(
        val side: String,
        val type: String,
        val index: Int,
        val to: Int,
        val priority: Int,
        val speed: Int,
        val actor: BattleMon?,
        val order: Int,
    )

    /**
     * 교체(최우선) → 선공도 높은 기술 → (유효) 스피드 높은 쪽 → 동속 50% 난수.
     */
    fun orderActions(battle: Session, actions: List<BattleAction>, rng: () -> Double = { Random.nextDouble() }): List<BattleAction> =
        orderActionsWithActor(battle, actions, rng).map { BattleAction(it.side, it.type, it.index, it.to) }

    private fun orderActionsWithActor(
        battle: Session,
        actions: List<BattleAction>,
        rng: () -> Double = { Random.nextDouble() },
    ): List<OrderedAction> {
        val d = BattleData.get()
        val decorated = actions.mapIndexed { i, a ->
            val mon = activeMon(battle, a.side ?: "my")
            var priority = 0
            if (a.type == "switch") priority = 1000
            else if (mon != null && a.index >= 0 && a.index < mon.moves.size) {
                val rec = d.moves[mon.moves[a.index].n]
                priority = rec?.pr ?: 0
            }
            val speed = if (mon != null) effSpeed(mon) else 0
            OrderedAction(a.side ?: "my", a.type, a.index, a.to, priority, speed, mon, i)
        }
        /* 동속·동선공도일 때만 50% 난수를 뽑는다(그 밖에는 난수를 쓰지 않는다) */
        var tie = 0
        if (decorated.size == 2 && decorated[0].priority == decorated[1].priority && decorated[0].speed == decorated[1].speed) {
            tie = if (rng() < 0.5) 0 else 1
        }
        return decorated.sortedWith { a, b ->
            if (b.priority != a.priority) return@sortedWith b.priority - a.priority
            if (b.speed != a.speed) return@sortedWith b.speed - a.speed
            if (a.side == "my" && b.side == "opp") return@sortedWith (if (tie == 0) -1 else 1)
            if (a.side == "opp" && b.side == "my") return@sortedWith (if (tie == 0) 1 else -1)
            a.order - b.order
        }
    }

    /* ── 한 턴 처리 ─────────────────────────────────── */
    private fun doSwitch(battle: Session, side: String, to: Int, emit: (BattleEvent) -> Unit): Boolean {
        val party = if (side == "my") battle.myParty else battle.oppParty
        val curIdx = activeIndex(battle, side)
        val cur = party.getOrNull(curIdx)
        val next = party.getOrNull(to) ?: return false
        if (to == curIdx || next.fainted) return false
        if (cur != null) cur.ranks = zeroRanks()
        if (side == "my") battle.myActive = to else battle.oppActive = to
        next.ranks = zeroRanks()
        emit(
            BattleEvent(
                type = "switch", side = side, to = to, mon = next,
                text = "${if (cur != null) label(cur) else "?"} → ${label(next)} 교체!",
            ),
        )
        return true
    }

    private fun applyStatusEffect(
        battle: Session,
        side: String,
        mon: BattleMon,
        target: BattleMon,
        rec: MoveRec,
        emit: (BattleEvent) -> Unit,
        rng: () -> Double,
    ) {
        val e = rec.e
        if (e == null) {
            emit(BattleEvent(type = "noeffect", side = side, text = "${label(mon)}의 ${rec.k}! 하지만 아무 일도 일어나지 않았다."))
            return
        }
        if (e.heal != null) {
            if (mon.hp >= mon.maxHp) {
                emit(BattleEvent(type = "noeffect", side = side, text = "${label(mon)}의 ${rec.k}! 하지만 체력이 가득 차서 효과가 없었다."))
                return
            }
            val before = mon.hp
            val amt = minOf(mon.maxHp - mon.hp, floor((mon.maxHp * e.heal) / 100.0).toInt())
            mon.hp += amt
            emit(
                BattleEvent(
                    type = "heal", side = side, amount = amt, hpBefore = before, hpAfter = mon.hp, maxHp = mon.maxHp,
                    text = "${label(mon)}의 ${rec.k}! 체력이 ${amt} 회복됐다!",
                ),
            )
            return
        }
        if (e.boost != null) {
            var changed = false
            val parts = mutableListOf<String>()
            for ((k, v) in e.boost) {
                val before = mon.ranks[k] ?: 0
                val after = Util.clamp(before + v, -6, 6)
                if (after != before) {
                    mon.ranks[k] = after
                    changed = true
                    parts.add("${STAT_KO[k] ?: k} ${if (after > 0) "↑" else "↓"}")
                }
            }
            emit(
                BattleEvent(
                    type = "boost", side = side, ranks = mon.ranks.toMap(),
                    text = if (changed) "${label(mon)}의 ${rec.k}! ${parts.joinToString(" · ")}"
                    else "${label(mon)}의 ${rec.k}! 하지만 더 이상 변하지 않았다!",
                ),
            )
            return
        }
        if (e.ailment != null) {
            if (target.status != null) {
                emit(BattleEvent(type = "fail", side = side, text = "${label(mon)}의 ${rec.k}! 하지만 ${label(target)}는(은) 이미 상태이상이다!"))
                return
            }
            target.status = e.ailment
            if (e.ailment == "sleep") target.sleepTurns = if (rng() < 0.5) 1 else 2
            emit(
                BattleEvent(
                    type = "ailment", side = otherSide(side), status = e.ailment,
                    text = "${label(target)}는(은) ${AILMENT_KO[e.ailment] ?: e.ailment} 상태가 됐다!",
                ),
            )
        }
    }

    private fun guardOrFaint(battle: Session, side: String, emit: (BattleEvent) -> Unit): Boolean {
        val mon = activeMon(battle, side) ?: return false
        if (mon.hp > 0) return false
        if (mon.isShiny && !mon.guardUsed) {
            mon.guardUsed = true
            mon.hp = 1
            emit(BattleEvent(type = "guard", side = side, text = "✨ ${label(mon)}의 반짝 수호! 체력 1로 버텨냈다!"))
            return false
        }
        mon.hp = 0
        mon.fainted = true
        emit(BattleEvent(type = "faint", side = side, text = "${label(mon)}는(은) 쓰러졌다!"))
        return true
    }

    private fun afterFaint(battle: Session, side: String, emit: (BattleEvent) -> Unit) {
        val party = if (side == "my") battle.myParty else battle.oppParty
        val nextIdx = party.indexOfFirst { !it.fainted }
        if (nextIdx < 0) return
        if (side == "my") battle.myActive = nextIdx else battle.oppActive = nextIdx
        party[nextIdx].ranks = zeroRanks()
        emit(
            BattleEvent(
                type = "send", side = side, mon = party[nextIdx],
                text = if (side == "my") "${label(party[nextIdx])} 내보내기!" else "상대 ${label(party[nextIdx])} 등장!",
            ),
        )
    }

    private fun checkWipe(battle: Session, emit: (BattleEvent) -> Unit): Boolean {
        val myAlive = battle.myParty.any { !it.fainted }
        val oppAlive = battle.oppParty.any { !it.fainted }
        if (myAlive && oppAlive) return false
        battle.ended = true
        battle.result = when {
            !myAlive && !oppAlive -> "draw"
            oppAlive -> "lose"
            else -> "win"
        }
        battle.oppPlan = null
        battle.previewOppMove = null
        val text = when (battle.result) {
            "win" -> "승리! 상대 파티를 모두 쓰러뜨렸다!"
            "lose" -> "패배… 내 파티가 모두 쓰러졌다."
            else -> "무승부! 둘 다 마지막 포켓몬이 쓰러졌다."
        }
        emit(BattleEvent(type = "end", result = battle.result, text = text))
        return true
    }

    private fun firstUsable(mon: BattleMon?, sp: Int = SP_MAX): Int {
        if (mon == null) return 0
        val i = mon.moves.indexOfFirst { it.pp > 0 && moveSpCost(it.n) <= sp }
        return if (i >= 0) i else -1
    }

    /** 0 SP 기본 공격 — 모든 기술의 SP가 부족할 때의 안전장치 */
    private fun basicAttack(d: BattleDataBundle = BattleData.get()): MoveRec =
        d.moves["tackle"] ?: MoveRec("tackle", "몸통박치기", "normal", "physical", 40, 100, 35, 0)

    /**
     * 한 턴을 처리한다. playerAction: BattleAction(type move/switch).
     * 돌려주는 값: TurnResult(events, ended, result, turn)
     */
    fun takeTurn(
        battle: Session?,
        playerAction: BattleAction?,
        rng: () -> Double = { Random.nextDouble() },
    ): TurnResult {
        val ev = mutableListOf<BattleEvent>()
        if (battle == null || battle.ended) {
            return TurnResult(ev, true, battle?.result, battle?.turn ?: 0)
        }
        ensureSp(battle)
        val turn = battle.turn
        val emit: (BattleEvent) -> Unit = { e ->
            e.turn = turn
            ev.add(e)
            if (e.text.isNotEmpty()) {
                battle.log.add(e.text)
                if (battle.log.size > 80) battle.log.removeAt(0)
            }
        }
        val d = BattleData.get()

        /* 1. 턴 시작 — 잠듦: 잠든 턴 수를 하나 빼고 0이 되면 깨어난다 */
        val skipStart = mutableMapOf("my" to false, "opp" to false)
        for (side in listOf("my", "opp")) {
            val m = activeMon(battle, side) ?: continue
            if (m.status == "sleep") {
                m.sleepTurns = maxOf(0, m.sleepTurns - 1)
                if (m.sleepTurns > 0) {
                    skipStart[side] = true
                    emit(BattleEvent(type = "skip", side = side, reason = "sleep", text = "${label(m)}는(은) 잠들어 움직이지 못했다!"))
                } else {
                    m.status = null
                    emit(BattleEvent(type = "wake", side = side, text = "${label(m)}가(이) 잠에서 깨어났다!"))
                }
            }
        }

        /* 2. 행동 결정(상대는 턴 시작 때 정해 둔 계획) */
        val plan = battle.oppPlan
        var oppAction = if (plan != null && (plan.type == "move" || plan.type == "switch")) {
            plan.copy(side = "opp")
        } else {
            aiChoose(battle, rng).copy(side = "opp")
        }
        var myAction = (playerAction ?: BattleAction(type = "move", index = 0)).copy(side = "my")
        /* 잘못된 교체 대상은 막는다(지금 싸우는 중·기절) */
        if (myAction.type == "switch") {
            val party = battle.myParty
            val to = myAction.to
            if (to == battle.myActive || to < 0 || to >= party.size || party[to].fainted) {
                myAction = BattleAction(side = "my", type = "move", index = 0)
            }
        }
        if (oppAction.type == "switch") {
            val party = battle.oppParty
            val to = oppAction.to
            if (to == battle.oppActive || to < 0 || to >= party.size || party[to].fainted) {
                oppAction = BattleAction(side = "opp", type = "move", index = firstUsable(party.getOrNull(battle.oppActive), spOf(battle, "opp")))
            }
        }

        /* 3. 순서 결정 */
        val ordered = orderActionsWithActor(battle, listOf(myAction, oppAction), rng)

        /* 4. 행동 실행 */
        for (act in ordered) {
            if (battle.ended) break
            val side = act.side
            /* 턴 시작 때 행동을 고른 원래 몬스터 — 그 사이 기절해 다른 파트너가 나왔다면 이 턴엔 움직이지 않는다 */
            val actor = act.actor ?: activeMon(battle, side)
            if (activeMon(battle, side) !== actor) continue
            if (actor == null) continue
            val mon = actor
            val foe = activeMon(battle, otherSide(side))
            if (mon.fainted) continue

            if (act.type == "switch") {
                if (skipStart[side] == true || mon.status == "sleep") continue
                if (mon.status == "paralysis" && rng() < 0.25) {
                    emit(BattleEvent(type = "skip", side = side, reason = "paralysis", text = "${label(mon)}는(은) 몸이 저려서 움직이지 못했다!"))
                    continue
                }
                doSwitch(battle, side, act.to, emit)
                continue
            }

            if (skipStart[side] == true) continue
            if (mon.status == "sleep") {
                emit(BattleEvent(type = "skip", side = side, reason = "sleep", text = "${label(mon)}는(은) 잠들어 움직이지 못했다!"))
                continue
            }
            if (mon.status == "paralysis" && rng() < 0.25) {
                emit(BattleEvent(type = "skip", side = side, reason = "paralysis", text = "${label(mon)}는(은) 몸이 저려서 움직이지 못했다!"))
                continue
            }
            if (foe == null || foe.fainted) continue

            var rec: MoveRec
            var moveName: String
            var spCost = 0
            if (act.index == -1) {
                /* 기본 공격(0 SP) — 폴백 */
                rec = basicAttack(d)
                moveName = rec.k
            } else {
                val slot = mon.moves.getOrNull(act.index) ?: continue
                val mrec = d.moves[slot.n] ?: continue
                spCost = moveSpCost(mrec)
                if (spCost > spOf(battle, side)) {
                    /* SP 부족 — 선택 자체가 막혀 있지만, 만약 들어오면 0 SP 기본 공격으로 안전하게 전환 */
                    emit(BattleEvent(type = "nosp", side = side, text = "⚡ ${label(mon)}은(는) SP가 부족해 기본 공격으로 전환!"))
                    rec = basicAttack(d)
                    moveName = rec.k
                    spCost = 0
                } else {
                    if (slot.pp <= 0) {
                        emit(BattleEvent(type = "nopp", side = side, text = "${label(mon)}의 ${d.moves[slot.n]?.k ?: slot.n}은(는) PP가 다 떨어졌다!"))
                        continue
                    }
                    slot.pp -= 1
                    rec = mrec
                    moveName = mrec.k
                }
            }
            /* SP 소모 — 기술을 실제로 시도했을 때(빗나가도 소모, 기본 공격은 0 SP) */
            if (spCost > 0) {
                val left = maxOf(0, spOf(battle, side) - spCost)
                if (side == "my") battle.sp.my = left else battle.sp.opp = left
                emit(
                    BattleEvent(
                        type = "spend", side = side, amount = spCost, sp = left, spMax = SP_MAX,
                        text = "⚡ ${label(mon)} $moveName — SP −$spCost ($left/$SP_MAX)",
                    ),
                )
            }

            /* 명중 판정 — 1~100 난수 ≤ 명중률 (null = 반드시 명중) */
            val acc = rec.a ?: 100
            val hitRoll = floor(rng() * 100).toInt() + 1
            if (hitRoll > acc) {
                emit(BattleEvent(type = "miss", side = side, move = rec.n, moveName = moveName, text = "${label(mon)}의 ${moveName}! 하지만 빗나갔다!"))
                continue
            }

            if (rec.c == "status") {
                emit(BattleEvent(type = "move", side = side, move = rec.n, moveName = moveName, text = "${label(mon)}의 ${moveName}!"))
                applyStatusEffect(battle, side, mon, foe, rec, emit, rng)
                continue
            }

            val res = calcDamage(mon, foe, rec, rng)
            if (res.eff == 0.0) {
                emit(BattleEvent(type = "move", side = side, move = rec.n, moveName = moveName, text = "${label(mon)}의 ${moveName}!"))
                emit(BattleEvent(type = "noeffect", side = side, target = otherSide(side), text = "하지만 ${label(foe)}에게 효과가 없었다!"))
                continue
            }
            val before = foe.hp
            foe.hp = maxOf(0, foe.hp - res.dmg)
            emit(BattleEvent(type = "move", side = side, move = rec.n, moveName = moveName, badge = res.badge, eff = res.eff, text = "${label(mon)}의 ${moveName}!"))
            emit(
                BattleEvent(
                    type = "damage", side = otherSide(side), by = side, move = rec.n, moveName = moveName,
                    amount = res.dmg, eff = res.eff, badge = res.badge, crit = res.crit,
                    hpBefore = before, hpAfter = foe.hp, maxHp = foe.maxHp,
                    text = "${if (res.crit) "급소! " else ""}${res.badge.text} → ${label(foe)}에게 ${res.dmg} 피해!",
                ),
            )
            if (foe.hp <= 0) {
                val fainted = guardOrFaint(battle, otherSide(side), emit)
                if (fainted) {
                    if (checkWipe(battle, emit)) break
                    afterFaint(battle, otherSide(side), emit)
                }
            }
        }

        /* 5. 턴 끝 — 화상 1/16 · 독 1/8 (둘 다 내림, 최소 1) */
        if (!battle.ended) {
            class Residual(val side: String, val status: String, val amount: Int, val hpBefore: Int, val hpAfter: Int)
            val residual = mutableListOf<Residual>()
            for (side in listOf("my", "opp")) {
                val m = activeMon(battle, side) ?: continue
                if (m.fainted) continue
                if (m.status == "burn" || m.status == "poison") {
                    val amt = maxOf(1, floor(m.maxHp / (if (m.status == "burn") 16.0 else 8.0)).toInt())
                    val before = m.hp
                    m.hp = maxOf(0, m.hp - amt)
                    residual.add(Residual(side, m.status!!, amt, before, m.hp))
                }
            }
            for (r in residual) {
                emit(
                    BattleEvent(
                        type = "residual", side = r.side, status = r.status, amount = r.amount,
                        hpBefore = r.hpBefore, hpAfter = r.hpAfter, maxHp = activeMon(battle, r.side)?.maxHp ?: 1,
                        text = "${AILMENT_KO[r.status] ?: r.status} 피해! ${activeMon(battle, r.side)?.let { label(it) } ?: ""}에게 ${r.amount} 피해!",
                    ),
                )
            }
            val faintedSides = mutableListOf<String>()
            for (side in listOf("my", "opp")) {
                val m = activeMon(battle, side)
                if (m != null && m.hp <= 0) {
                    if (guardOrFaint(battle, side, emit)) faintedSides.add(side)
                }
            }
            if (faintedSides.isNotEmpty()) {
                if (!checkWipe(battle, emit)) {
                    for (side in faintedSides) afterFaint(battle, side, emit)
                }
            }
        }

        /* 6. 턴 끝 — SP +2 회복(상한 10 · 교체한 턴에도) → 다음 턴 */
        if (!battle.ended) {
            for (side in listOf("my", "opp")) {
                val before = spOf(battle, side)
                val after = minOf(SP_MAX, before + SP_REGEN)
                if (side == "my") battle.sp.my = after else battle.sp.opp = after
                val gained = after - before
                emit(
                    BattleEvent(
                        type = "sp", side = side, amount = gained, sp = after, spMax = SP_MAX,
                        text = if (gained > 0) "⚡ ${if (side == "my") "내" else "상대"} SP +$gained ($after/$SP_MAX)" else "",
                    ),
                )
            }
            battle.turn += 1
            startTurn(battle, rng)
        }

        return TurnResult(ev, battle.ended, battle.result, turn)
    }

    /* ── 추천 자동 편성 ──────────────────────────────── */
    /**
     * pokedex 항목들 + infoOf(entry) → info 로 6칸을 결정적으로 채운다.
     * 전투력(최종 6스탯 합) + 타입 커버리지 + 진화 라인 중복 최소 + 속도 요원 1마리.
     */
    fun recommendParty(entries: List<DexEntry>, infoOf: (DexEntry) -> MonInfo?, limit: Int = 6): List<String> {
        class Item(
            val entry: DexEntry,
            val stats: BaseStats,
            val power: Int,
            val cover: Set<String>,
            val chainIds: List<Int>,
        )
        val items = mutableListOf<Item>()
        for (e in entries) {
            val info = infoOf(e) ?: continue
            val stats = buildStats(info.stats, e.nature.ifEmpty { "성실" }, info.rarity.ifEmpty { "common" })
            val power = sumStats(stats)
            val cover = linkedSetOf<String>()
            for (n in info.moves4) {
                val rec = BattleData.get().moves[n] ?: continue
                if (rec.c == "status" || !(rec.p > 0)) continue
                for (def in TYPES) if (typeMult(rec.t, def) >= 2) cover.add(def)
            }
            val chains = (if (e.chainIds.isNotEmpty()) e.chainIds else listOf(e.speciesId))
            items.add(Item(e, stats, power, cover, chains))
        }
        if (items.isEmpty()) return emptyList()
        /* 속도 요원 — 스피드 최상위 1마리 */
        var speedAgent: Item? = null
        for (it in items) if (speedAgent == null || it.stats.spe > speedAgent.stats.spe) speedAgent = it

        val chosen = mutableListOf<Item>()
        val usedChains = HashSet<Int>()
        val covered = HashSet<String>()
        var tookSpeedAgent = false
        fun cmp(a: Item, b: Item): Int {
            val d = (a.entry.dexNo) - (b.entry.dexNo)
            if (d != 0) return d
            return a.entry.key.compareTo(b.entry.key)
        }

        while (chosen.size < limit && chosen.size < items.size) {
            var best: Item? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (it in items) {
                if (chosen.contains(it)) continue
                val overlap = it.chainIds.any { usedChains.contains(it) }
                var fresh = 0
                for (t in it.cover) if (!covered.contains(t)) fresh += 1
                var score = it.power + fresh * 80.0
                if (it === speedAgent && !tookSpeedAgent) score += 150.0
                if (overlap) score -= 100000.0
                if (score > bestScore || (score == bestScore && best != null && cmp(it, best) < 0)) {
                    bestScore = score
                    best = it
                }
            }
            if (best == null) break
            chosen.add(best)
            if (best === speedAgent) tookSpeedAgent = true
            for (id in best.chainIds) usedChains.add(id)
            for (t in best.cover) covered.add(t)
        }
        return chosen.map { it.entry.key }
    }

    /* ── 도전권 · 일일 초기화 ────────────────────────── */
    private fun settingsOf(state: SaveState): BattleSettings {
        state.settings.battle = BattleSchema.makeSettings(state.settings.battle)
        return state.settings.battle
    }

    private fun ensureBattle(state: SaveState): BattleState {
        val b = state.battle
        if (b.date.isEmpty() && state.meta.activeDate.isNotEmpty()) {
            val keys = state.pokemon.pokedex.map { it.key }.toSet()
            state.battle = BattleSchema.normalizeBattleState(b, state.meta.activeDate, keys)
        }
        return state.battle
    }

    /** 날짜가 바뀌면 일일 값만 0으로 — 배지·트로피·최근 전적·파티·moveCache 는 영구 */
    fun dailyReset(state: SaveState?): Boolean {
        if (state == null || state.meta == null) return false
        val today = state.meta.activeDate
        val b = ensureBattle(state)
        if (b.date == today) return false
        b.date = today
        b.usedToday = 0
        b.coinsToday = 0
        b.winsToday = 0
        b.lossesToday = 0
        return true
    }

    data class TicketInfo(
        val mode: String,
        val cap: Int,
        val used: Int,
        val checked: Int,
        val unlocked: Int,
        val remaining: Int,
        val goalAchieved: Boolean,
        val enabled: Boolean,
    )

    /**
     * 남은 도전권
     *  · mode 'goal'(기본): 오늘 목표 달성(dayStats.goalAchieved) 시 maxTickets 장이 열리고, 미달성이면 회수(이미 쓴 장은 유지)
     *  · mode 'check': min(오늘 완료+지각 수, maxTickets) − usedToday
     */
    fun ticketInfo(state: SaveState): TicketInfo {
        val sb = settingsOf(state)
        val b = ensureBattle(state)
        val today = state.meta.activeDate
        val log = state.dailyLogs[today]
        val items = log?.items ?: emptyList()
        var checked = 0
        for (it in items) if (it.status == "done" || it.status == "late") checked += 1
        val st = Game.dayStats(state, today)
        val rawTickets = if (sb.maxTickets == 0) 2 else sb.maxTickets
        val cap = maxOf(1, minOf(5, Math.round(rawTickets.toDouble()).toInt()))
        val mode = if (sb.ticketMode == "check") "check" else "goal"
        val used = maxOf(0, b.usedToday)
        var unlocked = 0
        if (sb.enabled) {
            unlocked = if (mode == "check") minOf(checked, cap) else if (st.goalAchieved) cap else 0
        }
        val remaining = maxOf(0, unlocked - used)
        return TicketInfo(mode, cap, used, checked, unlocked, remaining, st.goalAchieved, sb.enabled)
    }

    fun ticketCount(state: SaveState): Int = ticketInfo(state).remaining

    data class BeginResult(val ok: Boolean, val used: Boolean, val remaining: Int, val reason: String? = null)

    /** 도전 경기 시작 — 도전권 1장을 지금 쓴다(연습은 0장) */
    fun beginChallenge(state: SaveState, tier: String): BeginResult {
        val sb = settingsOf(state)
        if (!sb.enabled) return BeginResult(false, false, 0, "disabled")
        if (tier == "practice") return BeginResult(true, false, ticketInfo(state).remaining)
        if (tier != "gym" && tier != "champion") return BeginResult(false, false, 0, "tier")
        dailyReset(state)
        val info = ticketInfo(state)
        if (info.remaining <= 0) return BeginResult(false, false, 0, "no-ticket")
        state.battle.usedToday = maxOf(0, state.battle.usedToday) + 1
        return BeginResult(true, true, ticketInfo(state).remaining)
    }

    /* ── 정산(보상 · 배지 · 기록) ────────────────────── */
    data class SettleInfo(
        val tier: String,
        val result: String,
        val turns: Int = 0,
        val party: List<String> = emptyList(),
        val partyNames: List<String> = emptyList(),
        val survivors: Int = 0,
        val opponentName: String? = null,
        val opponentParty: List<Int> = emptyList(),
        val gymId: String? = null,
        val badgeName: String? = null,
        val consumeTicket: Boolean = true,
    )

    data class Settlement(
        val tier: String,
        val result: String,
        val turns: Int,
        val reward: Int,
        val coins: Int,
        val granted: Int,
        val cap: Int,
        val capped: Boolean,
        val atCap: Boolean,
        val newBadge: String?,
        val badge: String?,
        val newTrophy: Boolean,
        val trophy: Boolean,
        val record: BattleRecent?,
        val history: HistoryEntry?,
        val ticketUsed: Boolean,
    )

    /**
     * settle(state, info)
     *  · 관장전 승리 +15 · 챔피언전 승리 +25 · 패배/무승부 위로 +3 · 하루 코인 상한(기본 40)에서 자름
     *  · 관장 배지·챔피언 트로피는 첫 승리에서만. 연습은 아무것도 남기지 않는다.
     */
    fun settle(state: SaveState, info: SettleInfo): Settlement {
        val sb = settingsOf(state)
        val b = ensureBattle(state)
        val today = state.meta.activeDate
        if (b.date != today) dailyReset(state)
        val tier = if (info.tier in listOf("gym", "champion", "practice")) info.tier else "gym"
        val result = if (info.result in listOf("win", "lose", "draw")) info.result else "lose"
        val turns = maxOf(0, info.turns)
        val survivors = maxOf(0, info.survivors)

        if (tier == "practice") {
            return Settlement(
                tier = tier, result = result, turns = turns, reward = 0, coins = 0, granted = 0,
                cap = sb.dailyCoinCap, capped = false, atCap = false,
                newBadge = null, badge = null, newTrophy = false, trophy = false,
                record = null, history = null, ticketUsed = false,
            )
        }

        val ticketUsed = info.consumeTicket
        if (ticketUsed) b.usedToday = maxOf(0, b.usedToday + 1)

        val reward = REWARDS[tier]?.get(result) ?: 0
        val cap = maxOf(0, sb.dailyCoinCap)
        val room = maxOf(0, cap - b.coinsToday)
        val granted = minOf(reward, room)
        b.coinsToday = minOf(cap, maxOf(0, b.coinsToday) + granted)
        if (granted > 0) state.coins = maxOf(0, state.coins) + granted

        var newBadge: String? = null
        if (tier == "gym" && result == "win") {
            val gid = info.gymId?.takeIf { BADGES.contains(it) }
            if (gid != null && !b.badges.contains(gid)) {
                b.badges.add(gid)
                newBadge = gid
            }
        }
        var newTrophy = false
        if (tier == "champion" && result == "win" && !b.trophy) {
            b.trophy = true
            newTrophy = true
        }

        if (result == "win") b.winsToday = maxOf(0, b.winsToday) + 1
        else if (result == "lose") b.lossesToday = maxOf(0, b.lossesToday) + 1

        val opponentName = (info.opponentName?.takeIf { it.isNotEmpty() } ?: if (tier == "champion") "루틴 마스터" else "관장").take(40)
        val partyKeys = info.party.take(6).map { it }
        val oppPartyIds = info.opponentParty.take(6)
        val record = BattleRecent().apply {
            at = Util.nowIso()
            date = today
            time = Util.nowHHMM()
            this.tier = tier
            this.result = result
            this.turns = turns
            coins = granted
            party = partyKeys.toMutableList()
            this.survivors = survivors
            opponent = opponentName
            opponentParty = oppPartyIds.toMutableList()
            badge = newBadge ?: if (newTrophy) "trophy" else null
        }
        b.recent.add(0, record)
        if (b.recent.size > BattleSchema.RECENT_MAX) {
            while (b.recent.size > BattleSchema.RECENT_MAX) b.recent.removeAt(b.recent.size - 1)
        }

        val resultName = when (result) {
            "win" -> "승리"
            "lose" -> "패배"
            else -> "무승부"
        }
        val name = "${if (tier == "gym") "관장전" else "챔피언전"} $resultName"
        val partyNames = info.partyNames.filter { it.isNotBlank() }
        val who = if (partyNames.isNotEmpty()) {
            if (partyNames.size > 1) "${partyNames[0]} 외 ${partyNames.size - 1}마리" else partyNames[0]
        } else {
            partyKeys.firstOrNull() ?: "내 파티"
        }
        val badgeName = info.badgeName?.takeIf { it.isNotEmpty() }
        val extra = when {
            newBadge != null -> " · ${badgeName ?: BADGE_NAME[newBadge] ?: "배지"}"
            newTrophy -> " · 👑 챔피언 트로피"
            else -> ""
        }
        val note = "$who vs $opponentName · ${turns}턴$extra"
        val hist = History.add(
            state = state,
            kind = HistoryEntry.KIND_BATTLE,
            name = name,
            emoji = "⚔️",
            qty = 1,
            coins = granted,
            xp = 0.0,
            source = "battle",
            note = note,
        )

        return Settlement(
            tier = tier, result = result, turns = turns, reward = reward, coins = granted, granted = granted,
            cap = cap, capped = granted < reward || room <= 0, atCap = b.coinsToday >= cap,
            newBadge = newBadge, badge = newBadge, newTrophy = newTrophy, trophy = newTrophy,
            record = record, history = hist, ticketUsed = ticketUsed,
        )
    }
}
