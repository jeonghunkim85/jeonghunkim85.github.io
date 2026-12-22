package io.github.jeonghunkim85.pokeroutine.net

import android.content.Context
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Battle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/**
 * PokéAPI 런타임 로딩 + 디스크 캐시 — poke-routine/js/api.js 를 옮긴 것.
 * 종 정보·진화 체인만 받아 filesDir/pokeapi/cache.json 에 쌓고, 알 종 뽑기·진화 라인 확정에 쓴다.
 * 스프라이트는 URL 만 만들어 Coil 이 직접 받아 캐시한다.
 */
object PokeApi {
    const val API = "https://pokeapi.co/api/v2"
    private const val SPRITE = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon"
    const val MAX_DEX = 649
    /** 디스크 캐시에 남기는 배틀 종 정보(v2) 최대 개수 — 웹 api.js LIMITS.pokemon 과 같다 */
    const val POKEMON_CACHE_MAX = 200

    val TYPE_KO = mapOf(
        "normal" to "노말", "fire" to "불꽃", "water" to "물", "grass" to "풀", "electric" to "전기",
        "ice" to "얼음", "fighting" to "격투", "poison" to "독", "ground" to "땅", "flying" to "비행",
        "psychic" to "에스퍼", "bug" to "벌레", "rock" to "바위", "ghost" to "고스트", "dragon" to "드래곤",
        "dark" to "악", "steel" to "강철", "fairy" to "페어리",
    )

    data class Species(
        val id: Int,
        val ko: String,
        val en: String,
        val cap: Int,
        val chainId: Int,
        val from: Int?,
        val gen: Int,
        val isLegendary: Boolean,
        val isMythical: Boolean,
        val captureRate: Int,
        val color: String,
    ) {
        /** 예전 코드 호환 — 전설·환상 어느 쪽이든 ‘희귀하게 뽑히는 종’으로 본다 */
        val legendary: Boolean get() = isLegendary || isMythical
        val rarity: Rarity get() = Rarity.of(this)
    }

    /**
     * 포켓몬 등급 — 웹앱 `js/api.js` 의 getSpeciesRarity 와 같은 기준.
     * PokéAPI pokemon-species 의 is_mythical · is_legendary · capture_rate 만 쓴다.
     *   ① is_mythical → 환상  ② is_legendary → 전설  ③ capture_rate ≤ 45 → 희귀
     *   ④ capture_rate ≤ 120 → 고급  ⑤ 그 외 → 일반
     */
    enum class Rarity(val key: String, val label: String) {
        COMMON("common", "일반"),
        UNCOMMON("uncommon", "고급"),
        RARE("rare", "희귀"),
        LEGENDARY("legendary", "전설"),
        MYTHICAL("mythical", "환상"),
        ;

        companion object {
            fun of(species: Species?): Rarity {
                if (species == null) return COMMON
                return when {
                    species.isMythical -> MYTHICAL
                    species.isLegendary -> LEGENDARY
                    species.captureRate <= 45 -> RARE
                    species.captureRate <= 120 -> UNCOMMON
                    else -> COMMON
                }
            }
        }
    }

    /** 예전(v2.0.1 이전) 디스크 캐시처럼 등급 필드가 없는 레코드는 캐시 미스로 보고 다시 조회한다. */
    internal fun isRarityComplete(o: JsonObject): Boolean =
        o.containsKey("isLegendary") && o.containsKey("isMythical") && o.containsKey("captureRate")

    data class ChainNode(val id: Int, val en: String, val lvl: Int?, val trig: String, val to: List<ChainNode>)

    data class ChainRec(val id: Int, val base: ChainNode)

    data class Line(val baseId: Int, val chainIds: List<Int>, val names: List<String>, val isShiny: Boolean) {
        fun toGameLine() = io.github.jeonghunkim85.pokeroutine.game.Game.Line(baseId, chainIds, names, isShiny)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    /** 종 캐시 — JVM 단위 테스트에서 직접 심을 수 있게 internal 로 둔다. */
    internal val speciesCache = HashMap<Int, Species>()
    /** 진화 체인 캐시 — JVM 단위 테스트(resolveLine 확정 확률 등)에서 직접 심을 수 있게 internal 로 둔다. */
    internal val chainCache = HashMap<Int, ChainRec>()
    private val infoCache = HashMap<Int, PokemonInfo>()
    private var loaded = false
    private var cacheFile: File? = null

    data class PokemonInfo(
        val id: Int,
        val types: List<String>,
        val stats: List<Pair<String, Int>>,
        val height: Int,
        val weight: Int,
        /* v2(배틀) — 대표 기술 4개(moves4)·기준 버전 그룹·후보 풀. v1 레코드는 빈 값이다. */
        val moves4: List<String> = emptyList(),
        val vg: String? = null,
        val pool: List<String> = emptyList(),
        val v: Int = 1,
    )

    /** 배틀에 쓸 수 있는 v2 종 정보인가 — 웹 api.js 의 `hit.v >= 2 && moves4.length === 4` 와 같다 */
    fun isBattleInfo(info: PokemonInfo?): Boolean = info != null && info.v >= 2 && info.moves4.size == 4

    fun init(context: Context) {
        if (loaded) return
        cacheFile = File(context.applicationContext.filesDir, "pokeapi/cache.json")
        loaded = true
        try {
            val f = cacheFile ?: return
            if (!f.exists()) return
            val root = json.parseToJsonElement(f.readText()).jsonObject
            root["species"]?.jsonObject?.forEach { (k, v) ->
                runCatching {
                    val o = v.jsonObject
                    /* 등급 필드가 빠진 예전 캐시는 넣지 않는다 → species() 가 PokéAPI 에서 다시 받아 채운다 */
                    if (!isRarityComplete(o)) return@runCatching
                    speciesCache[k.toInt()] = Species(
                        id = k.toInt(),
                        ko = o["ko"]!!.jsonPrimitive.content,
                        en = o["en"]?.jsonPrimitive?.content ?: "",
                        cap = o["cap"]?.jsonPrimitive?.content?.toIntOrNull() ?: 120,
                        chainId = o["chainId"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        from = o["from"]?.jsonPrimitive?.content?.toIntOrNull(),
                        gen = o["gen"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                        isLegendary = o["isLegendary"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true,
                        isMythical = o["isMythical"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true,
                        captureRate = o["captureRate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 255,
                        color = o["color"]?.jsonPrimitive?.content ?: "",
                    )
                }
            }
            root["chains"]?.jsonObject?.forEach { (k, v) ->
                runCatching {
                    chainCache[k.toInt()] = ChainRec(k.toInt(), nodeFromJson(v.jsonObject))
                }
            }
            /* 배틀 종 정보(v2) — moves4·types·stats 를 동기화 없이 다시 쓸 수 있게 함께 캐시한다 */
            root["pokemon"]?.jsonObject?.forEach { (k, v) ->
                runCatching {
                    val o = v.jsonObject
                    val info = pokemonInfoFromJson(k.toInt(), o) ?: return@runCatching
                    infoCache[k.toInt()] = info
                }
            }
        } catch (e: Exception) {
            // 캐시는 없어도 동작한다
        }
    }

    private fun nodeFromJson(o: JsonObject): ChainNode = ChainNode(
        id = o["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
        en = o["en"]?.jsonPrimitive?.content ?: "",
        lvl = o["lvl"]?.jsonPrimitive?.content?.toIntOrNull(),
        trig = o["trig"]?.jsonPrimitive?.content ?: "",
        to = (o["to"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { c -> nodeFromJson(c) } } ?: emptyList(),
    )

    private fun nodeToJson(n: ChainNode): JsonObject = buildJsonObject {
        put("id", n.id)
        put("en", n.en)
        put("lvl", n.lvl)
        put("trig", n.trig)
        put("to", kotlinx.serialization.json.buildJsonArray { n.to.forEach { add(nodeToJson(it)) } })
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    /**
     * 캐시 파일 쓰기. JSON 문자열은 부르는 쪽(메인)에서 만들어 두고 파일 쓰기만 백그라운드로 미룬다.
     * (캐시 맵은 메인 스레드에서만 고치므로 스냅숏을 만들 때 경합이 없다.)
     */
    private fun persist() {
        val f = cacheFile ?: return
        val text = runCatching { cacheJson() }.getOrNull() ?: return
        writer.execute {
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(text)
            }
        }
    }

    private fun cacheJson(): String = buildJsonObject {
        put("species", buildJsonObject {
            for ((k, s) in speciesCache) put(k.toString(), buildJsonObject {
                put("ko", s.ko)
                put("en", s.en)
                put("cap", s.cap)
                put("chainId", s.chainId)
                put("from", s.from)
                put("gen", s.gen)
                put("legendary", s.legendary.toString())
                put("isLegendary", s.isLegendary.toString())
                put("isMythical", s.isMythical.toString())
                put("captureRate", s.captureRate)
                put("color", s.color)
            })
        })
        put("chains", buildJsonObject {
            for ((k, c) in chainCache) put(k.toString(), nodeToJson(c.base))
        })
        put("pokemon", buildJsonObject {
            var n = 0
            for ((k, info) in infoCache) {
                if (n >= POKEMON_CACHE_MAX) break
                if (info.v < 2 || info.moves4.size != 4) continue
                put(k.toString(), buildJsonObject {
                    put("id", info.id)
                    put("types", kotlinx.serialization.json.buildJsonArray { info.types.forEach { add(JsonPrimitive(it)) } })
                    put("stats", kotlinx.serialization.json.buildJsonArray {
                        info.stats.forEach { (name, value) ->
                            add(kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(name)); add(JsonPrimitive(value)) })
                        }
                    })
                    put("moves4", kotlinx.serialization.json.buildJsonArray { info.moves4.forEach { add(JsonPrimitive(it)) } })
                    put("vg", info.vg)
                    put("v", info.v)
                })
                n += 1
            }
        })
    }.toString()

    private fun pokemonInfoFromJson(id: Int, o: JsonObject): PokemonInfo? {
        val types = (o["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        val stats = (o["stats"] as? JsonArray)?.mapNotNull { el ->
            val pair = el as? JsonArray ?: return@mapNotNull null
            val name = (pair.getOrNull(0) as? JsonPrimitive)?.content ?: return@mapNotNull null
            val v = (pair.getOrNull(1) as? JsonPrimitive)?.content?.toIntOrNull() ?: return@mapNotNull null
            name to v
        } ?: emptyList()
        val moves4 = (o["moves4"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        val v = (o["v"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
        if (v < 2 || moves4.size != 4) return null
        return PokemonInfo(
            id = (o["id"] as? JsonPrimitive)?.content?.toIntOrNull() ?: id,
            types = types,
            stats = stats,
            height = 0,
            weight = 0,
            moves4 = moves4,
            vg = (o["vg"] as? JsonPrimitive)?.takeIf { it.content != "null" }?.content,
            pool = emptyList(),
            v = v,
        )
    }

    private fun idOfUrl(url: String?): Int {
        if (url == null) return 0
        val m = Regex("(\\d+)/?$").find(url) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    private suspend fun getJson(url: String, tries: Int = 2): JsonObject? = withContext(Dispatchers.IO) {
        var last: Exception? = null
        repeat(tries) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "PokeRoutine/2.0 (Android)")
                }
                if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                return@withContext json.parseToJsonElement(conn.inputStream.bufferedReader().readText()).jsonObject
            } catch (e: Exception) {
                last = e
            } finally {
                conn?.disconnect()
            }
        }
        println("[포켓루틴] PokéAPI 요청 실패: $url (${last?.message})")
        null
    }

    suspend fun species(id: Int): Species? {
        if (id <= 0) return null
        mutex.withLock { speciesCache[id] }?.let { return it }
        val raw = getJson("$API/pokemon-species/$id") ?: return null
        val ko = (raw["names"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { (it["language"] as? JsonObject)?.get("name")?.jsonPrimitive?.content == "ko" }
            ?.get("name")?.jsonPrimitive?.content
        val rec = Species(
            id = raw["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: id,
            ko = ko ?: raw["name"]?.jsonPrimitive?.content ?: "포켓몬",
            en = raw["name"]?.jsonPrimitive?.content ?: "",
            cap = raw["capture_rate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 120,
            chainId = idOfUrl((raw["evolution_chain"] as? JsonObject)?.get("url")?.jsonPrimitive?.content),
            from = idOfUrl((raw["evolves_from_species"] as? JsonObject)?.get("url")?.jsonPrimitive?.content).takeIf { it > 0 },
            gen = idOfUrl((raw["generation"] as? JsonObject)?.get("url")?.jsonPrimitive?.content),
            isLegendary = raw["is_legendary"]?.jsonPrimitive?.content == "true",
            isMythical = raw["is_mythical"]?.jsonPrimitive?.content == "true",
            captureRate = raw["capture_rate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 255,
            color = (raw["color"] as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: "",
        )
        mutex.withLock { speciesCache[id] = rec }
        persist()
        return rec
    }

    suspend fun chain(chainId: Int): ChainRec? {
        if (chainId <= 0) return null
        mutex.withLock { chainCache[chainId] }?.let { return it }
        val raw = getJson("$API/evolution-chain/$chainId") ?: return null
        val chainObj = raw["chain"] as? JsonObject ?: return null
        fun norm(o: JsonObject): ChainNode {
            val details = (o["evolution_details"] as? JsonArray)?.firstOrNull() as? JsonObject
            val trigger = (details?.get("trigger") as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: ""
            val lvl = details?.get("min_level")?.jsonPrimitive?.content?.toIntOrNull()
            return ChainNode(
                id = idOfUrl((o["species"] as? JsonObject)?.get("url")?.jsonPrimitive?.content),
                en = (o["species"] as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: "",
                lvl = lvl,
                trig = trigger,
                to = ((o["evolves_to"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { (it as? JsonObject)?.let { c -> norm(c) } },
            )
        }
        val rec = ChainRec(chainId, norm(chainObj))
        mutex.withLock { chainCache[chainId] = rec }
        persist()
        return rec
    }

    private fun findNode(node: ChainNode?, id: Int): ChainNode? {
        if (node == null) return null
        if (node.id == id) return node
        for (c in node.to) {
            val hit = findNode(c, id)
            if (hit != null) return hit
        }
        return null
    }

    data class EggTierCap(val maxCap: Int)

    fun eggTierCap(tier: String?): Int = when (tier) {
        "great" -> 120
        "rare" -> 45
        else -> 255
    }

    /** 포획률 가중치 표(정보를 모르는 종은 120 으로 본다) — 웹앱 api.js 의 speciesWeights 와 같다. */
    internal fun speciesWeights(maxCap: Int, lookup: (Int) -> Species?): IntArray {
        val weights = IntArray(MAX_DEX + 1)
        for (id in 1..MAX_DEX) {
            val c = lookup(id)
            weights[id] = if (c != null) {
                val cap = if (c.cap > 0) c.cap else 120
                if (cap > maxCap) 0 else if (c.legendary) 4 else maxOf(4, minOf(255, cap))
            } else {
                if (maxCap >= 120) 110 else 0
            }
        }
        return weights
    }

    /** 가중치 표에서 하나를 뽑는다. allow(id) 가 false 인 종은 후보에서 뺀다. */
    internal fun pickWeighted(weights: IntArray, random: Random, allow: (Int) -> Boolean): Int {
        var total = 0L
        for (id in 1 until weights.size) if (allow(id) && weights[id] > 0) total += weights[id]
        if (total <= 0L) return 0
        var r = random.nextDouble() * total
        var last = 0
        for (id in 1 until weights.size) {
            val w = weights[id]
            if (w <= 0 || !allow(id)) continue
            last = id
            r -= w
            if (r <= 0.0) return id
        }
        return last
    }

    /**
     * 도감에 없는 종을 먼저 뽑고, 그런 종이 하나도 없으면(도감을 다 모았으면) 전체에서 뽑는다.
     * 웹앱 api.js 의 pickRandomSpeciesId 와 같은 규칙.
     */
    internal fun pickWeightedSpecies(weights: IntArray, ownedIds: Set<Int>?, random: Random = Random.Default): Int {
        val owned = ownedIds
        if (owned != null && owned.isNotEmpty()) {
            val fresh = pickWeighted(weights, random) { it !in owned }
            if (fresh > 0) return fresh
        }
        return pickWeighted(weights, random) { true }
    }

    /** 포획률 가중치로 무작위 종 선택 — ownedIds 를 주면 도감에 없는 종을 먼저 뽑는다. */
    fun pickRandomSpeciesId(maxCap: Int = 255, ownedIds: Set<Int>? = null, random: Random = Random.Default): Int {
        val weights = speciesWeights(maxCap) { speciesCache[it] }
        return pickWeightedSpecies(weights, ownedIds, random)
    }

    /**
     * 등급별 알에서 나올 종 — 일반 알 = 전체, 고급 알 = 포획률 120 이하, 희귀 알 = 45 이하.
     * ownedIds 를 주면 등급 조건을 만족하는 미보유 종을 먼저 뽑고, 다 모았을 때만 전체에서 뽑는다.
     */
    suspend fun pickEggSpeciesId(tier: String?, ownedIds: Set<Int>? = null, random: Random = Random.Default): Int {
        val maxCap = eggTierCap(tier)
        if (maxCap >= 255) return pickRandomSpeciesId(255, ownedIds, random)
        repeat(6) {
            val id = pickRandomSpeciesId(maxCap, ownedIds, random)
            if (id == 0) return@repeat
            val sp = species(id)
            if (sp != null) {
                if ((if (sp.cap > 0) sp.cap else 120) <= maxCap) return id
            } else if (maxCap >= 120) {
                return id
            }
        }
        /* 캐시에 조건에 맞는 종이 없으면 후보를 직접 조회해 찾는다 — 미보유 종을 먼저, 없으면 보유 종으로 */
        var ownedFallback = 0
        repeat(12) {
            val id = 1 + random.nextInt(MAX_DEX)
            val sp = species(id)
            if (sp != null && (if (sp.cap > 0) sp.cap else 120) <= maxCap) {
                if (ownedIds == null || ownedIds.isEmpty() || id !in ownedIds) return id
                if (ownedFallback == 0) ownedFallback = id
            }
        }
        if (ownedFallback > 0) return ownedFallback
        return pickRandomSpeciesId(random = random, ownedIds = ownedIds)
    }

    /** 이 분기(자기 자신 + 하위 진화형)에 도감에 없는 종이 하나라도 있는가 */
    internal fun hasUnownedInBranch(node: ChainNode, owned: Set<Int>): Boolean =
        node.id !in owned || node.to.any { hasUnownedInBranch(it, owned) }

    /**
     * 분기 진화에서 다음 단계를 고른다. 웹앱 api.js 의 pickEvolutionBranch 와 같은 규칙.
     * ① 직접 미보유 진화형, ② 그 단계는 이미 있어도 더 아래에 미보유 진화형이 있는 분기를
     * 우선 후보로 묶고, 분기 전체(하위 포함)를 다 모았을 때만 모든 선택지에서 무작위로 고른다.
     */
    internal fun pickEvolutionBranch(options: List<ChainNode>, ownedIds: Set<Int>?, random: Random = Random.Default): ChainNode? {
        if (options.isEmpty()) return null
        val owned = ownedIds
        val fresh = if (owned == null || owned.isEmpty()) emptyList() else options.filter { hasUnownedInBranch(it, owned) }
        val pool = if (fresh.isNotEmpty()) fresh else options
        return pool[random.nextInt(pool.size)]
    }

    /**
     * 한 진화 라인 확정 — 부화·진화에 쓸 종 id와 한글 이름 목록.
     * ownedIds(도감 보유 종) 를 주면 분기에서 아직 없는 진화형을 먼저 고른다.
     */
    suspend fun resolveLine(
        id: Int,
        shinyRate: Double = 1.0 / 32.0,
        ownedIds: Set<Int>? = null,
        random: Random = Random.Default,
    ): Line? {
        var sp = species(id) ?: return null
        var guard = 0
        while (sp.from != null && sp.from!! > 0 && guard < 6) {
            sp = species(sp.from!!) ?: break
            guard += 1
        }
        val ch = chain(sp.chainId) ?: return null
        var node = if (ch.base.id == sp.id) ch.base else (findNode(ch.base, sp.id) ?: ch.base)
        val path = mutableListOf(node)
        var g2 = 0
        while (node.to.isNotEmpty() && path.size < 3 && g2 < 5) {
            node = pickEvolutionBranch(node.to, ownedIds, random) ?: node.to[0]
            path.add(node)
            g2 += 1
        }
        val ids = mutableListOf<Int>()
        val names = mutableListOf<String>()
        for (n in path) {
            val s = species(n.id) ?: continue
            ids.add(n.id)
            names.add(s.ko)
        }
        if (ids.isEmpty()) return null
        return Line(ids[0], ids, names, random.nextDouble() < shinyRate)
    }

    /** 캐시에 이미 있는 배틀용 종 정보(네트워크 없음). v2 레코드가 아니면 null. */
    fun cachedPokemon(id: Int): PokemonInfo? {
        val hit = infoCache[id]
        return if (isBattleInfo(hit)) hit else null
    }

    private fun parseRawMoves(el: JsonElement?): List<Battle.RawMove> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { mEl ->
            val m = mEl as? JsonObject ?: return@mapNotNull null
            val name = ((m["move"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content ?: return@mapNotNull null
            val details = (m["version_group_details"] as? JsonArray)?.mapNotNull { dEl ->
                val d = dEl as? JsonObject ?: return@mapNotNull null
                val vg = ((d["version_group"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content ?: return@mapNotNull null
                val method = ((d["move_learn_method"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content ?: ""
                val lv = (d["level_learned_at"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                Battle.RawMoveDetail(vg, method, lv)
            } ?: emptyList()
            Battle.RawMove(name, details)
        }
    }

    /**
     * /pokemon/{id} 응답 → 배틀용 v2 종 정보.
     * 1단계 웹 `api.js` 의 battleRecordFromRaw 와 같은 규칙: 기준 버전 그룹 후보 풀에서 대표 기술 4개를 고르고
     * (부족하면 폴백 기술로 채움) moves4 로 캐시한다.
     */
    internal fun parsePokemonInfo(id: Int, raw: JsonObject): PokemonInfo {
        val types = (raw["types"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.sortedBy { (it["slot"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0 }
            ?.mapNotNull { ((it["type"] as? JsonObject)?.get("name"))?.jsonPrimitive?.content }
            ?: emptyList()
        val stats = (raw["stats"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.mapNotNull { s ->
                val name = (s["stat"] as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: return@mapNotNull null
                val v = s["base_stat"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                name to v
            } ?: emptyList()
        val rawMoves = parseRawMoves(raw["moves"])
        val poolRes = Battle.extractMovePool(rawMoves)
        var moves4 = Battle.selectMoves4(poolRes.pool, types, Battle.baseStatsOf(stats))
        if (moves4.size < 4) moves4 = Battle.fallbackMoves(types)
        return PokemonInfo(
            id = raw["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: id,
            types = types,
            stats = stats,
            height = raw["height"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            weight = raw["weight"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
            moves4 = moves4,
            vg = poolRes.vg,
            pool = poolRes.pool,
            v = 2,
        )
    }

    /**
     * 종 정보 — 예전(pokemonInfo) 자리에 배틀용 v2 레코드(moves4 포함)로 채운다.
     * 캐시에 v2 레코드가 있으면 바로 돌려주고, 없으면 /pokemon/{id} 를 한 번 불러 만든다.
     * 온라인 조회 실패 시 v2 레코드가 있으면 그대로, 없으면 null(호출자가 폴백 기술로 채운다).
     */
    suspend fun pokemonInfo(id: Int): PokemonInfo? {
        if (id <= 0) return null
        val hit = mutex.withLock { infoCache[id] }
        if (isBattleInfo(hit)) return hit
        val raw = getJson("$API/pokemon/$id")
        if (raw == null) {
            if (hit != null && hit.v >= 2 && hit.moves4.isNotEmpty()) return hit
            return null
        }
        val info = parsePokemonInfo(id, raw)
        mutex.withLock { infoCache[id] = info }
        persist()
        return info
    }

    fun animatedSprite(id: Int, shiny: Boolean): String =
        if (id <= 0) "" else "$SPRITE/versions/generation-v/black-white/animated/${if (shiny) "shiny/" else ""}$id.gif"

    fun showdownSprite(id: Int, shiny: Boolean): String =
        if (id <= 0) "" else "$SPRITE/other/showdown/${if (shiny) "shiny/" else ""}$id.gif"

    fun artwork(id: Int, shiny: Boolean): String =
        if (id <= 0) "" else "$SPRITE/other/official-artwork/${if (shiny) "shiny/" else ""}$id.png"

    fun plainSprite(id: Int, shiny: Boolean): String =
        if (id <= 0) "" else "$SPRITE/${if (shiny) "shiny/" else ""}$id.png"

    fun cacheStats(): Triple<Int, Int, Int> = Triple(speciesCache.size, chainCache.size, infoCache.size)

    fun clearCache() {
        speciesCache.clear()
        chainCache.clear()
        infoCache.clear()
        runCatching { cacheFile?.delete() }
    }

    /** 저장된 세이브 날짜/번호 확인용 (테스트·진단) */
    fun dateOrNull(key: String): String? = Util.parseDateKey(key)?.toString()
}
