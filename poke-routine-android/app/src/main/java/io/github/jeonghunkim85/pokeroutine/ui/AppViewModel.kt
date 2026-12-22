package io.github.jeonghunkim85.pokeroutine.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.jeonghunkim85.pokeroutine.WidgetSync
import io.github.jeonghunkim85.pokeroutine.data.BattleSettings
import io.github.jeonghunkim85.pokeroutine.data.BattleSchema
import io.github.jeonghunkim85.pokeroutine.data.BattleState
import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.HistoryEntry
import io.github.jeonghunkim85.pokeroutine.data.LegacyMigration
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.SaveStore
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.drive.DriveAuth
import io.github.jeonghunkim85.pokeroutine.drive.DriveSync
import io.github.jeonghunkim85.pokeroutine.drive.DriveSyncLogic
import io.github.jeonghunkim85.pokeroutine.drive.GoogleDrive
import io.github.jeonghunkim85.pokeroutine.game.Battle
import io.github.jeonghunkim85.pokeroutine.game.BattleData
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.History
import io.github.jeonghunkim85.pokeroutine.game.Shop
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import io.github.jeonghunkim85.pokeroutine.web.WebSaveBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * 앱 상태 하나를 들고 화면·저장·위젯·PokéAPI 를 잇는 곳.
 * 규칙 계산은 game/Game·game/Shop 이 하고, 여기서는 순서(날짜 전환 → 진행 정산 → 코인 정산 → 저장 → 위젯)만 맞춘다.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    var state: SaveState by mutableStateOf(SaveState())
        private set

    /** 모델 클래스는 Compose 가 관찰하지 못하므로, 바뀔 때마다 이 값을 올려 화면을 다시 그린다. */
    var revision: Int by mutableIntStateOf(0)
        private set

    var loading: Boolean by mutableStateOf(true)
        private set

    var selectedDate: String by mutableStateOf("")
        private set

    var calYear: Int by mutableIntStateOf(0)
        private set
    var calMonth: Int by mutableIntStateOf(0)
        private set

    var unlockedUntil: Long by mutableLongStateOf(0L)
        private set

    /** 화면 아래에 차례대로 띄울 알림 큐 — v2.1.4. 한 번의 갱신에서 여러 알림이 겹쳐도 서로 덮여 사라지지 않는다 */
    var toasts: List<PokeToast> by mutableStateOf(emptyList())
        private set

    /** 지금 띄울 차례인 알림 문구(없으면 null) */
    val message: String? get() = toasts.firstOrNull()?.text

    /** 알림마다 겹치지 않는 번호 — 같은 문구를 연달아 보내도 화면이 다시 띄운다 */
    private var toastSeq = 0L

    var eventQueue: List<Game.Event> by mutableStateOf(emptyList())
        private set

    var eggPending: Boolean by mutableStateOf(false)
        private set

    /* ── Drive 동기화 화면 상태 ── */
    var driveConnected: Boolean by mutableStateOf(false)
        private set
    var driveBusy: Boolean by mutableStateOf(false)
        private set

    /** Google 승인 화면을 띄우라고 화면에 넘기는 인텐트(처음 연결 때만) */
    var driveApproval: android.app.PendingIntent? by mutableStateOf(null)
        private set

    /** 이 기기와 Drive 가 서로 다른 최근 저장을 가지고 있을 때 물어볼 값 */
    var driveConflict: DriveConflict? by mutableStateOf(null)
        private set

    /** Drive 백업을 불러오기 전 확인 창에 보여 줄 내용 */
    var driveRestoreValidation: SaveCodec.Validation? by mutableStateOf(null)
        private set

    private var eggBusy = false
    private var eggFailAt = 0L
    private var ticker: Job? = null
    private var eggJob: Job? = null

    /* Drive 동기화 상태 */
    private var autoSyncJob: Job? = null
    private var applyingRemote = false
    private var quietPersist = false

    private val ctx get() = getApplication<Application>()

    init {
        viewModelScope.launch {
            var loaded = withContext(Dispatchers.IO) { SaveStore.load(ctx) }
            var fromLegacy = false
            if (loaded == null) {
                /* v1.0.x WebView 앱의 세이브(localStorage)를 한 번만 가져온다 */
                val legacy = LegacyMigration.read(ctx)
                if (legacy != null) {
                    val v = SaveCodec.validateSave(SaveCodec.parse(legacy))
                    if (v.ok) {
                        loaded = v.normalized
                        fromLegacy = true
                    }
                } else if (LegacyMigration.hasLegacyData(ctx)) {
                    migratePrefs().edit().putBoolean(KEY_LEGACY_PENDING, true).apply()
                }
            }
            state = loaded ?: SaveCodec.createDefaultState()
            if (fromLegacy) say("이전 버전(웹앱)의 기록을 그대로 가져왔어요")
            if (state.meta.activeDate.isEmpty()) state.meta.activeDate = Util.dateKey()
            selectedDate = state.meta.activeDate
            val d = Util.parseDateKey(state.meta.activeDate) ?: java.time.LocalDate.now()
            calYear = d.year
            calMonth = d.monthValue - 1
            try {
                rollover()
            } catch (e: Exception) {
                println("[포켓루틴] 날짜 전환 실패: ${e.message}")
            }
            Game.ensureTodayLog(state, state.meta.activeDate)
            if (Game.migrateDexStages(state) > 0) Shop.rebaseDexMilestone(state)
            Game.reconcileProgression(state)
            Shop.reconcileCoins(state)
            val dexBonus = Shop.reconcileDexMilestone(state)
            /* ⚔️ 배틀 일일 값(도전권 사용·코인·전적) 초기화 — 배지·트로피·최근 전적·파티는 유지 */
            Battle.dailyReset(state)
            persist()
            revision++
            WidgetSync.push(ctx, state)
            sayMilestones(dexBonus)
            loading = false
            resolveEgg(force = true)
            startTicker()
            retryLegacyIfNeeded(fromLegacy)
            driveResumeOnStart()
        }
    }

    private fun migratePrefs() = ctx.getSharedPreferences("poke_migrate", android.content.Context.MODE_PRIVATE)

    /**
     * 첫 실행이 오프라인이라 예전 세이브를 못 가져왔을 수 있다.
     * 아직 아무 기록도 없는 상태에서만, 다음 실행 때 한 번 더 시도한다.
     */
    private fun retryLegacyIfNeeded(alreadyImported: Boolean) {
        if (alreadyImported) {
            migratePrefs().edit().remove(KEY_LEGACY_PENDING).apply()
            return
        }
        if (!migratePrefs().getBoolean(KEY_LEGACY_PENDING, false)) return
        val st = state
        val looksFresh = st.dailyLogs.isEmpty() && st.pokemon.pokedex.isEmpty() &&
            st.coins == 0 && st.pokemon.current?.speciesId == null
        if (!looksFresh) {
            migratePrefs().edit().remove(KEY_LEGACY_PENDING).apply()
            return
        }
        viewModelScope.launch {
            val legacy = LegacyMigration.read(ctx)
            if (legacy != null) {
                val v = SaveCodec.validateSave(SaveCodec.parse(legacy))
                if (v.ok && v.normalized != null) {
                    state = v.normalized
                    state.meta.activeDate = Util.dateKey()
                    rollover()
                    Game.ensureTodayLog(state, state.meta.activeDate)
                    if (Game.migrateDexStages(state) > 0) Shop.rebaseDexMilestone(state)
                    Game.reconcileProgression(state)
                    Shop.reconcileCoins(state)
                    val legacyDexBonus = Shop.reconcileDexMilestone(state)
                    persist()
                    WidgetSync.push(ctx, state)
                    sayMilestones(legacyDexBonus)
                    say("이전 버전(웹앱)의 기록을 그대로 가져왔어요")
                }
                migratePrefs().edit().remove(KEY_LEGACY_PENDING).apply()
            }
        }
    }

    private fun startTicker() {
        if (ticker != null) return
        ticker = viewModelScope.launch {
            while (true) {
                delay(20_000)
                try {
                    if (rollover()) {
                        refresh(announce = false)
                        say("새로운 하루예요. 오늘 루틴을 시작해요!")
                    } else {
                        revision++
                        PokeApi.dateOrNull(state.meta.activeDate)
                    }
                } catch (e: Exception) {
                    println("[포켓루틴] 주기 갱신 실패: ${e.message}")
                }
            }
        }
    }

    /* ── 기본 파이프라인 ───────────────────────────── */

    fun persist() {
        SaveStore.save(ctx, state)
        revision++
        if (!quietPersist && !applyingRemote) scheduleAutoSync()
    }

    /** 동기화 때문에 생긴 저장 — 자동 동기화를 다시 예약하지 않는다(스스로를 다시 부르는 반복 방지). */
    private fun persistQuiet() {
        quietPersist = true
        try {
            SaveStore.save(ctx, state)
            revision++
        } finally {
            quietPersist = false
        }
    }

    fun rollover(): Boolean {
        val today = Util.dateKey()
        if (state.meta.activeDate.isEmpty()) state.meta.activeDate = today
        if (state.meta.activeDate == today) {
            Game.ensureTodayLog(state, today)
            return false
        }
        val prev = state.meta.activeDate
        val prevLog = state.dailyLogs[prev]
        val carried = prevLog?.items
            ?.filter { it.isAdHoc && it.carryOver && it.status == LogItem.STATUS_PENDING }
            ?.toList() ?: emptyList()

        // 자정 직전에 100 XP를 넘겼는데 화면이 닫혀 있던 경우까지 놓치지 않게 먼저 정산한다
        Game.reconcileProgression(state)
        Shop.reconcileCoins(state)
        for (key in state.dailyLogs.keys.sorted()) if (key < today) Game.finalizeLog(state, key)
        Game.normalizePokemonForNewDay(state, prev, today)
        state.meta.activeDate = today
        Battle.dailyReset(state)
        Game.ensureTodayLog(state, today, carried)
        History.prune(state)
        selectedDate = today
        val d = Util.parseDateKey(today) ?: java.time.LocalDate.now()
        calYear = d.year
        calMonth = d.monthValue - 1
        persist()
        return true
    }

    fun refresh(announce: Boolean = true) {
        Game.ensureTodayLog(state, state.meta.activeDate)
        /* 배틀 일일 값도 날짜에 맞춘다(날짜가 다르면 도전권 사용·코인·전적만 0으로) */
        Battle.dailyReset(state)
        /* 기존 세이브 보정으로 도감 항목이 늘어난 순간은 마일스톤 소급 지급으로 이어지지 않게 기준만 다시 잡는다 */
        if (Game.migrateDexStages(state) > 0) Shop.rebaseDexMilestone(state)
        val events = Game.reconcileProgression(state)
        val coins = Shop.reconcileCoins(state)
        val dexBonus = Shop.reconcileDexMilestone(state)
        persist()
        WidgetSync.push(ctx, state)
        /* 도감 마일스톤은 코인이 "실제로 지급된" 순간이므로 announce 여부와 상관없이 항상 알린다.
           체크·이상한 사탕·과거 소급·성장 설정 변경·세이브 불러오기 어느 경로에서도 빠지지 않게. */
        sayMilestones(dexBonus)
        if (announce) {
            if (events.any { it.type == "graduate" }) {
                val grad = events.count { it.type == "graduate" }
                say("🎓 도감에 ${grad}마리 등록! 새 알이 놓였어요")
            }
            if (coins.bonus > 0 || coins.candy > 0) {
                say("🎉 오늘 목표 달성! +${coins.bonus} 🪙 과 🍬 이상한 사탕 ${coins.candy}개")
            }
            if (events.isNotEmpty()) {
                eventQueue = eventQueue + events
            }
        }
        resolveEgg(false)
    }

    /** 도감 마일스톤 코인 지급 알림 — 도달한 단위마다 한 줄씩 큐에 넣는다(여러 단위를 건너뛰어도 전부) */
    private fun sayMilestones(res: Shop.DexMilestoneResult) {
        for (msg in Shop.dexMilestoneMessages(res)) say(msg, PokeToast.KIND_MILESTONE)
    }

    /** 알림을 큐에 넣는다 — 바로 띄우지 않고 MainActivity 가 앞의 알림부터 하나씩 보여 준다 */
    fun say(text: String, kind: String = PokeToast.KIND_INFO) {
        val msg = text.trim()
        if (msg.isEmpty()) return
        toastSeq += 1L
        toasts = ToastQueue.enqueue(toasts, PokeToast(toastSeq, msg, kind))
        revision++
    }

    /** 맨 앞 알림을 다 보여 준 뒤 꺼낸다(꼬리에 다른 알림이 있어도 그건 그대로 남는다) */
    fun consumeMessage(id: Long? = null) {
        toasts = ToastQueue.consume(toasts, id)
    }

    fun consumeEvent() {
        eventQueue = eventQueue.drop(1)
    }

    /* ── 알 종 확정(네트워크) ─────────────────────── */

    fun resolveEgg(force: Boolean = false) {
        if (state.pokemon.current == null) {
            state.pokemon.current = Game.newEgg(
                state,
                xpBaseDate = state.meta.activeDate,
                xpBaseDayValue = Game.dayStats(state, state.meta.activeDate).xpEarned,
            )
            persist()
        }
        val cur = state.pokemon.current ?: return
        eggPending = cur.speciesId == null
        if (cur.speciesId != null || eggBusy) return
        if (!force && System.currentTimeMillis() < eggFailAt) return
        eggBusy = true
        eggJob = viewModelScope.launch {
            try {
                val rate = Game.shinyRateOf(state)
                /* 도감에 없는 종을 먼저 뽑고, 분기 진화에서도 아직 없는 진화형을 먼저 고른다 */
                val ownedIds = Game.ownedSpeciesIds(state)
                val speciesId = PokeApi.pickEggSpeciesId(cur.eggTier, ownedIds)
                if (speciesId <= 0) throw IllegalStateException("알 종을 뽑지 못했습니다")
                val line = PokeApi.resolveLine(speciesId, rate, ownedIds)
                if (line == null) throw IllegalStateException("진화 라인을 불러오지 못했습니다")
                val target = state.pokemon.current
                if (target != null && target.speciesId == null) {
                    /* state 를 넘겨 이로치 천장(shinyPity)을 알이 실제로 적용된 이 순간에만 한 번 갱신한다 */
                    Game.applyEggSpecies(target, line.toGameLine(), state)
                    /* 종이 늦게 정해진 알의 기록(이름='알')을 지금 종 이름으로 고친다 */
                    History.resolvePendingPokemon(state, target)
                    persist()
                    WidgetSync.push(ctx, state)
                    refresh(announce = false)
                }
                eggFailAt = 0L
            } catch (e: Exception) {
                eggFailAt = System.currentTimeMillis() + 45_000
                println("[포켓루틴] 알 정보를 불러오지 못했습니다: ${e.message}")
            } finally {
                eggBusy = false
                eggPending = state.pokemon.current?.speciesId == null
                revision++
            }
        }
    }

    fun retryEgg() {
        eggFailAt = 0L
        resolveEgg(force = true)
    }

    /* ── 오늘 체크리스트 ───────────────────────────── */

    fun check(itemId: String) {
        Game.toggleItem(state, itemId)
        refresh()
    }

    fun addItem(title: String, emoji: String, deadline: String?, carryOver: Boolean, doubleXp: Boolean = false) {
        Game.addAdHoc(state, title, emoji, deadline, carryOver, doubleXp)
        refresh()
        say(if (doubleXp) "“$title” 추가했어요 (⭐ 2배 XP)" else "“$title” 추가했어요")
    }

    fun removeItem(itemId: String) {
        Game.removeItem(state, itemId)
        refresh()
        say("삭제했어요")
    }

    /* ── 달력·과거 소급 ────────────────────────────── */

    fun selectDate(key: String) {
        selectedDate = key
        revision++
    }

    fun shiftMonth(delta: Int) {
        val y = calYear
        val m = calMonth + delta
        val d = java.time.LocalDate.of(y, 1, 1).plusMonths(m.toLong())
        calYear = d.year
        calMonth = d.monthValue - 1
        revision++
    }

    fun isPastDate(key: String): Boolean = key < state.meta.activeDate

    private fun finishRetro(key: String, name: String? = null, emoji: String? = null) {
        Game.refreshRetroLog(state, key)
        val after = state.dailyLogs[key]?.let { Game.summarize(state, it).xp } ?: 0.0
        val granted = Game.creditRetroXp(
            state, key, after,
            name = name,
            emoji = emoji,
            note = "과거 기록 소급 · ${Util.formatDateShort(key)}",
        )
        refresh()
        if (granted > 0) say("소급 반영 · +${Math.round(granted)} XP를 지금 포켓몬에게 줬어요")
        else say("과거 기록을 고쳤어요")
    }

    fun retroSet(key: String, itemId: String, status: String) {
        val item = state.dailyLogs[key]?.items?.firstOrNull { it.id == itemId }
        Game.setRetroStatus(state, key, itemId, status)
        finishRetro(key, name = item?.title, emoji = item?.emoji?.takeIf { it.isNotEmpty() })
    }

    fun retroAll(key: String, complete: Boolean) {
        Game.setRetroAll(state, key, complete)
        finishRetro(
            key,
            name = if (complete) "과거 기록 전체 완료" else "과거 기록 전체 해제",
            emoji = if (complete) "✅" else "⬜",
        )
    }

    /** 기록이 아예 없는 과거 날짜를 그 요일의 고정 루틴으로 채운다. */
    fun retroFill(key: String) {
        Game.setRetroAll(state, key, true)
        finishRetro(key, name = "과거 기록 전체 완료", emoji = "✅")
    }

    fun retroCheckedCount(key: String): Int =
        state.dailyLogs[key]?.items?.count { it.isChecked } ?: 0

    /* ── 상점·가방 ─────────────────────────────────── */

    fun buy(id: String, qty: Int) {
        val res = Shop.buyItem(state, id, qty)
        if (!res.ok) {
            say(
                when (res.reason) {
                    "coins" -> "코인이 부족해요 (필요 ${res.cost} 🪙 · 보유 ${res.coins} 🪙)"
                    "owned" -> "빛나는 부적은 이미 보유하고 있어요"
                    else -> "구매하지 못했어요"
                },
            )
            return
        }
        refresh(announce = false)
        say("🛒 ${res.item?.name} ${res.count}개를 샀어요 (−${res.cost} 🪙)")
    }

    fun sell(id: String) {
        val res = Shop.sellItem(state, id)
        if (!res.ok) {
            say("가방에 그 아이템이 없어요")
            return
        }
        refresh(announce = false)
        say("💰 ${res.item?.name} ${res.count}개를 팔아 +${res.refund} 🪙 받았어요")
    }

    fun useItem(id: String) {
        when (id) {
            "candy" -> {
                val res = Shop.useCandy(state)
                if (!res.ok) {
                    say("가방에 이상한 사탕이 없어요")
                    return
                }
                refresh()
                say("🍬 이상한 사탕 사용! +${Math.round(res.granted)} XP")
            }
            "mint" -> {
                val res = Shop.useMint(state)
                if (!res.ok) {
                    say(if (res.reason == "egg") "알 상태에서는 성격을 바꿀 수 없어요. 부화한 뒤에 사용해 주세요." else "가방에 성격 민트가 없어요")
                    return
                }
                refresh(announce = false)
                say("🌿 성격이 ${res.from} → ${res.to}(으)로 바뀌었어요")
            }
            else -> {
                val item = Shop.itemOf(id) ?: return
                if (item.egg == null) return
                val res = Shop.useEgg(state, id)
                if (!res.ok) {
                    say("가방에 그 알이 없어요")
                    return
                }
                refresh(announce = false)
                say("${item.emoji} ${item.name}이 도착했어요! 곧 종이 정해져요")
                resolveEgg(force = true)
            }
        }
    }

    /* ── ⚔️ 배틀 (v2.1.0) ─────────────────────────────── */

    data class BattleSessionMeta(val opponentName: String, val gymId: String?, val badgeName: String, val tier: String)
    data class BattleLastHit(val side: String, val amount: Int, val eff: Double)
    data class BattleResultMon(val name: String, val isShiny: Boolean, val hp: Int, val maxHp: Int, val fainted: Boolean)

    data class BattleResultView(
        val tier: String,
        val result: String,
        val turns: Int,
        val survivors: Int,
        val party: List<BattleResultMon>,
        val opponentName: String,
        val coins: Int,
        val capped: Boolean,
        val newBadge: String?,
        val newTrophy: Boolean,
        val coinsToday: Int,
        val cap: Int,
        val winsToday: Int,
        val lossesToday: Int,
    )

    /** 배틀 화면을 다시 그릴 때마다 올린다(모델 클래스는 Compose 가 관찰하지 못하므로) */
    var battleUiRev: Int by mutableIntStateOf(0)
        private set
    var battleSession: Battle.Session? = null
        private set
    var battleMeta: BattleSessionMeta? = null
        private set
    var battleResult: BattleResultView? = null
        private set
    var battleTier: String = "gym"
        private set
    var battleSpeed: String = "1"
        private set
    var battleDexFilter: String = "all"
        private set
    var battleLogText: String = "기술을 골라 주세요!"
        private set
    var battleLastHit: BattleLastHit? = null
        private set

    var battleAnimating: Boolean by mutableStateOf(false)
        private set
    var battleBusy: Boolean by mutableStateOf(false)
        private set

    /** 도감 key → 배틀용 종 정보(웹 battle-ui.js infoMemo) */
    private val battleInfoMemo = HashMap<String, Battle.MonInfo>()
    /** 종족 id → 등급 키(웹 rarityMemo) */
    private val battleRarityMemo = HashMap<Int, String>()
    private val battleRarityAsked = HashSet<Int>()

    private fun bumpBattle() {
        battleUiRev++
    }

    private fun speedFactor(): Double = when (battleSpeed) {
        "fast" -> 0.0
        "2" -> 0.5
        else -> 1.0
    }

    fun battleEnabled(): Boolean = state.settings.battle.enabled

    fun battleTickets(): Battle.TicketInfo = Battle.ticketInfo(state)

    fun battleInfoOf(key: String): Battle.MonInfo? = battleInfoMemo[key]

    /** 도감 항목의 등급 키 — 종 정보가 왔으면 그것을, 아니면 종 조회 메모 → 기본 일반 */
    fun battleRarityOf(entry: DexEntry): String =
        battleInfoMemo[entry.key]?.takeIf { !it.fallback }?.rarity
            ?: battleRarityMemo[entry.speciesId]
            ?: "common"

    /** 종 정보가 없거나 일시 실패일 때만 종 정보를 불러온다 — 웹 loadEntryInfo 와 같은 규칙 */
    suspend fun loadBattleInfo(entry: DexEntry, force: Boolean = false): Battle.MonInfo {
        val key = entry.key
        val cached = battleInfoMemo[key]
        if (cached != null && !force) return cached
        val speciesId = entry.speciesId
        val (p, sp) = coroutineScope {
            val a = async { runCatching { if (speciesId > 0) PokeApi.pokemonInfo(speciesId) else null }.getOrNull() }
            val b = async { runCatching { if (speciesId > 0) PokeApi.species(speciesId) else null }.getOrNull() }
            a.await() to b.await()
        }
        val rarity = sp?.rarity?.key ?: battleRarityMemo[speciesId] ?: "common"
        if (sp != null) battleRarityMemo[speciesId] = rarity
        val info: Battle.MonInfo = if (p != null && p.types.isNotEmpty()) {
            val moves4 = if (p.moves4.isNotEmpty()) p.moves4 else Battle.fallbackMoves(p.types)
            Battle.MonInfo(
                id = speciesId,
                types = p.types,
                stats = Battle.baseStatsOf(p.stats),
                moves4 = moves4,
                rarity = rarity,
                fallback = false,
            )
        } else {
            /* 실패 시 폴백 기술 — 세이브 battle.moveCache 에 남은 4개가 있으면 그것을 먼저 쓴다 */
            Battle.makeFallbackInfo(speciesId, state.battle.moveCache[speciesId.toString()])
        }
        battleInfoMemo[key] = info
        if (!info.fallback) rememberBattleMoves(speciesId, info.moves4)
        bumpBattle()
        return info
    }

    /** 대표 기술 4개를 세이브 battle.moveCache 에 영속화한다(웹 세이브와 같은 필드 — 오프라인 폴백에 쓴다) */
    private fun rememberBattleMoves(speciesId: Int, moves4: List<String>) {
        if (speciesId <= 0 || moves4.size != 4 || moves4.distinct().size != 4) return
        val sid = speciesId.toString()
        if (state.battle.moveCache[sid] == moves4) return
        if (state.battle.moveCache.size >= BattleSchema.MOVE_CACHE_MAX && !state.battle.moveCache.containsKey(sid)) return
        state.battle.moveCache[sid] = moves4.toList()
        persistQuiet()
    }

    /** 로비 — 파티에 든 포켓몬의 종 정보와 도감 등급을 병렬로 받아 둔다(실패해도 조용히) */
    suspend fun ensureBattleLobbyInfo() {
        val byKey = state.pokemon.pokedex.associateBy { it.key }
        val party = state.battle.party.filter { byKey.containsKey(it) }.take(6)
        val toLoad = party.mapNotNull { key ->
            val e = byKey[key] ?: return@mapNotNull null
            val cached = battleInfoMemo[key]
            if (cached == null || cached.fallback) e else null
        }
        if (toLoad.isNotEmpty()) {
            coroutineScope {
                toLoad.chunked(4).forEach { chunk ->
                    chunk.map { e -> async { loadBattleInfo(e, force = battleInfoMemo[e.key]?.fallback == true) } }.awaitAll()
                }
            }
        }
        val missingRarity = state.pokemon.pokedex.filter { e ->
            e.speciesId > 0 && !battleRarityMemo.containsKey(e.speciesId) && !battleRarityAsked.contains(e.speciesId)
        }
        if (missingRarity.isNotEmpty()) {
            var changed = false
            missingRarity.forEach { battleRarityAsked.add(it.speciesId) }
            coroutineScope {
                missingRarity.chunked(6).forEach { chunk ->
                    val results = chunk.map { e ->
                        async {
                            val sp = runCatching { PokeApi.species(e.speciesId) }.getOrNull()
                            e.speciesId to sp?.rarity?.key
                        }
                    }.awaitAll()
                    for ((id, r) in results) {
                        if (r != null && battleRarityMemo[id] != r) {
                            battleRarityMemo[id] = r
                            changed = true
                        }
                    }
                }
            }
            if (changed) bumpBattle()
        }
    }

    /** 웹 autoRecommend — 도감 전체 정보를 받아 결정적으로 6칸을 채운다 */
    suspend fun battleAutoRecommend(): List<String> {
        val dex = state.pokemon.pokedex.toList()
        if (dex.isEmpty()) return emptyList()
        var i = 0
        while (i < dex.size) {
            val batch = dex.subList(i, minOf(i + 4, dex.size)).filter { e ->
                val m = battleInfoMemo[e.key]
                m == null || m.fallback
            }
            if (batch.isNotEmpty()) {
                coroutineScope { batch.map { e -> async { loadBattleInfo(e, force = true) } }.awaitAll() }
            }
            i += 4
        }
        val keys = Battle.recommendParty(dex, { e -> battleInfoMemo[e.key] }, 6)
        if (keys.isNotEmpty()) {
            state.battle.party = keys.toMutableList()
            persist()
        }
        bumpBattle()
        return keys
    }

    fun battleRecommend() {
        if (battleBusy) return
        battleBusy = true
        bumpBattle()
        viewModelScope.launch {
            try {
                val keys = battleAutoRecommend()
                if (keys.isNotEmpty()) say("✨ 추천 파티로 채웠어요")
                else say("추천할 포켓몬 정보를 불러오지 못했어요")
            } finally {
                battleBusy = false
                revision++
                bumpBattle()
            }
        }
    }

    fun battleSetTier(tier: String) {
        val t = if (tier in listOf("gym", "champion", "practice")) tier else "gym"
        if (t == "practice" && !state.settings.battle.practice) return
        battleTier = t
        if (battleResult != null) battleResult = null
        bumpBattle()
    }

    fun battleSetSpeed(speed: String) {
        battleSpeed = if (speed in listOf("1", "2", "fast")) speed else "1"
        bumpBattle()
    }

    fun battleSetDexFilter(filter: String) {
        battleDexFilter = filter
        bumpBattle()
    }

    /** 파티 편집 — 도감 key 목록을 그대로 저장 */
    fun battleSetParty(keys: List<String>) {
        val valid = state.pokemon.pokedex.map { it.key }.toSet()
        state.battle.party = keys.filter { valid.contains(it) }.distinct().take(6).toMutableList()
        persist()
        bumpBattle()
    }

    /** 도감 카드 누름 — 파티에 넣기/빼기 */
    fun battleToggleParty(key: String) {
        val valid = state.pokemon.pokedex.map { it.key }.toSet()
        val keys = state.battle.party.filter { valid.contains(it) }.take(6).toMutableList()
        if (keys.contains(key)) {
            keys.remove(key)
            battleSetParty(keys)
        } else if (keys.size >= 6) {
            say("파티는 최대 6마리예요. 한 마리를 빼고 넣어 주세요.")
        } else {
            keys.add(key)
            battleSetParty(keys)
        }
    }

    /** 파티 칸 위로/아래로 옮기기(delta = -1 위, +1 아래) \u00b7 빼기(delta = 0) */
    fun battleMoveParty(index: Int, delta: Int) {
        val valid = state.pokemon.pokedex.map { it.key }.toSet()
        val keys = state.battle.party.filter { valid.contains(it) }.take(6).toMutableList()
        if (index < 0 || index >= keys.size) return
        if (delta == 0) {
            keys.removeAt(index)
        } else {
            val to = index + delta
            if (to < 0 || to >= keys.size) return
            val tmp = keys[index]
            keys[index] = keys[to]
            keys[to] = tmp
        }
        battleSetParty(keys)
    }

    /** 배틀 시작 — 웹 startBattle 과 같은 순서(파티 확인 → 정보 → 도전권 소비 → 세션 생성) */
    fun battleStart(tier: String) {
        if (battleBusy) return
        val sb = state.settings.battle
        if (!sb.enabled) {
            say("배틀 기능이 꺼져 있어요.")
            return
        }
        if (tier == "practice" && !sb.practice) {
            say("연습 모드는 부모님 설정에서 켤 수 있어요.")
            return
        }
        val ti = Battle.ticketInfo(state)
        if (tier != "practice" && ti.remaining <= 0) {
            say(if (sb.ticketMode == "check") "오늘 체크한 항목 수만큼 도전권이 생겨요!" else "오늘 목표를 달성하면 도전권이 열려요!")
            return
        }
        if (!BattleData.isLoaded) BattleData.ensureForTest()
        battleBusy = true
        bumpBattle()
        viewModelScope.launch {
            try {
                val byKey = state.pokemon.pokedex.associateBy { it.key }
                var partyKeys = state.battle.party.filter { byKey.containsKey(it) }.take(6)
                if (partyKeys.isEmpty()) {
                    partyKeys = battleAutoRecommend()
                    if (partyKeys.isEmpty()) {
                        say("파티로 쓸 포켓몬 정보를 불러오지 못했어요. 온라인에서 다시 시도해 주세요.")
                        return@launch
                    }
                }
                val entries = partyKeys.mapNotNull { byKey[it] }
                val infos = coroutineScope { entries.map { e -> async { loadBattleInfo(e) } }.awaitAll() }
                val opp = Battle.pickOpponent(state.meta.activeDate, tier)
                val opponent = opp.opponent
                if (opponent == null || opp.party.isEmpty()) {
                    say("상대 정보를 찾지 못했어요.")
                    return@launch
                }
                val begin = Battle.beginChallenge(state, tier)
                if (!begin.ok) {
                    say(if (begin.reason == "no-ticket") "도전권이 없어요." else "배틀을 시작할 수 없어요.")
                    return@launch
                }
                val myMons = entries.mapIndexed { i, e -> Battle.buildMyMon(e, infos.getOrNull(i)) }
                val b = Battle.createBattle(
                    tier = tier, myMons = myMons, oppPreset = opp.party, dateKey = state.meta.activeDate,
                )
                battleSession = b
                battleMeta = BattleSessionMeta(
                    opponentName = opponent.name,
                    gymId = if (tier == "gym") (opponent.badge ?: opponent.id) else null,
                    badgeName = opponent.badgeName,
                    tier = tier,
                )
                battleResult = null
                battleLogText = ""
                battleLastHit = null
                battleAnimating = false
                battleTier = tier
                persist()
            } catch (e: Exception) {
                println("[포켓루틴] 배틀 시작 실패: ${e.message}")
                say("배틀을 준비하지 못했어요. 잠시 뒤 다시 시도해 주세요.")
            } finally {
                battleBusy = false
                bumpBattle()
            }
        }
    }

    fun battleUseMove(index: Int) {
        battleRunTurn(Battle.BattleAction(type = "move", index = index))
    }

    fun battleSwitch(to: Int) {
        battleRunTurn(Battle.BattleAction(type = "switch", to = to))
    }

    /** 한 턴 실행 + 연출 — 웹 runTurn 과 같은 이벤트 지연·로그·피해 표시 */
    private fun battleRunTurn(action: Battle.BattleAction) {
        val b = battleSession ?: return
        if (battleAnimating || battleBusy || b.ended) return
        battleAnimating = true
        battleLogText = ""
        battleLastHit = null
        bumpBattle()
        viewModelScope.launch {
            val res = try {
                Battle.takeTurn(b, action)
            } catch (e: Exception) {
                println("[포켓루틴] 배틀 처리 오류: ${e.message}")
                battleAnimating = false
                say("배틀 처리 중 문제가 생겼어요. 다시 시도해 주세요.")
                bumpBattle()
                return@launch
            }
            for (e in res.events) {
                if (e.text.isNotEmpty()) battleLogText = e.text
                when (e.type) {
                    "damage" -> battleLastHit = BattleLastHit(e.side ?: "opp", e.amount, e.eff)
                    "switch", "send", "heal" -> battleLastHit = null
                }
                bumpBattle()
                val base = SPEED_DELAY[e.type] ?: 500
                val wait = Math.round(base * speedFactor())
                if (wait > 0) delay(wait)
            }
            battleLastHit = null
            battleAnimating = false
            if (b.ended) finishBattle() else {
                battleLogText = "기술을 골라 주세요!"
                bumpBattle()
            }
        }
    }

    private fun finishBattle() {
        val b = battleSession ?: return
        val meta = battleMeta
        val survivors = b.myParty.count { !it.fainted }
        val names = b.myParty.map { "${it.name}${if (it.isShiny) " ✨" else ""}" }
        val res = Battle.settle(
            state,
            Battle.SettleInfo(
                tier = b.tier,
                result = b.result ?: "lose",
                turns = b.turn,
                party = b.myParty.map { it.key },
                partyNames = names,
                survivors = survivors,
                opponentName = meta?.opponentName,
                opponentParty = b.oppParty.map { it.speciesId },
                gymId = meta?.gymId,
                badgeName = meta?.badgeName,
                consumeTicket = false,
            ),
        )
        battleResult = BattleResultView(
            tier = b.tier,
            result = b.result ?: "lose",
            turns = b.turn,
            survivors = survivors,
            party = b.myParty.map { BattleResultMon(it.name, it.isShiny, it.hp, it.maxHp, it.fainted) },
            opponentName = meta?.opponentName ?: "상대",
            coins = res.coins,
            capped = res.capped,
            newBadge = res.newBadge,
            newTrophy = res.newTrophy,
            coinsToday = state.battle.coinsToday,
            cap = state.settings.battle.dailyCoinCap,
            winsToday = state.battle.winsToday,
            lossesToday = state.battle.lossesToday,
        )
        battleSession = null
        battleMeta = null
        battleAnimating = false
        battleLogText = ""
        battleLastHit = null
        refresh(announce = false)
        bumpBattle()
    }

    /** 그만두기 — 연습은 그냥 나가고, 도전 경기는 확인 뒤 패배로 정산한다 */
    fun battleForfeitPractice() {
        val b = battleSession ?: return
        if (b.tier != "practice" || battleAnimating) return
        battleSession = null
        battleMeta = null
        battleLogText = ""
        battleLastHit = null
        battleAnimating = false
        bumpBattle()
    }

    fun battleForfeitConfirm() {
        val b = battleSession ?: return
        if (battleAnimating) return
        b.result = "lose"
        b.ended = true
        b.oppPlan = null
        b.previewOppMove = null
        finishBattle()
    }

    /** 결과 화면 — 다시 도전 */
    fun battleRematch() {
        val tier = battleResult?.tier ?: battleTier
        battleResult = null
        bumpBattle()
        battleStart(tier)
    }

    /** 결과 화면 — 파티 바꾸기(로비로) */
    fun battleBackToParty() {
        val tier = battleResult?.tier ?: battleTier
        battleResult = null
        battleTier = if (tier == "practice" && !state.settings.battle.practice) "gym" else tier
        bumpBattle()
    }

    /** 배틀 기능을 끄거나 세이브를 바꿀 때 진행 중 세션 정리 */
    fun cancelBattleSession() {
        if (battleSession != null) {
            battleSession = null
            battleMeta = null
            battleLogText = ""
            battleLastHit = null
            battleAnimating = false
        }
        if (battleResult != null) battleResult = null
        bumpBattle()
    }

    private fun updateBattleSettings(patch: (BattleSettings) -> Unit, msg: String) {
        val c = state.settings.battle
        val next = BattleSettings().apply {
            enabled = c.enabled
            ticketMode = c.ticketMode
            maxTickets = c.maxTickets
            dailyCoinCap = c.dailyCoinCap
            practice = c.practice
        }
        patch(next)
        state.settings.battle = BattleSchema.makeSettings(next)
        if (!state.settings.battle.enabled) cancelBattleSession()
        refresh(announce = false)
        say(msg)
    }

    fun setBattleEnabled(on: Boolean) {
        updateBattleSettings({ it.enabled = on }, if (on) "배틀 기능을 켰어요" else "배틀 기능을 껐어요. 배지·전적은 보존됩니다")
    }

    fun setBattleTicketMode(mode: String) {
        val m = if (mode == "check") "check" else "goal"
        updateBattleSettings({ it.ticketMode = m }, if (m == "check") "도전권을 체크 1개당 1장으로 바꿨어요" else "도전권을 목표 달성 시 지급으로 바꿨어요")
    }

    fun setBattleMaxTickets(n: Int) {
        val next = maxOf(1, minOf(5, n))
        if (next == state.settings.battle.maxTickets) return
        updateBattleSettings({ it.maxTickets = next }, "하루 최대 도전권을 ${next}장으로 설정했어요")
    }

    fun setBattleDailyCoinCap(n: Int) {
        val next = maxOf(0, minOf(100, Math.round(n / 10.0).toInt() * 10))
        if (next == state.settings.battle.dailyCoinCap) return
        updateBattleSettings(
            { it.dailyCoinCap = next },
            if (next == 0) "하루 배틀 코인 상한을 0으로 — 보상 없는 재미 모드예요" else "하루 배틀 코인 상한을 ${next}🪙로 설정했어요",
        )
    }

    fun setBattlePractice(on: Boolean) {
        updateBattleSettings(
            { it.practice = on },
            if (on) "연습 모드를 허용했어요 — 로비에 연습 카드가 나타납니다" else "연습 모드를 껐어요",
        )
    }

    /* ── 설정 ─────────────────────────────────────── */

    fun setGoal(v: Int) {
        state.settings.dailyGoalCount = maxOf(0, minOf(30, v))
        refresh(announce = false)
        say(if (v > 0) "오늘 목표를 ${v}개로 설정했어요" else "오늘 목표를 체크리스트 전체로 되돌렸어요")
    }

    /** 도감 마일스톤 보너스 설정(부모님 전용) — 바꾼 뒤에는 현재 도감 이하 기준으로 다시 맞춰 소급 지급이 없다. */
    fun setDexMilestone(unit: Int, coins: Int) {
        val cfg = Shop.setDexMilestoneSettings(state, unit, coins)
        refresh(announce = false)
        say(if (cfg.coins > 0) "도감 ${cfg.unit}마리마다 +${cfg.coins} 🪙 보너스로 설정했어요" else "도감 마일스톤 보너스를 껐어요")
    }

    fun setGrowth(mode: String) {
        state.settings.growthMode = mode
        refresh(announce = false)
        say(GROWTH_HINT[mode] ?: "")
    }

    fun setSound(enabled: Boolean) {
        state.settings.soundEnabled = enabled
        persist()
    }

    fun saveRoutine(id: String?, title: String, emoji: String, deadline: String?, days: List<Int>, active: Boolean, doubleXp: Boolean) {
        if (id == null) {
            Game.addRoutine(state, title, emoji, deadline, days, active, doubleXp)
            refresh(announce = false)
            say("루틴을 추가했어요")
        } else {
            Game.updateRoutine(
                state,
                Game.RoutineUpdate(
                    id = id,
                    title = title,
                    emoji = emoji,
                    deadline = deadline,
                    setDeadline = true,
                    days = days,
                    active = active,
                    doubleXp = doubleXp,
                ),
            )
            refresh(announce = false)
            say("루틴을 저장했어요")
        }
    }

    fun deleteRoutine(id: String) {
        Game.deleteRoutine(state, id)
        refresh(announce = false)
        say("루틴을 삭제했어요")
    }

    fun toggleRoutine(id: String) {
        val r = state.routines.firstOrNull { it.id == id } ?: return
        Game.updateRoutine(state, Game.RoutineUpdate(id = id, active = !r.active))
        refresh(announce = false)
    }

    fun applyDefaultRoutines() {
        val n = Game.applyDefaultRoutines(state)
        refresh(announce = false)
        say("기본 체크리스트 ${n}개를 적용했어요")
    }

    /* ── 부모님 잠금 ───────────────────────────────── */

    fun isUnlocked(): Boolean = System.currentTimeMillis() < unlockedUntil

    fun remainingMinutes(): Int = maxOf(0, ceil((unlockedUntil - System.currentTimeMillis()) / 60000.0).toInt())

    fun isDefaultPin(): Boolean = state.security.pin == SaveState.DEFAULT_PIN

    fun unlock(pin: String): Boolean {
        if (pin != state.security.pin) return false
        unlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000
        revision++
        say("부모님 모드로 열었어요 (10분간 유지)")
        return true
    }

    fun touchParent() {
        if (isUnlocked()) {
            unlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000
            revision++
        }
    }

    fun lockNow() {
        val was = isUnlocked()
        unlockedUntil = 0
        revision++
        if (was) say("다시 잠갔어요. 부모님 메뉴는 잠겨 있습니다.")
    }

    fun changePin(a: String, b: String): String? {
        if (!SaveState.PIN_PATTERN.matches(a)) return "숫자 4자리로 정해 주세요."
        if (a != b) return "두 번 입력한 비밀번호가 달라요."
        state.security.pin = a
        state.security.pinChanged = a != SaveState.DEFAULT_PIN
        state.security.updatedAt = Util.nowIso()
        unlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000
        persist()
        return null
    }

    /** 비밀번호를 잊었을 때: 세이브는 두고 PIN만 0000으로 되돌린다. */
    fun resetPinToDefault() {
        state.security.pin = SaveState.DEFAULT_PIN
        state.security.pinChanged = false
        state.security.updatedAt = Util.nowIso()
        unlockedUntil = System.currentTimeMillis() + 10 * 60 * 1000
        persist()
        say("부모님 비밀번호를 초기값 0000으로 되돌렸어요. 바로 새 비밀번호로 바꿔 주세요.")
    }

    /* ── 세이브 내보내기·불러오기·초기화 ────────────── */

    fun exportText(): String = SaveCodec.exportText(state)

    fun exportFileName(): String = SaveStore.exportFileName()

    fun validateImport(text: String): SaveCodec.Validation {
        val raw = SaveCodec.parse(text)
            ?: return SaveCodec.Validation(false, listOf("JSON을 읽지 못했어요. 형식을 확인해 주세요."), null, null)
        return SaveCodec.validateSave(raw)
    }

    fun applyImport(normalized: SaveState) {
        val keepSecurity = state.security
        val keepSync = state.sync
        normalized.meta.activeDate = Util.dateKey()
        state = normalized
        state.security = keepSecurity
        state.sync = keepSync
        if (state.dailyLogs[state.meta.activeDate] == null) {
            state.dailyLogs[state.meta.activeDate] = Game.buildLog(state, state.meta.activeDate)
        }
        selectedDate = state.meta.activeDate
        persist()
        refresh(announce = false)
        say("세이브를 불러왔어요")
    }

    /* ── 웹뷰 모드 ↔ 네이티브 모드 세이브 ───────────── */

    /** 웹뷰 모드로 들어갈 때 웹앱 localStorage 에 넣을 세이브 JSON */
    fun saveStorageText(): String = SaveCodec.storageText(state)

    data class WebApplyResult(val applied: Boolean, val reason: String)

    /**
     * 웹뷰에서 읽은 세이브(localStorage 값)를 네이티브에 반영한다.
     * 빈 값·깨진 JSON·빈 새 세이브면 아무것도 덮어쓰지 않고 이유만 돌려준다(WebSaveBridge.decide).
     * 부모님 비밀번호·Drive 설정은 이 기기 것을 지키고, 홈 위젯도 바로 최신으로 맞춘다.
     */
    fun applyWebSave(webText: String?, announce: Boolean = false): WebApplyResult {
        val decision = WebSaveBridge.decide(webText, state)
        val incoming = decision.state
        if (!decision.apply || incoming == null) return WebApplyResult(false, decision.reason)
        state = WebSaveBridge.mergeForNative(incoming, state)
        Game.ensureTodayLog(state, state.meta.activeDate)
        selectedDate = state.meta.activeDate
        persist()
        WidgetSync.push(ctx, state)
        refresh(announce = false)
        revision++
        if (announce) say("웹 화면의 기록을 가져왔어요")
        return WebApplyResult(true, "웹뷰 세이브 적용")
    }

    fun resetAll() {
        SaveStore.clear(ctx)
        state = SaveCodec.createDefaultState()
        Game.ensureTodayLog(state, state.meta.activeDate)
        selectedDate = state.meta.activeDate
        persist()
        refresh(announce = false)
        say("처음 상태로 초기화했어요")
    }

    /* ── Google Drive 동기화 ───────────────────────── */

    data class DriveConflict(val localSaved: String?, val remoteTime: String?)

    private var driveRestoreFile: GoogleDrive.DriveFile? = null

    /** 앱을 다시 켰을 때: 이미 승인된 계정이면 조용히 토큰을 받아 Drive 최신 상태를 맞춘다. */
    private fun driveResumeOnStart() {
        if (!state.sync.enabled) return
        viewModelScope.launch {
            driveBusy = true
            try {
                DriveSync.accessToken(ctx)
                driveConnected = true
                driveCheck(interactive = false)
            } catch (e: DriveSync.ApprovalRequired) {
                driveConnected = false
                DriveSync.noteError("Google 승인이 필요해요. 설정에서 계정을 다시 연결해 주세요.")
            } catch (e: Exception) {
                driveConnected = false
                DriveSync.noteError(e.message)
            } finally {
                driveBusy = false
                revision++
            }
        }
    }

    /** 'Google 계정 연결' — 처음이면 승인 인텐트를 화면에 넘기고, 이미 승인됐으면 바로 연결한다. */
    fun driveConnect() {
        if (driveBusy) return
        driveBusy = true
        viewModelScope.launch {
            try {
                when (val r = DriveAuth.authorize(ctx)) {
                    is DriveAuth.Result.Token -> finishDriveConnect(r.accessToken)
                    is DriveAuth.Result.NeedApproval -> {
                        driveApproval = r.pendingIntent
                        say("Google 계정 승인 화면을 여는 중…")
                    }
                    is DriveAuth.Result.Failed -> say("Google 연결 실패 · ${r.message}")
                }
            } catch (e: Exception) {
                say("Google 연결 실패 · ${e.message ?: "알 수 없는 오류"}")
            } finally {
                driveBusy = false
                revision++
            }
        }
    }

    /** 승인 인텐트를 띄운 화면이 결과를 돌려준다. */
    fun onDriveApprovalResult(data: android.content.Intent?) {
        when (val r = DriveAuth.resultFromIntent(ctx, data)) {
            is DriveAuth.Result.Token -> {
                driveBusy = true
                viewModelScope.launch {
                    try {
                        finishDriveConnect(r.accessToken)
                    } catch (e: Exception) {
                        say("Google 연결 실패 · ${e.message ?: "알 수 없는 오류"}")
                    } finally {
                        driveBusy = false
                        revision++
                    }
                }
            }
            is DriveAuth.Result.NeedApproval -> say("Google 승인을 다시 시도해 주세요.")
            is DriveAuth.Result.Failed -> say("Google 연결 실패 · ${r.message}")
        }
    }

    fun consumeDriveApproval() {
        driveApproval = null
    }

    private suspend fun finishDriveConnect(accessToken: String) {
        DriveSync.adoptToken(accessToken)
        driveConnected = true
        val user = GoogleDrive.userInfo(accessToken)
        if (user == null) {
            say("Google 계정 정보를 확인하지 못했어요 · ${GoogleDrive.lastError ?: "다시 시도해 주세요"}")
            revision++
            return
        }
        /* 다른 Google 계정으로 바뀌었으면 다른 계정의 파일과 비교하지 않도록 동기화 기억을 지운다 */
        if (state.sync.user?.sub != null && state.sync.user?.sub != user.sub) {
            state.sync.lastSyncAt = null
            state.sync.driveFileId = null
            state.sync.driveModifiedTime = null
        }
        state.sync.user = user
        state.sync.enabled = true
        persistQuiet()
        say("${user.email.ifBlank { user.name }} 계정을 연결했어요")
        driveCheck(interactive = true)
    }

    /** 웹 checkDrive 와 같은 판단으로 올리기/내리기/충돌 물어보기 */
    private suspend fun driveCheck(interactive: Boolean) {
        try {
            val res = DriveSync.check(ctx, state)
            DriveSync.noteError(null)
            when (res.action) {
                DriveSyncLogic.ACT_PULL -> {
                    val payload = res.payload ?: throw DriveSync.Failed("Drive 파일을 읽지 못했어요")
                    applyDrivePayload(payload, res.file)
                    say("☁️ Drive의 최신 세이브를 받았어요")
                }
                DriveSyncLogic.ACT_UPLOAD, DriveSyncLogic.ACT_PUSH -> {
                    noteUploaded(res.file)
                    if (interactive) say("☁️ 이 기기 세이브를 Drive에 올렸어요")
                }
                DriveSyncLogic.ACT_SAME -> {
                    state.sync.driveFileId = res.file?.id ?: state.sync.driveFileId
                    state.sync.driveModifiedTime = res.file?.modifiedTime
                    persistQuiet()
                    if (interactive) say("☁️ 이미 최신 상태예요")
                }
                else -> {
                    driveConflict = DriveConflict(state.meta.savedAt, res.file?.modifiedTime)
                }
            }
        } catch (e: DriveSync.ApprovalRequired) {
            driveConnected = false
            say("Google 승인이 필요해요. 설정에서 계정을 다시 연결해 주세요.")
        } catch (e: Exception) {
            DriveSync.noteError(e.message)
            say("동기화 실패 · ${driveFail(e)}")
        } finally {
            revision++
        }
    }

    private fun noteUploaded(file: GoogleDrive.DriveFile?) {
        state.sync.driveFileId = file?.id ?: state.sync.driveFileId
        state.sync.driveModifiedTime = file?.modifiedTime
        state.sync.lastSyncAt = Util.nowIso()
        persistQuiet()
    }

    /** Drive 세이브를 이 기기에 적용 — PIN·동기화 설정은 이 기기 값을 유지한다(웹과 같은 규칙). */
    private fun applyDrivePayload(normalized: SaveState, file: GoogleDrive.DriveFile?) {
        applyingRemote = true
        try {
            applyImport(normalized)
            state.sync.driveFileId = file?.id
            state.sync.driveModifiedTime = file?.modifiedTime
            state.sync.lastSyncAt = Util.nowIso()
            DriveSync.markPushed(state)
            persistQuiet()
        } finally {
            applyingRemote = false
        }
    }

    /** '지금 백업' — 수동으로 올린다. */
    fun driveBackup() {
        if (driveBusy) return
        driveBusy = true
        viewModelScope.launch {
            try {
                val up = DriveSync.upload(ctx, state)
                noteUploaded(GoogleDrive.DriveFile(up.fileId, up.modifiedTime, null))
                DriveSync.noteError(null)
                say("☁️ Google Drive에 백업했어요")
            } catch (e: Exception) {
                say("백업 실패 · ${driveFail(e)}")
            } finally {
                driveBusy = false
                revision++
            }
        }
    }

    /** 'Drive에서 불러오기' — 먼저 확인 창을 띄우고, 확인하면 적용한다. */
    fun driveRestore() {
        if (driveBusy) return
        driveBusy = true
        viewModelScope.launch {
            try {
                val file = DriveSync.remoteFile(ctx)
                if (file == null) {
                    DriveSync.noteError(null)
                    say("Drive에 백업 파일이 아직 없어요. 먼저 백업해 주세요.")
                    return@launch
                }
                val text = DriveSync.downloadText(ctx, file.id)
                driveRestoreFile = file
                driveRestoreValidation = SaveCodec.validateSave(SaveCodec.parse(text))
                if (driveRestoreValidation?.ok != true) say("Drive 백업 파일을 읽지 못했어요") else revision++
            } catch (e: Exception) {
                say("불러오기 실패 · ${driveFail(e)}")
            } finally {
                driveBusy = false
                revision++
            }
        }
    }

    fun applyDriveRestore(normalized: SaveState) {
        val file = driveRestoreFile
        applyingRemote = true
        try {
            applyImport(normalized)
            state.sync.driveFileId = file?.id
            state.sync.driveModifiedTime = file?.modifiedTime
            state.sync.lastSyncAt = Util.nowIso()
            DriveSync.markPushed(state)
            persistQuiet()
        } finally {
            applyingRemote = false
        }
        driveRestoreValidation = null
        driveRestoreFile = null
        say("☁️ Drive 백업을 불러왔어요")
    }

    fun consumeDriveRestore() {
        driveRestoreValidation = null
        driveRestoreFile = null
    }

    /** 충돌 창에서 고른 쪽으로 맞춘다. */
    fun dismissDriveConflict() {
        driveConflict = null
        revision++
    }

    fun resolveDriveConflict(pull: Boolean) {
        driveConflict = null
        driveBusy = true
        viewModelScope.launch {
            try {
                if (pull) {
                    val file = DriveSync.remoteFile(ctx) ?: throw DriveSync.Failed("Drive 파일을 찾지 못했어요")
                    val payload = DriveSync.download(ctx, file.id)
                    applyDrivePayload(payload, file)
                    say("☁️ Drive 백업으로 맞췄어요")
                } else {
                    val up = DriveSync.upload(ctx, state)
                    noteUploaded(GoogleDrive.DriveFile(up.fileId, up.modifiedTime, null))
                    say("☁️ 이 기기 세이브로 Drive를 덮어썼어요")
                }
            } catch (e: Exception) {
                say("동기화 실패 · ${driveFail(e)}")
            } finally {
                driveBusy = false
                revision++
            }
        }
    }

    /** 연결 해제 — Google 쪽 권한도 거두고, 이 기기의 동기화 기억을 지운다(Drive 파일은 그대로). */
    fun driveDisconnect() {
        viewModelScope.launch {
            DriveSync.revokeToken()
            driveConnected = false
            state.sync.user = null
            state.sync.enabled = false
            state.sync.lastSyncAt = null
            state.sync.driveFileId = null
            state.sync.driveModifiedTime = null
            persistQuiet()
            say("Google 연결을 해제했어요. Drive에 백업한 세이브는 지워지지 않아요.")
        }
    }

    fun setDriveAutoSync(enabled: Boolean) {
        state.sync.autoSync = enabled
        persistQuiet()
        say(if (enabled) "자동 동기화를 켰어요" else "자동 동기화를 껐어요")
    }

    /** 실패 이유를 짧은 문장으로 — 승인이 필요하면 연결 상태도 같이 내린다. */
    private fun driveFail(e: Exception): String {
        if (e is DriveSync.ApprovalRequired) {
            driveConnected = false
            revision++
            return "Google 승인이 필요해요. 설정에서 계정을 다시 연결해 주세요."
        }
        DriveSync.noteError(e.message)
        return e.message ?: "알 수 없는 오류"
    }

    /** 상태가 바뀐 뒤 2.5초 조용히 기다렸다가 올린다(웹 onStateChanged 와 같은 규칙). */
    private fun scheduleAutoSync() {
        if (!state.sync.enabled || !state.sync.autoSync) return
        if (!DriveSync.hasToken()) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            delay(2500)
            if (applyingRemote || !state.sync.enabled || !state.sync.autoSync) return@launch
            if (!DriveSync.hasToken()) return@launch
            try {
                if (DriveSync.alreadyPushed(state)) return@launch
                val file = DriveSync.remoteFile(ctx)
                val remote = DriveSyncLogic.parseIso(file?.modifiedTime)
                if (file != null && remote > DriveSyncLogic.parseIso(state.sync.lastSyncAt) + DriveSyncLogic.TOLERANCE_MS) {
                    /* 다른 기기가 먼저 Drive 를 바꿌다 → 자동으로 덮지 않고 다음 확인/수동 동기화에서 물어본다 */
                    return@launch
                }
                val up = DriveSync.upload(ctx, state)
                state.sync.driveFileId = up.fileId
                state.sync.driveModifiedTime = up.modifiedTime
                state.sync.lastSyncAt = Util.nowIso()
                persistQuiet()
                revision++
            } catch (e: DriveSync.ApprovalRequired) {
                driveConnected = false
                revision++
            } catch (e: Exception) {
                DriveSync.noteError(e.message)
            }
        }
    }

    /** 설정 화면에 보여 줄 한 줄 상태 */
    fun driveStatusText(): String = DriveSyncLogic.statusText(
        enabled = state.sync.enabled,
        connected = driveConnected,
        lastSyncAt = state.sync.lastSyncAt,
        driveModifiedTime = state.sync.driveModifiedTime,
        autoSync = state.sync.autoSync,
    )

    fun driveError(): String? = DriveSync.lastError

    /* ── 화면 계산 도우미 ──────────────────────────── */

    fun dayStats(key: String = state.meta.activeDate): Game.Stats = Game.dayStats(state, key)

    fun streak(): Int = Game.streak(state)

    fun levelOf(xp: Double): Int = Game.levelOf(xp)

    /* ── 활동 기록 ─────────────────────────────────── */

    /** 최근 보관 기간(7일) 기록을 날짜별로 묶어서 보여 준다 — 부모님 잠금과 무관하게 열린다.
     *  filter: all · coin_xp · pokemon · item · battle (History.FILTERS) */
    fun historyGroups(days: Int = History.KEEP_DAYS, filter: String = "all"): List<History.DayGroup> {
        val today = state.meta.activeDate.ifEmpty { Util.dateKey() }
        return History.groupByDate(History.filter(History.recent(state, days), filter), today)
    }

    /** 필터 칩에 보여 줄 건수 */
    fun historyCount(filter: String, days: Int = History.KEEP_DAYS): Int =
        History.filter(History.recent(state, days), filter).size

    fun historyToday(): String = state.meta.activeDate.ifEmpty { Util.dateKey() }

    fun historySummary(e: HistoryEntry): String = History.summary(e)

    /** 증감(코인·XP)을 뺀 설명 — 화면은 증감을 색 뱃지로 따로 그린다 */
    fun historyNote(e: HistoryEntry): String = History.noteText(e)

    fun historyKindText(kind: String): String = History.KIND_TEXT[kind] ?: "기록"

    fun bubbleText(): String {
        val stats = Game.dayStats(state, state.meta.activeDate)
        val p = state.pokemon.current
        val xp = if (p != null) Game.liveXp(p, state.meta.activeDate, stats.xpEarned) else 0.0
        val idx = Game.stageIndexFor(xp)
        if (idx == 0) {
            val toHatch = maxOf(0.0, 30.0 - xp)
            if (stats.total == 0) return "오늘 할 일을 추가하면 알이 자라요!"
            return if (toHatch > 0) "부화까지 ${ceil(toHatch).toInt()} XP 남았어요!" else "곧 알이 깨어나요..."
        }
        val pending = stats.log?.items?.filter { it.status == LogItem.STATUS_PENDING } ?: emptyList()
        if (pending.isNotEmpty()) {
            val urgent = pending.minByOrNull { Util.minutesLeft(it.deadline ?: "23:59") }
            val left = Util.minutesLeft(urgent?.deadline ?: "23:59")
            if (urgent != null && left in 0..120) return "${urgent.title} 마감까지 ${left}분 남았어요!"
        }
        val remain = maxOf(0, stats.goal - stats.done - stats.late)
        if (remain > 0) return "오늘 목표까지 딱 ${remain}개!"
        if (stats.goalAchieved) return "오늘 목표 완료! 최고예요 ✨"
        return "오늘도 화이팅!"
    }

    fun currentXp(): Double {
        val stats = Game.dayStats(state, state.meta.activeDate)
        return state.pokemon.current?.let { Game.liveXp(it, state.meta.activeDate, stats.xpEarned) } ?: 0.0
    }

    fun routineById(id: String): Routine? = state.routines.firstOrNull { it.id == id }

    fun itemById(id: String): LogItem? = state.dailyLogs[state.meta.activeDate]?.items?.firstOrNull { it.id == id }

    fun dexEntries(): List<io.github.jeonghunkim85.pokeroutine.data.DexEntry> =
        state.pokemon.pokedex.sortedBy { it.dexNo }

    companion object {
        val GROWTH_HINT = mapOf(
            "relaxed" to "하루 최대 40 XP — 2~3일에 1마리씩 천천히 키워요.",
            "evolve" to "하루 루틴을 모두 채우면 100 XP — 하루에 1마리를 도감에 등록해요.",
            "fast" to "하루 최대 200 XP — 잘 채우면 하루에 2마리까지 등록할 수 있어요.",
        )

        /** 웹 battle-ui.js SPEED_DELAY — 이벤트 종류별 연출 지연(ms, 1배속 기준) */
        val SPEED_DELAY = mapOf(
            "move" to 420, "damage" to 780, "faint" to 700, "guard" to 900, "switch" to 520, "send" to 520,
            "skip" to 500, "wake" to 500, "residual" to 760, "heal" to 640, "boost" to 640, "ailment" to 640,
            "end" to 0, "noeffect" to 500, "miss" to 500, "fail" to 500, "nopp" to 400,
            "spend" to 300, "sp" to 380, "nosp" to 420,
        )
        private const val KEY_LEGACY_PENDING = "legacy_pending"
        val EMOJI_SET = listOf(
            "💧", "🧘", "🚿", "📖", "🧹", "💊", "🏃", "🦷", "🛏️", "🍎", "🧴", "📝", "🎧", "🌱", "☀️", "🧺", "⏰", "✏️", "📚",
        )
    }
}
