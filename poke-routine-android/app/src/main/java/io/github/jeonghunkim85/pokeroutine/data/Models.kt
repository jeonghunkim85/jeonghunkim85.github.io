package io.github.jeonghunkim85.pokeroutine.data

/*
 * 포켓루틴 세이브 모델 — 웹앱 poke-routine/js/store.js 의 상태 구조와 1:1로 맞춘다.
 * 필드 이름·타입·기본값을 웹앱과 똑같이 두어야 같은 세이브 JSON을 그대로 읽고 쓸 수 있다.
 * (숫자는 웹의 Number, XP 처럼 소수가 되는 값은 Double)
 */

class Settings {
    var dailyGoalCount: Int = 0
    var growthMode: String = "evolve"
    var soundEnabled: Boolean = true
    /** 도감 마일스톤 보너스 — 도감이 이 단위(마리)마다 늘 때마다 보너스 코인을 준다(기본 10마리·200코인, 0이면 꺼짐). 웹앱과 같은 필드 이름 */
    var dexMilestoneUnit: Int = DEX_MILESTONE_UNIT_DEFAULT
    var dexMilestoneCoins: Int = DEX_MILESTONE_COINS_DEFAULT
    /** ⚔️ 배틀 설정 — 웹앱 store.js 의 settings.battle 과 같은 필드(기본: 켜짐 · 목표 달성 시 · 2장 · 40🪙 · 연습 OFF) */
    var battle: BattleSettings = BattleSettings()

    companion object {
        const val DEX_MILESTONE_UNIT_DEFAULT = 10
        const val DEX_MILESTONE_COINS_DEFAULT = 200
        const val DEX_MILESTONE_UNIT_MIN = 1
        const val DEX_MILESTONE_UNIT_MAX = 100
        const val DEX_MILESTONE_COINS_MAX = 10000
    }
}

/** 도감 마일스톤 기준점 — 마지막으로 정산한 단위(도감 수 배수). 웹앱 `dexMilestone:{reached}` 와 같다 */
class DexMilestone {
    var reached: Int = 0
}

/** ⚔️ 배틀 설정 — 웹앱 `store.makeBattleSettings` 와 1:1 */
class BattleSettings {
    var enabled: Boolean = true
    /** 'goal'(기본 — 오늘 목표 달성 시 maxTickets 장) | 'check'(체크 1개당 1장) */
    var ticketMode: String = "goal"
    var maxTickets: Int = 2
    var dailyCoinCap: Int = 40
    var practice: Boolean = false
}

/** 배틀 최근 전적 한 줄 — 웹앱 `normRecentBattle` 과 1:1 */
class BattleRecent {
    var at: String = ""
    var date: String? = null
    var time: String = "00:00"
    var tier: String = "gym"
    var result: String = "lose"
    var turns: Int = 0
    var coins: Int = 0
    var party: MutableList<String> = mutableListOf()
    var survivors: Int = 0
    var opponent: String = ""
    var opponentParty: MutableList<Int> = mutableListOf()
    var badge: String? = null
}

/** 세이브 최상위 `battle` 블록(v2) — 일일 값·배지·트로피·파티·기술 캐시·최근 전적 */
class BattleState {
    var date: String = ""
    var usedToday: Int = 0
    var coinsToday: Int = 0
    var winsToday: Int = 0
    var lossesToday: Int = 0
    var badges: MutableList<String> = mutableListOf()
    var trophy: Boolean = false
    var party: MutableList<String> = mutableListOf()
    /** 종 id(문자열 키) → 대표 기술 4개 이름 */
    var moveCache: MutableMap<String, List<String>> = LinkedHashMap()
    var recent: MutableList<BattleRecent> = mutableListOf()
}

class Routine {
    var id: String = ""
    var title: String = ""
    var emoji: String = "✅"
    var deadline: String? = null
    var days: MutableList<Int> = mutableListOf(0, 1, 2, 3, 4, 5, 6)
    var active: Boolean = true
    var doubleXp: Boolean = false
    var createdAt: String = ""
}

class LogItem {
    var id: String = ""
    var routineId: String? = null
    var title: String = ""
    var emoji: String = "✅"
    var deadline: String? = null
    var isAdHoc: Boolean = false
    var carryOver: Boolean = false
    var doubleXp: Boolean = false
    var status: String = STATUS_PENDING
    var completedAt: String? = null
    var xpEarned: Double = 0.0
    var xpMax: Double = 0.0
    var retro: Boolean = false

    val isChecked: Boolean get() = status == STATUS_DONE || status == STATUS_LATE

    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_DONE = "done"
        const val STATUS_LATE = "late"
        const val STATUS_MISSED = "missed"
    }
}

class DailyLog {
    var date: String = ""
    var items: MutableList<LogItem> = mutableListOf()
    var goal: Int = 0
    var goalAchieved: Boolean = false
    var confirmed: Boolean = false
    var xpGranted: Double = 0.0
    var coinsGranted: Int = 0
    var goalBonusGranted: Boolean = false
    var editedAt: String? = null
    var createdAt: String = ""
}

class CurrentPokemon {
    var id: String = ""
    var stage: String = STAGE_EGG
    var speciesId: Int? = null
    var dexNo: Int = 0
    var name: String = "알"
    var chainIds: MutableList<Int> = mutableListOf()
    var names: MutableList<String> = mutableListOf()
    var isShiny: Boolean = false
    var nature: String = "명랑"
    var xp: Double = 0.0
    var nextThreshold: Int = 100
    var hatchedAt: String? = null
    var placedAt: String = ""
    var xpBase: Double = 0.0
    var xpBaseDate: String? = null
    var xpBaseDayValue: Double = 0.0
    var pending: Boolean = true
    var eggTier: String? = null
    var dexStages: MutableList<Int> = mutableListOf()

    companion object {
        const val STAGE_EGG = "egg"
        const val STAGE_HATCHED = "hatched"
        const val STAGE_EVOLVED1 = "evolved1"
        const val STAGE_EVOLVED2 = "evolved2"
    }
}

class DexEntry {
    var key: String = ""
    var id: String = ""
    var speciesId: Int = 0
    var dexNo: Int = 0
    var name: String = ""
    var finalId: Int = 0
    var isShiny: Boolean = false
    var nature: String = ""
    var generation: Int = 0
    var hatchedAt: String? = null
    var graduatedAt: String? = null
    var lastGraduatedAt: String? = null
    var chainIds: MutableList<Int> = mutableListOf()
    var names: MutableList<String> = mutableListOf()
    var count: Int = 1
    /** 진화 단계(1=부화형, 2=1차 진화, 3=최종 진화) */
    var stage: Int = 1
    var stageCount: Int = 1
    var firstSeenAt: String? = null
    var lastSeenAt: String? = null
    var source: String? = null
}

/** 가방 — 코인 상점에서 산 소모품. 웹앱과 같은 키(candy·mint·eggNormal·eggGreat·eggRare)를 쓴다. */
class Bag {
    var candy: Int = 0
    var mint: Int = 0
    var eggNormal: Int = 0
    var eggGreat: Int = 0
    var eggRare: Int = 0

    fun get(key: String): Int = when (key) {
        "candy" -> candy
        "mint" -> mint
        "eggNormal" -> eggNormal
        "eggGreat" -> eggGreat
        "eggRare" -> eggRare
        else -> 0
    }

    fun set(key: String, value: Int) {
        when (key) {
            "candy" -> candy = value
            "mint" -> mint = value
            "eggNormal" -> eggNormal = value
            "eggGreat" -> eggGreat = value
            "eggRare" -> eggRare = value
        }
    }

    fun total(): Int = candy + mint + eggNormal + eggGreat + eggRare
}

class Security {
    var pin: String = "0000"
    var pinChanged: Boolean = false
    var updatedAt: String = ""
}

class SyncUser {
    var sub: String = ""
    var email: String = ""
    var name: String = ""
    var picture: String = ""
}

class SyncConfig {
    var enabled: Boolean = false
    var autoSync: Boolean = true
    var clientId: String = ""
    var user: SyncUser? = null
    var lastSyncAt: String? = null
    var driveFileId: String? = null
    var driveModifiedTime: String? = null
}

class Meta {
    var activeDate: String = ""
    var lastOpenedAt: String = ""
    var savedAt: String = ""
}

class PokemonBox {
    var current: CurrentPokemon? = null
    var pokedex: MutableList<DexEntry> = mutableListOf()
    var counter: Int = 0
}

/**
 * 활동 기록 한 줄 — 웹앱 `js/history.js` 와 같은 필드를 쓴다.
 * 아이템 획득(item_get)·사용(item_use)·되팔기(item_sell), 포켓몬 획득(pokemon), 배틀(battle),
 * 코인·XP 변동(coin_xp — 루틴 체크/해제·소급 등. coins·xp 는 부호 있는 증감).
 */
class HistoryEntry {
    var id: String = ""
    /** ISO-8601(UTC) 시각 — 정렬·보관용 */
    var at: String = ""
    /** 화면에 묶을 날짜(YYYY-MM-DD, 기기 시간대) */
    var date: String = ""
    /** 화면에 보여 줄 시각(HH:mm) */
    var time: String = ""
    var kind: String = KIND_ITEM_GET
    var name: String = ""
    var emoji: String = ""
    var qty: Int = 1
    var coins: Int = 0
    var xp: Double = 0.0
    var itemId: String? = null
    var speciesId: Int? = null
    var stage: Int = 0
    var isNew: Boolean = false
    var isShiny: Boolean = false
    var source: String? = null
    var note: String = ""
    /** 종이 아직 없던 알에서 남긴 기록(이름 '알') — 종이 정해지면 채운다 */
    var pending: Boolean = false
    var pokemonId: String? = null

    companion object {
        const val KIND_ITEM_GET = "item_get"
        const val KIND_ITEM_USE = "item_use"
        const val KIND_ITEM_SELL = "item_sell"
        const val KIND_POKEMON = "pokemon"
        const val KIND_BATTLE = "battle"
        const val KIND_COIN_XP = "coin_xp"
        val KINDS = listOf(KIND_ITEM_GET, KIND_ITEM_USE, KIND_ITEM_SELL, KIND_POKEMON, KIND_BATTLE, KIND_COIN_XP)
    }
}

class SaveState {
    var version: Int = SCHEMA_VERSION
    var createdAt: String = ""
    var settings: Settings = Settings()
    var routines: MutableList<Routine> = mutableListOf()
    /** 날짜 키("2026-12-15") → 그날 기록. 웹앱과 같은 삽입 순서를 지킨다. */
    var dailyLogs: MutableMap<String, DailyLog> = LinkedHashMap()
    var pokemon: PokemonBox = PokemonBox()
    var coins: Int = 0
    var bag: Bag = Bag()
    var shinyCharm: Boolean = false
    /** 이로치 천장(Pity) — 마지막 이로치 이후 연속 일반 알 횟수. 이로치가 나오면 0으로 돌아간다(웹 state.shinyPity 와 같다) */
    var shinyPity: Int = 0
    /** 도감 마일스톤 보너스 기준점 */
    var dexMilestone: DexMilestone = DexMilestone()
    /** 활동 기록 — 최신이 앞. 비어 있던 세이브는 빈 목록으로 열린다(history.js 와 같은 규칙) */
    var history: MutableList<HistoryEntry> = mutableListOf()
    /** ⚔️ 배틀 세이브(v2) — 일일 값·배지·트로피·파티·기술 캐시·최근 전적 */
    var battle: BattleState = BattleState()
    /** 이 기기에만 남는 값(내보내기·Drive 업로드에서 빠진다) */
    var security: Security = Security()
    var sync: SyncConfig = SyncConfig()
    var meta: Meta = Meta()

    companion object {
        const val SCHEMA_VERSION = 2
        const val DEFAULT_PIN = "0000"
        val PIN_PATTERN = Regex("^\\d{4}$")
        val GROWTH_MODES = listOf("relaxed", "evolve", "fast")
        val STATUSES = listOf(LogItem.STATUS_PENDING, LogItem.STATUS_DONE, LogItem.STATUS_LATE, LogItem.STATUS_MISSED)
        val BAG_KEYS = listOf("candy", "mint", "eggNormal", "eggGreat", "eggRare")
        val EGG_TIERS = listOf("normal", "great", "rare")
        const val SAVE_KEY = "pokeroutine.save.v1"

        /** 서은이의 실제 데일리 체크리스트 5개(신규 사용자·'기본 체크리스트 적용' 시 사용) */
        val DEFAULT_ROUTINES = listOf(
            Triple("아침에 일찍 일어나기", "⏰", "07:50"),
            Triple("수학 1 페이지", "✏️", null as String?),
            Triple("영어(라즈) 1권", "📚", null as String?),
            Triple("줄넘기 20회", "🏃", null as String?),
            Triple("샤워하기", "🚿", "21:30"),
        )
    }
}
