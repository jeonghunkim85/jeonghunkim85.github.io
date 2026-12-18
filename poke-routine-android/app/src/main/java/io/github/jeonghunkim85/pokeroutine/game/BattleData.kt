package io.github.jeonghunkim85.pokeroutine.game

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** 6종족값 — 웹앱의 `{hp, atk, def, spa, spd, spe}` 객체와 같다. */
class BaseStats(
    var hp: Int = 0,
    var atk: Int = 0,
    var def: Int = 0,
    var spa: Int = 0,
    var spd: Int = 0,
    var spe: Int = 0,
) {
    fun copy(): BaseStats = BaseStats(hp, atk, def, spa, spd, spe)

    override fun equals(other: Any?): Boolean = other is BaseStats && hp == other.hp && atk == other.atk &&
        def == other.def && spa == other.spa && spd == other.spd && spe == other.spe

    override fun hashCode(): Int = listOf(hp, atk, def, spa, spd, spe).hashCode()

    override fun toString(): String = "BaseStats(hp=$hp, atk=$atk, def=$def, spa=$spa, spd=$spd, spe=$spe)"
}

/** 변화기의 효과 — 웹앱 `e: { heal? , boost?, ailment?, drain? }` */
class MoveEffect(
    val heal: Int? = null,
    val boost: Map<String, Int>? = null,
    val ailment: String? = null,
    val drain: Boolean = false,
)

/** 번들 기술 1개 — 웹앱 `battle-data.js` 의 moves 항목과 같은 필드(n·k·t·c·p·a·pp·pr·e) */
class MoveRec(
    val n: String,
    val k: String,
    val t: String,
    val c: String,
    val p: Int,
    val a: Int?,
    val pp: Int,
    val pr: Int,
    val e: MoveEffect? = null,
)

/** 상대 프리셋 1마리 — 종족값·성격·등급·기술 4개가 번들에 들어 있다 */
class OpponentMon(
    val id: Int,
    val name: String,
    val types: List<String>,
    val stats: BaseStats,
    val nature: String,
    val rarity: String,
    val moves: List<String>,
    val vg: String?,
)

/** 관장·챔피언·연습 상대 한 팀 */
class Opponent(
    val id: String,
    val name: String,
    val emoji: String,
    val type: String,
    val badge: String?,
    val badgeName: String,
    val party: List<OpponentMon>,
)

class BattleDataBundle(
    val version: Int,
    val moves: LinkedHashMap<String, MoveRec>,
    val typeChart: Map<String, Map<String, Double>>,
    val gyms: List<Opponent>,
    val champion: Opponent,
    val practice: List<Opponent>,
    val fallback: Map<String, String>,
    val checksum: String,
)

/**
 * 배틀 번들 데이터(`assets/battle-data.json`) 로더.
 *
 * 기술 938종 · 18타입 상성표 · 관장 4인 · 챔피언 · 연습 상대 4팀 · 타입별 폴백 기술.
 * 웹앱 `js/battle-data.js` 와 같은 파일(체크섬 `sha256:63e4a35f…`)로, 1단계에서 앱 assets 에 커밋돼 있다.
 * 앱은 PokeApp.onCreate 에서 [init] 을 부르고, JVM 단위 테스트는 [ensureForTest] 로 같은 파일을 읽는다.
 */
object BattleData {
    private const val ASSET_NAME = "battle-data.json"
    @Volatile
    private var bundle: BattleDataBundle? = null

    val isLoaded: Boolean get() = bundle != null

    fun get(): BattleDataBundle = bundle ?: loadFromDiskFallback() ?: error("배틀 데이터(battle-data.json)를 불러오지 못했습니다")

    fun init(context: Context) {
        if (bundle != null) return
        runCatching {
            context.applicationContext.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()?.let { text -> load(text) }
            ?: println("[포켓루틴] 배틀 데이터를 assets 에서 읽지 못했습니다")
    }

    /** JSON 문자열을 파싱해 번들로 올린다. 실패하면 false (기존 번들은 유지). */
    fun load(text: String): Boolean {
        return try {
            bundle = parse(text)
            true
        } catch (e: Exception) {
            println("[포켓루틴] 배틀 데이터 파싱 실패: ${e.message}")
            false
        }
    }

    /** 단위 테스트용 — 앱 assets 경로를 작업 디렉터리 기준으로 찾아 읽는다. */
    fun ensureForTest(): Boolean {
        if (bundle != null) return true
        val candidates = listOf(
            "src/main/assets/$ASSET_NAME",
            "app/src/main/assets/$ASSET_NAME",
            "../app/src/main/assets/$ASSET_NAME",
            "../poke-routine-android/app/src/main/assets/$ASSET_NAME",
        )
        for (path in candidates) {
            val f = File(path)
            if (f.isFile) return load(f.readText(Charsets.UTF_8))
        }
        return false
    }

    private fun loadFromDiskFallback(): BattleDataBundle? {
        if (ensureForTest()) return bundle
        return null
    }

    fun parse(text: String): BattleDataBundle {
        val root = Json.parseToJsonElement(text) as JsonObject
        val moves = LinkedHashMap<String, MoveRec>()
        (root["moves"] as JsonObject).forEach { (name, el) ->
            val m = el as JsonObject
            val eEl = m["e"] as? JsonObject
            val effect = if (eEl != null) {
                val heal = (eEl["heal"] as? JsonPrimitive)?.content?.toIntOrNull()
                val ailment = (eEl["ailment"] as? JsonPrimitive)?.content
                val boostEl = eEl["boost"] as? JsonObject
                val boost = boostEl?.let { b -> b.entries.associate { (k, v) -> k to ((v as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) } }
                val drain = (eEl["drain"] as? JsonPrimitive)?.booleanOrNull ?: false
                MoveEffect(heal = heal, boost = boost, ailment = ailment, drain = drain)
            } else null
            val aEl = m["a"]
            moves[name] = MoveRec(
                n = (m["n"] as? JsonPrimitive)?.content ?: name,
                k = (m["k"] as? JsonPrimitive)?.content ?: name,
                t = (m["t"] as? JsonPrimitive)?.content ?: "normal",
                c = (m["c"] as? JsonPrimitive)?.content ?: "status",
                p = (m["p"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                a = if (aEl == null || aEl is JsonNull) null else (aEl as? JsonPrimitive)?.content?.toIntOrNull(),
                pp = (m["pp"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 10,
                pr = (m["pr"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                e = effect,
            )
        }
        val chart = LinkedHashMap<String, Map<String, Double>>()
        (root["typeChart"] as JsonObject).forEach { (atk, rowEl) ->
            val row = LinkedHashMap<String, Double>()
            (rowEl as JsonObject).forEach { (def, v) ->
                (v as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { row[def] = it }
            }
            chart[atk] = row
        }
        val opps = root["opponents"] as JsonObject
        val gyms = (opps["gyms"] as JsonArray).mapNotNull { (it as? JsonObject)?.let { o -> parseOpponent(o) } }
        val champion = parseOpponent(opps["champion"] as JsonObject)
        val practice = (opps["practice"] as JsonArray).mapNotNull { (it as? JsonObject)?.let { o -> parseOpponent(o) } }
        val fallback = LinkedHashMap<String, String>()
        (root["fallback"] as JsonObject).forEach { (t, v) -> fallback[t] = (v as? JsonPrimitive)?.content ?: "" }
        return BattleDataBundle(
            version = (root["version"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1,
            moves = moves,
            typeChart = chart,
            gyms = gyms,
            champion = champion,
            practice = practice,
            fallback = fallback,
            checksum = (root["checksum"] as? JsonPrimitive)?.content ?: "",
        )
    }

    private fun parseOpponent(o: JsonObject): Opponent = Opponent(
        id = (o["id"] as? JsonPrimitive)?.content ?: "",
        name = (o["name"] as? JsonPrimitive)?.content ?: "",
        emoji = (o["emoji"] as? JsonPrimitive)?.content ?: "",
        type = (o["type"] as? JsonPrimitive)?.content ?: "",
        badge = (o["badge"] as? JsonPrimitive)?.content,
        badgeName = (o["badgeName"] as? JsonPrimitive)?.content ?: "",
        party = (o["party"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { p -> parseOpponentMon(p) } } ?: emptyList(),
    )

    private fun parseOpponentMon(p: JsonObject): OpponentMon {
        val s = p["stats"] as? JsonObject
        fun stat(k: String): Int = (s?.get(k) as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        return OpponentMon(
            id = (p["id"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
            name = (p["name"] as? JsonPrimitive)?.content ?: "",
            types = (p["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
            stats = BaseStats(stat("hp"), stat("atk"), stat("def"), stat("spa"), stat("spd"), stat("spe")),
            nature = (p["nature"] as? JsonPrimitive)?.content ?: "성실",
            rarity = (p["rarity"] as? JsonPrimitive)?.content ?: "common",
            moves = (p["moves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList(),
            vg = (p["vg"] as? JsonPrimitive)?.content,
        )
    }
}
