package io.github.jeonghunkim85.pokeroutine.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * 세이브 JSON ↔ SaveState.
 *
 * 웹앱(poke-routine/js/store.js)의 normalizeState / buildExport / validateSave 를 한 줄씩 옮겨,
 * · 웹앱이 내보낸 poke-routine-save-*.json
 * · Drive appDataFolder 의 poke-routine-save.json
 * 두 파일을 필드 손실 없이 읽고, 다시 웹앱이 읽을 수 있는 모양으로 쓴다.
 */
object SaveCodec {

    /** 읽을 때 받아 두는 기록 수 상한(보관 규칙은 game/History.prune 이 지킨다 — History.MAX 500 보다 넉넉하게) */
    private const val HISTORY_HARD_CAP = 1000

    private val pretty = Json { prettyPrint = true; encodeDefaults = true }
    private val compact = Json { prettyPrint = false }

    /* ── JS 값을 흉내 내는 작은 도우미 ───────────────── */

    /** JS 의 truthiness — null/undefined·false·0·NaN·""·빈 값은 거짓 */
    fun truthy(el: JsonElement?): Boolean {
        if (el == null || el is JsonNull) return false
        if (el is JsonArray || el is JsonObject) return true
        val p = el as? JsonPrimitive ?: return false
        if (p.isString) return p.content.isNotEmpty()
        p.booleanOrNull?.let { return it }
        val d = p.content.toDoubleOrNull()
        return d != null && !d.isNaN() && d != 0.0
    }

    private fun scalarText(el: JsonElement?): String? {
        val p = el as? JsonPrimitive ?: return null
        return p.content
    }

    /** String(x || default) */
    private fun strOr(el: JsonElement?, default: String): String =
        if (!truthy(el)) default else (scalarText(el) ?: default)

    private fun strOrNull(el: JsonElement?): String? = if (!truthy(el)) null else scalarText(el)

    private fun numOr(el: JsonElement?, default: Double): Double {
        val t = scalarText(el) ?: return default
        val d = t.toDoubleOrNull() ?: return default
        return if (d.isNaN()) default else d
    }

    private fun intOr(el: JsonElement?, default: Int): Int = numOr(el, default.toDouble()).toInt()

    private fun obj(el: JsonElement?): JsonObject? = el as? JsonObject

    private fun arr(el: JsonElement?): JsonArray? = el as? JsonArray

    private fun JsonObject.field(key: String): JsonElement? = this[key]

    private fun jsonPrim(v: Number): JsonPrimitive = JsonPrimitive(v)
    private fun jsonPrim(v: Boolean): JsonPrimitive = JsonPrimitive(v)
    private fun str(v: String?): JsonElement = v?.let { JsonPrimitive(it) } ?: JsonNull

    private fun slice(s: String, max: Int): String = if (s.length > max) s.substring(0, max) else s

    /* ── 도감 마일스톤 설정 보정(웹 store.js clampDexUnit/clampDexCoins 와 같은 규칙) ── */
    private fun clampDexUnit(el: JsonElement?): Int {
        if (el == null || el is JsonNull) return Settings.DEX_MILESTONE_UNIT_DEFAULT
        val p = el as? JsonPrimitive ?: return Settings.DEX_MILESTONE_UNIT_DEFAULT
        if (p.isString && p.content.isEmpty()) return Settings.DEX_MILESTONE_UNIT_DEFAULT
        val d = p.content.toDoubleOrNull() ?: return Settings.DEX_MILESTONE_UNIT_DEFAULT
        if (d.isNaN() || d.isInfinite()) return Settings.DEX_MILESTONE_UNIT_DEFAULT
        return Util.clamp(Math.round(d).toInt(), Settings.DEX_MILESTONE_UNIT_MIN, Settings.DEX_MILESTONE_UNIT_MAX)
    }

    private fun clampDexCoins(el: JsonElement?): Int {
        if (el == null || el is JsonNull) return Settings.DEX_MILESTONE_COINS_DEFAULT
        val p = el as? JsonPrimitive ?: return Settings.DEX_MILESTONE_COINS_DEFAULT
        if (p.isString && p.content.isEmpty()) return Settings.DEX_MILESTONE_COINS_DEFAULT
        val d = p.content.toDoubleOrNull() ?: return Settings.DEX_MILESTONE_COINS_DEFAULT
        if (d.isNaN() || d.isInfinite()) return Settings.DEX_MILESTONE_COINS_DEFAULT
        return Util.clamp(Math.round(d).toInt(), 0, Settings.DEX_MILESTONE_COINS_MAX)
    }

    /* ── ⚔️ 배틀 설정·세이브(v2) 정규화 — 웹 store.js makeBattleSettings / makeBattleState 와 같은 규칙 ── */

    /** JSON 값이 정확히 boolean false 인가 — 웹의 `x !== false` 대응 */
    private fun isExplicitFalse(el: JsonElement?): Boolean =
        el is JsonPrimitive && !el.isString && el.booleanOrNull == false && el.content == "false"

    fun makeBattleSettings(el: JsonElement?): BattleSettings {
        val o = obj(el) ?: JsonObject(emptyMap())
        val s = BattleSettings()
        s.enabled = !isExplicitFalse(o.field("enabled"))
        s.ticketMode = scalarText(o.field("ticketMode"))?.takeIf { BattleSchema.TICKET_MODES.contains(it) }
            ?: BattleSchema.DEFAULT_TICKET_MODE
        s.maxTickets = parseBattleTickets(o.field("maxTickets"))
        s.dailyCoinCap = parseBattleCoinCap(o.field("dailyCoinCap"))
        s.practice = truthy(o.field("practice"))
        return BattleSchema.makeSettings(s)
    }

    private fun parseBattleTickets(el: JsonElement?): Int {
        if (el == null || el is JsonNull) return BattleSchema.DEFAULT_MAX_TICKETS
        val p = el as? JsonPrimitive ?: return BattleSchema.DEFAULT_MAX_TICKETS
        if (p.isString && p.content.isEmpty()) return BattleSchema.DEFAULT_MAX_TICKETS
        val d = p.content.toDoubleOrNull() ?: return BattleSchema.DEFAULT_MAX_TICKETS
        if (d.isNaN() || d.isInfinite()) return BattleSchema.DEFAULT_MAX_TICKETS
        return Util.clamp(Math.round(d).toInt(), BattleSchema.TICKET_MIN, BattleSchema.TICKET_MAX)
    }

    private fun parseBattleCoinCap(el: JsonElement?): Int {
        if (el == null || el is JsonNull) return BattleSchema.DEFAULT_DAILY_COIN_CAP
        val p = el as? JsonPrimitive ?: return BattleSchema.DEFAULT_DAILY_COIN_CAP
        if (p.isString && p.content.isEmpty()) return BattleSchema.DEFAULT_DAILY_COIN_CAP
        val d = p.content.toDoubleOrNull() ?: return BattleSchema.DEFAULT_DAILY_COIN_CAP
        if (d.isNaN() || d.isInfinite()) return BattleSchema.DEFAULT_DAILY_COIN_CAP
        return Util.clamp(Math.round(d / 10.0).toInt() * 10, BattleSchema.COIN_CAP_MIN, BattleSchema.COIN_CAP_MAX)
    }

    private fun normBattleRecent(el: JsonElement?): BattleRecent? {
        val o = obj(el) ?: return null
        val tier = strOrNull(o.field("tier"))?.takeIf { BattleSchema.TIERS.contains(it) } ?: return null
        val result = strOrNull(o.field("result"))?.takeIf { BattleSchema.RESULTS.contains(it) } ?: return null
        val party = arr(o.field("party"))?.take(6)?.map { scalarText(it) ?: "" }?.toMutableList() ?: mutableListOf()
        val oppParty = arr(o.field("opponentParty"))?.take(6)?.mapNotNull { e ->
            val d = scalarText(e)?.toDoubleOrNull() ?: return@mapNotNull null
            if (d.isNaN() || d.isInfinite()) null else Math.round(d).toInt()
        }?.toMutableList() ?: mutableListOf()
        return BattleRecent().apply {
            at = scalarText(o.field("at")) ?: Util.nowIso()
            date = strOrNull(o.field("date"))?.takeIf { Util.isDateKey(it) }
            time = strOrNull(o.field("time"))?.takeIf { Util.isTimeString(it) } ?: "00:00"
            this.tier = tier
            this.result = result
            turns = maxOf(0, Math.round(numOr(o.field("turns"), 0.0)).toInt())
            coins = maxOf(0, Math.round(numOr(o.field("coins"), 0.0)).toInt())
            this.party = party
            survivors = maxOf(0, Math.round(numOr(o.field("survivors"), 0.0)).toInt())
            opponent = slice(strOr(o.field("opponent"), ""), 40)
            this.opponentParty = oppParty
            badge = scalarText(o.field("badge"))?.let { slice(it, 20) }?.takeIf { o.field("badge") is JsonPrimitive && (o.field("badge") as JsonPrimitive).isString }
        }
    }

    fun makeBattleState(raw: JsonElement?, activeDate: String, pokedexKeys: Set<String>? = null): BattleState {
        val o = obj(raw) ?: JsonObject(emptyMap())
        val today = if (Util.isDateKey(activeDate)) activeDate else Util.dateKey()
        val sameDay = strOrNull(o.field("date")) == today
        val party = mutableListOf<String>()
        arr(o.field("party"))?.let { list ->
            for (el in list) {
                val key = scalarText(el) ?: continue
                if (party.contains(key)) continue
                if (pokedexKeys != null && !pokedexKeys.contains(key)) continue
                party.add(key)
                if (party.size >= 6) break
            }
        }
        val moveCache = LinkedHashMap<String, List<String>>()
        obj(o.field("moveCache"))?.let { mc ->
            var n = 0
            for ((sid, listEl) in mc) {
                if (n >= BattleSchema.MOVE_CACHE_MAX) break
                if (!Regex("^\\d+$").matches(sid)) continue
                val list = arr(listEl) ?: continue
                if (list.size != 4) continue
                val moves = list.map { slice(scalarText(it) ?: "", 40) }
                if (moves.distinct().size != 4) continue
                moveCache[sid] = moves
                n += 1
            }
        }
        val badges = mutableListOf<String>()
        arr(o.field("badges"))?.forEach { el ->
            val b = scalarText(el) ?: return@forEach
            if (BattleSchema.BADGES.contains(b) && !badges.contains(b)) badges.add(b)
        }
        val recent = mutableListOf<BattleRecent>()
        arr(o.field("recent"))?.forEach { el ->
            if (recent.size >= BattleSchema.RECENT_MAX) return@forEach
            normBattleRecent(el)?.let { recent.add(it) }
        }
        return BattleState().apply {
            date = today
            usedToday = if (sameDay) maxOf(0, Math.round(numOr(o.field("usedToday"), 0.0)).toInt()) else 0
            coinsToday = if (sameDay) maxOf(0, minOf(BattleSchema.COIN_CAP_MAX, Math.round(numOr(o.field("coinsToday"), 0.0)).toInt())) else 0
            winsToday = if (sameDay) maxOf(0, Math.round(numOr(o.field("winsToday"), 0.0)).toInt()) else 0
            lossesToday = if (sameDay) maxOf(0, Math.round(numOr(o.field("lossesToday"), 0.0)).toInt()) else 0
            this.badges = badges
            trophy = truthy(o.field("trophy"))
            this.party = party
            this.moveCache = moveCache
            this.recent = recent
        }
    }

    /* ── 기본값 ─────────────────────────────────────── */

    fun makeBag(src: JsonObject?): Bag {
        val bag = Bag()
        for (k in SaveState.BAG_KEYS) {
            val n = Math.round(numOr(src?.field(k), 0.0)).toInt()
            bag.set(k, maxOf(0, n))
        }
        return bag
    }

    fun makeRoutine(src: JsonObject): Routine {
        val daysRaw = arr(src.field("days"))
        val days = if (daysRaw != null) {
            daysRaw.mapNotNull { el ->
                val d = numOr(el, Double.NaN)
                if (d.isNaN()) null else Math.round(d).toInt().takeIf { it in 0..6 }
            }
        } else listOf(0, 1, 2, 3, 4, 5, 6)
        return Routine().apply {
            id = strOrNull(src.field("id")) ?: Util.uid("rt")
            title = slice(strOr(src.field("title"), "새 루틴"), 60)
            emoji = slice(strOr(src.field("emoji"), "✅"), 8)
            deadline = strOrNull(src.field("deadline"))?.takeIf { Util.isTimeString(it) }
            this.days = days.distinct().sorted().toMutableList()
            active = src.field("active")?.let { truthy(it) } ?: true
            doubleXp = truthy(src.field("doubleXp"))
            createdAt = strOrNull(src.field("createdAt")) ?: Util.nowIso()
        }
    }

    fun createDefaultState(now: String = Util.nowIso(), today: String = Util.dateKey()): SaveState {
        val state = SaveState()
        state.version = SaveState.SCHEMA_VERSION
        state.createdAt = now
        state.settings = Settings()
        state.routines = SaveState.DEFAULT_ROUTINES.map { (title, emoji, deadline) ->
            Routine().apply {
                id = Util.uid("rt")
                this.title = title
                this.emoji = emoji
                this.deadline = deadline
                days = mutableListOf(0, 1, 2, 3, 4, 5, 6)
                active = true
                doubleXp = false
                createdAt = now
            }
        }.toMutableList()
        state.dailyLogs = LinkedHashMap()
        state.pokemon = PokemonBox()
        state.coins = 0
        state.bag = Bag()
        state.shinyCharm = false
        state.battle = BattleSchema.defaultState(today)
        state.security = Security().apply { pin = SaveState.DEFAULT_PIN; pinChanged = false; updatedAt = now }
        state.sync = SyncConfig()
        state.meta = Meta().apply { activeDate = today; lastOpenedAt = now; savedAt = now }
        return state
    }

    /* ── 정규화(불러오기·마이그레이션 공용) ─────────────── */

    private fun normItem(raw: JsonElement?): LogItem? {
        val o = obj(raw) ?: return null
        val title = strOr(o.field("title"), "").trim()
        if (title.isEmpty()) return null
        return LogItem().apply {
            id = strOrNull(o.field("id")) ?: Util.uid("it")
            routineId = strOrNull(o.field("routineId"))
            this.title = slice(title, 80)
            emoji = slice(strOr(o.field("emoji"), "✅"), 8)
            deadline = strOrNull(o.field("deadline"))?.takeIf { Util.isTimeString(it) }
            isAdHoc = truthy(o.field("isAdHoc"))
            carryOver = truthy(o.field("carryOver"))
            doubleXp = truthy(o.field("doubleXp"))
            status = strOrNull(o.field("status"))?.takeIf { SaveState.STATUSES.contains(it) } ?: LogItem.STATUS_PENDING
            completedAt = strOrNull(o.field("completedAt"))?.takeIf { Util.isTimeString(it) }
            xpEarned = numOr(o.field("xpEarned"), 0.0)
            xpMax = numOr(o.field("xpMax"), 0.0)
            retro = truthy(o.field("retro"))
        }
    }

    private fun normLog(key: String, raw: JsonElement?): DailyLog {
        val o = obj(raw)
        val items = arr(o?.field("items"))?.mapNotNull { normItem(it) }?.toMutableList() ?: mutableListOf()
        return DailyLog().apply {
            date = key
            this.items = items
            goal = intOr(o?.field("goal"), 0)
            goalAchieved = truthy(o?.field("goalAchieved"))
            confirmed = truthy(o?.field("confirmed"))
            xpGranted = maxOf(0.0, numOr(o?.field("xpGranted"), 0.0))
            coinsGranted = maxOf(0, Math.round(numOr(o?.field("coinsGranted"), 0.0)).toInt())
            goalBonusGranted = truthy(o?.field("goalBonusGranted"))
            editedAt = (o?.field("editedAt") as? JsonPrimitive)?.takeIf { it.isString }?.content
            createdAt = strOrNull(o?.field("createdAt")) ?: Util.nowIso()
        }
    }

    private fun normSyncUser(raw: JsonElement?): SyncUser? {
        val o = obj(raw) ?: return null
        val sub = slice(strOr(o.field("sub"), ""), 64)
        if (sub.isEmpty()) return null
        return SyncUser().apply {
            this.sub = sub
            email = slice(strOr(o.field("email"), ""), 120)
            name = slice(strOr(o.field("name"), ""), 80)
            picture = slice(strOr(o.field("picture"), ""), 400)
        }
    }

    private fun normCurrent(raw: JsonElement?): CurrentPokemon? {
        val o = obj(raw) ?: return null
        val xpRaw = scalarText(o.field("xp"))?.toDoubleOrNull()
        val safeXp = if (xpRaw != null && !xpRaw.isNaN() && !xpRaw.isInfinite()) Util.clamp(xpRaw, 0.0, 1000.0) else 0.0
        val stage = strOrNull(o.field("stage"))
            ?.takeIf { it in listOf(CurrentPokemon.STAGE_EGG, CurrentPokemon.STAGE_HATCHED, CurrentPokemon.STAGE_EVOLVED1, CurrentPokemon.STAGE_EVOLVED2) }
            ?: CurrentPokemon.STAGE_EGG
        val chainIds = arr(o.field("chainIds"))?.mapNotNull { el ->
            val d = numOr(el, Double.NaN)
            if (d.isNaN() || d <= 0) null else Math.round(d).toInt().takeIf { it > 0 }
        }?.toMutableList() ?: mutableListOf()
        val names = arr(o.field("names"))?.map { slice(scalarText(it) ?: "", 40) }?.toMutableList() ?: mutableListOf()
        val speciesRaw = scalarText(o.field("speciesId"))?.toDoubleOrNull()
        val speciesId = if (speciesRaw != null && !speciesRaw.isNaN() && speciesRaw > 0) Math.round(speciesRaw).toInt() else null
        val dexStages = arr(o.field("dexStages"))?.mapNotNull { el ->
            val d = numOr(el, Double.NaN)
            if (d.isNaN()) null else Math.round(d).toInt().takeIf { it in 0..3 }
        }?.distinct()?.toMutableList() ?: mutableListOf()
        val eggTier = strOrNull(o.field("eggTier"))?.takeIf { SaveState.EGG_TIERS.contains(it) }
        return CurrentPokemon().apply {
            id = strOrNull(o.field("id")) ?: Util.uid("pk")
            this.stage = stage
            this.speciesId = speciesId
            dexNo = if (numOr(o.field("dexNo"), 0.0) != 0.0) Math.round(numOr(o.field("dexNo"), 0.0)).toInt() else (speciesId ?: 0)
            name = slice(strOr(o.field("name"), "알"), 40)
            this.chainIds = chainIds
            this.names = names
            isShiny = truthy(o.field("isShiny"))
            nature = slice(strOr(o.field("nature"), "명랑"), 20)
            xp = safeXp
            nextThreshold = 100
            hatchedAt = strOrNull(o.field("hatchedAt"))?.takeIf { Util.isDateKey(it) }
            placedAt = strOrNull(o.field("placedAt")) ?: Util.nowIso()
            xpBase = if (scalarText(o.field("xpBase"))?.toDoubleOrNull() != null) numOr(o.field("xpBase"), 0.0) else safeXp
            xpBaseDate = strOrNull(o.field("xpBaseDate"))?.takeIf { Util.isDateKey(it) }
            xpBaseDayValue = numOr(o.field("xpBaseDayValue"), 0.0)
            pending = if (o.field("pending") == null) speciesId == null else truthy(o.field("pending"))
            this.eggTier = eggTier
            this.dexStages = dexStages
        }
    }

    /**
     * 활동 기록 정규화 — 웹 `history.normalizeHistory` 와 같은 규칙.
     * 모르는 kind·날짜를 알 수 없는 항목은 버리고, 모자란 필드는 기본값으로 채운 뒤 최신순으로 정렬한다.
     */
    fun normHistory(raw: JsonElement?): MutableList<HistoryEntry> {
        val arr = arr(raw) ?: return mutableListOf()
        val out = mutableListOf<HistoryEntry>()
        for (el in arr) {
            val o = obj(el) ?: continue
            val speciesId = scalarText(o.field("speciesId"))?.toDoubleOrNull()
                ?.takeIf { !it.isNaN() && it > 0 }?.let { Math.round(it).toInt() }
            val kind = strOrNull(o.field("kind"))?.takeIf { HistoryEntry.KINDS.contains(it) }
                ?: if (speciesId != null) HistoryEntry.KIND_POKEMON else null
                ?: continue
            val at = strOrNull(o.field("at")) ?: ""
            val dateRaw = strOrNull(o.field("date"))
            val date = when {
                Util.isDateKey(dateRaw) -> dateRaw!!
                at.length >= 10 && Util.isDateKey(at.substring(0, 10)) -> at.substring(0, 10)
                else -> null
            } ?: continue
            out.add(HistoryEntry().apply {
                id = strOrNull(o.field("id"))?.let { slice(it, 48) } ?: Util.uid("hi")
                this.at = at.ifEmpty { "${date}T00:00:00.000Z" }
                this.date = date
                time = strOrNull(o.field("time"))?.takeIf { Util.isTimeString(it) } ?: "00:00"
                this.kind = kind
                name = slice(
                    strOrNull(o.field("name"))?.trim()?.takeIf { it.isNotEmpty() }
                        ?: when (kind) {
                            HistoryEntry.KIND_POKEMON -> "포켓몬"
                            HistoryEntry.KIND_COIN_XP -> "코인·XP"
                            else -> "아이템"
                        },
                    40,
                )
                emoji = slice(strOrNull(o.field("emoji")) ?: "", 8)
                    .ifEmpty {
                        when (kind) {
                            HistoryEntry.KIND_POKEMON -> "🐣"
                            HistoryEntry.KIND_COIN_XP -> "🪙"
                            else -> "🎁"
                        }
                    }
                qty = Util.clamp(if (o.field("qty") == null) 1 else Math.round(numOr(o.field("qty"), 1.0)).toInt(), 1, 99)
                coins = Math.round(numOr(o.field("coins"), 0.0)).toInt()
                xp = Util.round1(numOr(o.field("xp"), 0.0))
                itemId = strOrNull(o.field("itemId"))?.let { slice(it, 20) }
                this.speciesId = speciesId
                stage = Util.clamp(Math.round(numOr(o.field("stage"), 0.0)).toInt(), 0, 3)
                isNew = truthy(o.field("isNew"))
                isShiny = truthy(o.field("isShiny"))
                source = strOrNull(o.field("source"))?.let { slice(it, 16) }
                note = slice(strOrNull(o.field("note")) ?: "", 80)
                pending = truthy(o.field("pending"))
                pokemonId = strOrNull(o.field("pokemonId"))?.let { slice(it, 48) }
            })
        }
        /* 화면은 최신이 위 — at 이 큰 것부터 */
        out.sortWith(compareByDescending { it.at })
        /* 안전 상한 — 실제 정리는 History.prune 이 보관 규칙대로 한다 */
        return out.take(HISTORY_HARD_CAP).toMutableList()
    }

    private fun normDexEntry(raw: JsonElement?): DexEntry? {
        val o = obj(raw) ?: return null
        val sid = numOr(o.field("speciesId"), 0.0)
        if (sid.isNaN() || sid <= 0) return null
        val speciesId = Math.round(sid).toInt()
        val isShiny = truthy(o.field("isShiny"))
        return DexEntry().apply {
            key = strOr(o.field("key"), "$speciesId${if (isShiny) "-s" else ""}")
            id = strOrNull(o.field("id")) ?: Util.uid("dx")
            this.speciesId = speciesId
            dexNo = if (numOr(o.field("dexNo"), 0.0) != 0.0) Math.round(numOr(o.field("dexNo"), 0.0)).toInt() else speciesId
            name = slice(strOr(o.field("name"), ""), 40)
            finalId = if (numOr(o.field("finalId"), 0.0) != 0.0) Math.round(numOr(o.field("finalId"), 0.0)).toInt() else speciesId
            this.isShiny = isShiny
            nature = slice(strOr(o.field("nature"), ""), 20)
            generation = intOr(o.field("generation"), 0)
            hatchedAt = strOrNull(o.field("hatchedAt"))?.takeIf { Util.isDateKey(it) }
            graduatedAt = strOrNull(o.field("graduatedAt"))?.takeIf { Util.isDateKey(it) }
            lastGraduatedAt = strOrNull(o.field("lastGraduatedAt"))?.takeIf { Util.isDateKey(it) }
            chainIds = arr(o.field("chainIds"))?.mapNotNull { el ->
                val d = numOr(el, 0.0)
                if (d == 0.0) null else Math.round(d).toInt()
            }?.toMutableList() ?: mutableListOf()
            names = arr(o.field("names"))?.map { scalarText(it) ?: "" }?.toMutableList() ?: mutableListOf()
            count = maxOf(1, intOr(o.field("count"), 1))
            stage = maxOf(1, minOf(3, Math.round(numOr(o.field("stage"), 0.0)).toInt())).let { if (it < 1) 1 else it }
            stageCount = maxOf(1, minOf(3, Math.round(numOr(o.field("stageCount"), 0.0)).toInt()))
            firstSeenAt = strOrNull(o.field("firstSeenAt"))?.takeIf { Util.isDateKey(it) }
            lastSeenAt = strOrNull(o.field("lastSeenAt"))?.takeIf { Util.isDateKey(it) }
            source = strOrNull(o.field("source"))?.let { slice(it, 16) }?.takeIf { it.isNotEmpty() }
        }
    }

    fun normalizeState(raw: JsonElement?, today: String = Util.dateKey()): SaveState {
        val root = obj(raw) ?: return createDefaultState(today = today)
        val base = createDefaultState(today = today)

        val s = obj(root.field("settings")) ?: JsonObject(emptyMap())
        val goal = scalarText(s.field("dailyGoalCount"))?.toDoubleOrNull()
        base.settings.dailyGoalCount = if (goal != null && !goal.isNaN()) Util.clamp(Math.round(goal).toInt(), 0, 30) else 0
        base.settings.growthMode = strOrNull(s.field("growthMode"))?.takeIf { SaveState.GROWTH_MODES.contains(it) } ?: "evolve"
        base.settings.soundEnabled = s.field("soundEnabled")?.let { truthy(it) } ?: true
        base.settings.dexMilestoneUnit = clampDexUnit(s.field("dexMilestoneUnit"))
        base.settings.dexMilestoneCoins = clampDexCoins(s.field("dexMilestoneCoins"))
        /* ⚔️ 배틀 설정 — 없던 v1 세이브에는 기본값(켜짐 · 목표 달성 시 · 2장 · 40🪙 · 연습 OFF) */
        base.settings.battle = makeBattleSettings(s.field("battle"))

        arr(root.field("routines"))?.let { routines ->
            base.routines = routines
                .mapNotNull { obj(it) }
                .filter { strOr(it.field("title"), "").trim().isNotEmpty() }
                .map { makeRoutine(it) }
                .toMutableList()
        }

        base.dailyLogs = LinkedHashMap()
        obj(root.field("dailyLogs"))?.let { logs ->
            for ((key, value) in logs) {
                if (!Util.isDateKey(key)) continue
                base.dailyLogs[key] = normLog(key, value)
            }
        }

        base.coins = maxOf(0, minOf(99999999, Math.round(numOr(root.field("coins"), 0.0)).toInt()))
        base.bag = makeBag(obj(root.field("bag")))
        base.shinyCharm = truthy(root.field("shinyCharm"))
        /* 이로치 천장 — 없던 세이브는 0, 음수·소수는 정리한다(웹 Math.max(0, Math.floor(Number(raw.shinyPity) || 0)) 와 같음) */
        base.shinyPity = maxOf(0, Math.floor(numOr(root.field("shinyPity"), 0.0)).toInt())
        /* 활동 기록 — 필드가 없던 예전 세이브는 빈 목록 */
        base.history = normHistory(root.field("history"))

        val pk = obj(root.field("pokemon")) ?: JsonObject(emptyMap())
        base.pokemon.current = normCurrent(pk.field("current"))
        base.pokemon.pokedex = arr(pk.field("pokedex"))?.mapNotNull { normDexEntry(it) }?.toMutableList() ?: mutableListOf()
        val counter = numOr(pk.field("counter"), 0.0)
        base.pokemon.counter = if (counter != 0.0) Math.round(counter).toInt() else base.pokemon.pokedex.size

        /* 도감 마일스톤 — 필드가 없던 기존 세이브는 지금 도감 수 이하 마일스톤을 이미 달성한 것으로
           기준만 잡아 두어(소급 지급 없음) 앞으로 새 단위를 넘을 때부터 코인을 준다. */
        val dm = obj(root.field("dexMilestone"))
        val dmReached = dm?.field("reached")?.let { numOr(it, Double.NaN) }
        if (dmReached != null && !dmReached.isNaN() && dmReached >= 0) {
            base.dexMilestone.reached = Math.round(dmReached).toInt()
        } else {
            val u = base.settings.dexMilestoneUnit
            base.dexMilestone.reached = (base.pokemon.pokedex.size / u) * u
        }

        base.pokemon.current?.let { cur ->
            if (!Util.isDateKey(cur.xpBaseDate)) {
                // 다른 기기에서 가져온 세이브: 오늘부터 이어서 키운다
                cur.xpBaseDate = today
                cur.xpBaseDayValue = 0.0
            }
        }

        val sec = obj(root.field("security")) ?: JsonObject(emptyMap())
        val pin = strOr(sec.field("pin"), "")
        if (SaveState.PIN_PATTERN.matches(pin)) {
            base.security.pin = pin
            base.security.pinChanged = truthy(sec.field("pinChanged")) || pin != SaveState.DEFAULT_PIN
        }
        strOrNull(sec.field("updatedAt"))?.let { base.security.updatedAt = it }

        val sy = obj(root.field("sync")) ?: JsonObject(emptyMap())
        base.sync.enabled = truthy(sy.field("enabled"))
        base.sync.autoSync = sy.field("autoSync")?.let { truthy(it) } ?: true
        base.sync.clientId = slice(strOr(sy.field("clientId"), "").trim(), 200)
        base.sync.lastSyncAt = strOrNull(sy.field("lastSyncAt"))
        base.sync.driveFileId = strOrNull(sy.field("driveFileId"))?.let { slice(it, 200) }
        base.sync.driveModifiedTime = strOrNull(sy.field("driveModifiedTime"))
        base.sync.user = normSyncUser(sy.field("user"))

        strOrNull(root.field("createdAt"))?.let { base.createdAt = it }
        base.meta.activeDate = strOrNull(obj(root.field("meta"))?.field("activeDate"))?.takeIf { Util.isDateKey(it) } ?: today
        strOrNull(obj(root.field("meta"))?.field("lastOpenedAt"))?.let { base.meta.lastOpenedAt = it }
        /* ⚔️ 배틀(v2) — 없던 v1 세이브에는 기본 블록을 채우고, 도감 key 기준으로 파티를 정리한다 */
        base.battle = makeBattleState(root.field("battle"), base.meta.activeDate, base.pokemon.pokedex.map { it.key }.toSet())
        return base
    }

    /* ── 내보내기 ───────────────────────────────────── */

    fun buildExport(state: SaveState, exportedAt: String = Util.nowIso()): JsonObject = buildJsonObject {
        put("version", SaveState.SCHEMA_VERSION)
        put("exportedAt", exportedAt)
        put("settings", buildJsonObject {
            put("dailyGoalCount", state.settings.dailyGoalCount)
            put("growthMode", state.settings.growthMode)
            put("soundEnabled", state.settings.soundEnabled)
            put("dexMilestoneUnit", state.settings.dexMilestoneUnit)
            put("dexMilestoneCoins", state.settings.dexMilestoneCoins)
            put("battle", battleSettingsJson(state.settings.battle))
        })
        put("routines", buildJsonArray {
            for (r in state.routines) add(routineJson(r))
        })
        put("dailyLogs", buildJsonObject {
            for ((key, log) in state.dailyLogs) put(key, logJson(log))
        })
        put("pokemon", buildJsonObject {
            put("current", state.pokemon.current?.let { currentJson(it) } ?: JsonNull)
            put("pokedex", buildJsonArray {
                for (e in state.pokemon.pokedex) add(dexJson(e))
            })
        })
        put("coins", maxOf(0, state.coins))
        put("bag", bagJson(state.bag))
        put("shinyCharm", state.shinyCharm)
        put("shinyPity", maxOf(0, state.shinyPity))
        put("dexMilestone", buildJsonObject { put("reached", maxOf(0, state.dexMilestone.reached)) })
        put("history", buildJsonArray { for (h in state.history) add(historyJson(h)) })
        put("battle", battleJson(BattleSchema.normalizeBattleState(state.battle, state.meta.activeDate, state.pokemon.pokedex.map { it.key }.toSet())))
        put("meta", buildJsonObject { put("activeDate", state.meta.activeDate) })
    }

    private fun battleSettingsJson(b: BattleSettings): JsonObject = buildJsonObject {
        val s = BattleSchema.makeSettings(b)
        put("enabled", s.enabled)
        put("ticketMode", s.ticketMode)
        put("maxTickets", s.maxTickets)
        put("dailyCoinCap", s.dailyCoinCap)
        put("practice", s.practice)
    }

    private fun battleRecentJson(r: BattleRecent): JsonObject = buildJsonObject {
        put("at", r.at)
        put("date", str(r.date))
        put("time", r.time)
        put("tier", r.tier)
        put("result", r.result)
        put("turns", r.turns)
        put("coins", r.coins)
        put("party", buildJsonArray { for (k in r.party) add(JsonPrimitive(k)) })
        put("survivors", r.survivors)
        put("opponent", r.opponent)
        put("opponentParty", buildJsonArray { for (id in r.opponentParty) add(JsonPrimitive(id)) })
        put("badge", str(r.badge))
    }

    private fun battleJson(b: BattleState): JsonObject = buildJsonObject {
        put("date", b.date)
        put("usedToday", b.usedToday)
        put("coinsToday", b.coinsToday)
        put("winsToday", b.winsToday)
        put("lossesToday", b.lossesToday)
        put("badges", buildJsonArray { for (x in b.badges) add(JsonPrimitive(x)) })
        put("trophy", b.trophy)
        put("party", buildJsonArray { for (k in b.party) add(JsonPrimitive(k)) })
        put("moveCache", buildJsonObject {
            for ((sid, list) in b.moveCache) put(sid, buildJsonArray { for (m in list) add(JsonPrimitive(m)) })
        })
        put("recent", buildJsonArray { for (r in b.recent) add(battleRecentJson(r)) })
    }

    /** 기기에 저장하는 형태 — 웹앱 localStorage 와 같이 security·sync 까지 담는다. */
    fun storageJson(state: SaveState): JsonObject = buildJsonObject {
        for ((k, v) in buildExport(state)) put(k, v)
        put("security", buildJsonObject {
            put("pin", state.security.pin)
            put("pinChanged", state.security.pinChanged)
            put("updatedAt", state.security.updatedAt)
        })
        put("sync", buildJsonObject {
            put("enabled", state.sync.enabled)
            put("autoSync", state.sync.autoSync)
            put("clientId", state.sync.clientId)
            put("user", state.sync.user?.let { u ->
                buildJsonObject {
                    put("sub", u.sub)
                    put("email", u.email)
                    put("name", u.name)
                    put("picture", u.picture)
                }
            } ?: JsonNull)
            put("lastSyncAt", str(state.sync.lastSyncAt))
            put("driveFileId", str(state.sync.driveFileId))
            put("driveModifiedTime", str(state.sync.driveModifiedTime))
        })
        put("meta", buildJsonObject {
            put("activeDate", state.meta.activeDate)
            put("lastOpenedAt", state.meta.lastOpenedAt)
            put("savedAt", state.meta.savedAt)
        })
    }

    fun exportText(state: SaveState): String = pretty.encodeToString(JsonObject.serializer(), buildExport(state))
    fun storageText(state: SaveState): String = compact.encodeToString(JsonObject.serializer(), storageJson(state))

    fun parse(text: String): JsonElement? = try {
        Json.parseToJsonElement(text)
    } catch (e: Exception) {
        null
    }

    private fun routineJson(r: Routine): JsonObject = buildJsonObject {
        put("id", r.id)
        put("title", r.title)
        put("emoji", r.emoji)
        put("deadline", str(r.deadline))
        put("days", buildJsonArray { for (d in r.days) add(JsonPrimitive(d)) })
        put("active", r.active)
        put("doubleXp", r.doubleXp)
        put("createdAt", r.createdAt)
    }

    private fun itemJson(it: LogItem): JsonObject = buildJsonObject {
        put("id", it.id)
        put("routineId", str(it.routineId))
        put("title", it.title)
        put("emoji", it.emoji)
        put("deadline", str(it.deadline))
        put("isAdHoc", it.isAdHoc)
        put("carryOver", it.carryOver)
        put("doubleXp", it.doubleXp)
        put("status", it.status)
        put("completedAt", str(it.completedAt))
        put("xpEarned", jsonPrim(Util.jsonNum(it.xpEarned)))
        put("xpMax", jsonPrim(Util.jsonNum(it.xpMax)))
        put("retro", it.retro)
    }

    private fun logJson(log: DailyLog): JsonObject = buildJsonObject {
        put("date", log.date)
        put("items", buildJsonArray { for (i in log.items) add(itemJson(i)) })
        put("goal", log.goal)
        put("goalAchieved", log.goalAchieved)
        put("confirmed", log.confirmed)
        put("xpGranted", jsonPrim(Util.jsonNum(log.xpGranted)))
        put("coinsGranted", log.coinsGranted)
        put("goalBonusGranted", log.goalBonusGranted)
        put("editedAt", str(log.editedAt))
        put("createdAt", log.createdAt)
    }

    private fun currentJson(p: CurrentPokemon): JsonObject = buildJsonObject {
        put("id", p.id)
        put("stage", p.stage)
        put("speciesId", p.speciesId?.let { JsonPrimitive(it) } ?: JsonNull)
        put("dexNo", p.dexNo)
        put("name", p.name)
        put("chainIds", buildJsonArray { for (id in p.chainIds) add(JsonPrimitive(id)) })
        put("names", buildJsonArray { for (n in p.names) add(JsonPrimitive(n)) })
        put("isShiny", p.isShiny)
        put("nature", p.nature)
        put("xp", jsonPrim(Util.jsonNum(p.xp)))
        put("nextThreshold", p.nextThreshold)
        put("hatchedAt", str(p.hatchedAt))
        put("placedAt", p.placedAt)
        put("xpBase", jsonPrim(Util.jsonNum(p.xpBase)))
        put("xpBaseDate", str(p.xpBaseDate))
        put("xpBaseDayValue", jsonPrim(Util.jsonNum(p.xpBaseDayValue)))
        put("pending", p.pending)
        put("eggTier", str(p.eggTier))
        put("dexStages", buildJsonArray { for (s in p.dexStages) add(JsonPrimitive(s)) })
    }

    private fun dexJson(e: DexEntry): JsonObject = buildJsonObject {
        put("key", e.key)
        put("id", e.id)
        put("speciesId", e.speciesId)
        put("dexNo", e.dexNo)
        put("name", e.name)
        put("finalId", e.finalId)
        put("isShiny", e.isShiny)
        put("nature", e.nature)
        put("generation", e.generation)
        put("hatchedAt", str(e.hatchedAt))
        put("graduatedAt", str(e.graduatedAt))
        put("lastGraduatedAt", str(e.lastGraduatedAt))
        put("chainIds", buildJsonArray { for (id in e.chainIds) add(JsonPrimitive(id)) })
        put("names", buildJsonArray { for (n in e.names) add(JsonPrimitive(n)) })
        put("count", e.count)
        put("stage", e.stage)
        put("stageCount", e.stageCount)
        put("firstSeenAt", str(e.firstSeenAt))
        put("lastSeenAt", str(e.lastSeenAt))
        put("source", str(e.source))
    }

    private fun bagJson(b: Bag): JsonObject = buildJsonObject {
        for (k in SaveState.BAG_KEYS) put(k, maxOf(0, b.get(k)))
    }

    private fun historyJson(h: HistoryEntry): JsonObject = buildJsonObject {
        put("id", h.id)
        put("at", h.at)
        put("date", h.date)
        put("time", h.time)
        put("kind", h.kind)
        put("name", h.name)
        put("emoji", h.emoji)
        put("qty", h.qty)
        put("coins", h.coins)
        put("xp", jsonPrim(Util.jsonNum(h.xp)))
        put("itemId", str(h.itemId))
        put("speciesId", h.speciesId?.let { JsonPrimitive(it) } ?: JsonNull)
        put("stage", h.stage)
        put("isNew", h.isNew)
        put("isShiny", h.isShiny)
        put("source", str(h.source))
        put("note", h.note)
        put("pending", h.pending)
        put("pokemonId", str(h.pokemonId))
    }

    /* ── 불러오기 검증(웹 validateSave 와 같은 규칙) ──────── */

    data class Summary(
        val version: Int,
        val routines: Int,
        val days: Int,
        val items: Int,
        val pokemon: Int,
        val hasCurrent: Boolean,
        val coins: Int,
        val bagItems: Int,
        val shinyCharm: Boolean,
        val battleParty: Int,
        val battleBadges: Int,
        val activeDate: String,
        val dateRange: String,
    )

    data class Validation(val ok: Boolean, val errors: List<String>, val summary: Summary?, val normalized: SaveState?)

    fun validateSave(raw: JsonElement?): Validation {
        val root = obj(raw)
            ?: return Validation(false, listOf("JSON 최상위가 객체가 아닙니다."), null, null)
        val errors = mutableListOf<String>()
        val versionRaw = scalarText(root.field("version"))?.toDoubleOrNull()
        if (versionRaw == null || versionRaw.isNaN()) errors.add("version 값이 없습니다.")
        else if (versionRaw > SaveState.SCHEMA_VERSION) errors.add("지원하지 않는 버전입니다 (v${versionRaw.toInt()}).")
        if (root.field("routines") != null && root.field("routines") !is JsonNull && arr(root.field("routines")) == null) {
            errors.add("routines 가 배열이 아닙니다.")
        }
        val logs = root.field("dailyLogs")
        if (logs != null && logs !is JsonNull && obj(logs) == null) errors.add("dailyLogs 가 객체가 아닙니다.")
        val pk = root.field("pokemon")
        if (pk != null && pk !is JsonNull && obj(pk) == null) errors.add("pokemon 이 객체가 아닙니다.")
        val looksLikeOurs = truthy(root.field("settings")) || truthy(root.field("routines")) ||
            truthy(root.field("dailyLogs")) || truthy(root.field("pokemon"))
        if (!looksLikeOurs) errors.add("포켓루틴 세이브 형식이 아닙니다.")
        if (errors.isNotEmpty()) return Validation(false, errors, null, null)

        val normalized = normalizeState(root)
        val days = normalized.dailyLogs.size
        val items = normalized.dailyLogs.values.sumOf { it.items.size }
        val keys = normalized.dailyLogs.keys.sorted()
        val summary = Summary(
            version = normalized.version,
            routines = normalized.routines.size,
            days = days,
            items = items,
            pokemon = normalized.pokemon.pokedex.size,
            hasCurrent = normalized.pokemon.current != null,
            coins = normalized.coins,
            bagItems = normalized.bag.total(),
            shinyCharm = normalized.shinyCharm,
            battleParty = normalized.battle.party.size,
            battleBadges = normalized.battle.badges.size,
            activeDate = normalized.meta.activeDate,
            dateRange = if (days > 0) "${keys.first()} ~ ${keys.last()}" else "—",
        )
        return Validation(true, emptyList(), summary, normalized)
    }
}
