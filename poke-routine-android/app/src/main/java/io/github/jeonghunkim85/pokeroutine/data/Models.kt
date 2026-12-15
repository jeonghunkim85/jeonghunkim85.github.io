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
    /** 이 기기에만 남는 값(내보내기·Drive 업로드에서 빠진다) */
    var security: Security = Security()
    var sync: SyncConfig = SyncConfig()
    var meta: Meta = Meta()

    companion object {
        const val SCHEMA_VERSION = 1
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
