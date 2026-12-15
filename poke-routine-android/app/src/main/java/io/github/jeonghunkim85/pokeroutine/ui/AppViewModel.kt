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
import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.LegacyMigration
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.SaveStore
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    var message: String? by mutableStateOf(null)
        private set

    var eventQueue: List<Game.Event> by mutableStateOf(emptyList())
        private set

    var eggPending: Boolean by mutableStateOf(false)
        private set

    private var eggBusy = false
    private var eggFailAt = 0L
    private var ticker: Job? = null
    private var eggJob: Job? = null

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
            Game.migrateDexStages(state)
            Game.reconcileProgression(state)
            Shop.reconcileCoins(state)
            persist()
            revision++
            WidgetSync.push(ctx, state)
            loading = false
            resolveEgg(force = true)
            startTicker()
            retryLegacyIfNeeded(fromLegacy)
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
                    Game.migrateDexStages(state)
                    Game.reconcileProgression(state)
                    Shop.reconcileCoins(state)
                    persist()
                    WidgetSync.push(ctx, state)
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
        Game.ensureTodayLog(state, today, carried)
        selectedDate = today
        val d = Util.parseDateKey(today) ?: java.time.LocalDate.now()
        calYear = d.year
        calMonth = d.monthValue - 1
        persist()
        return true
    }

    fun refresh(announce: Boolean = true) {
        Game.ensureTodayLog(state, state.meta.activeDate)
        Game.migrateDexStages(state)
        val events = Game.reconcileProgression(state)
        val coins = Shop.reconcileCoins(state)
        persist()
        WidgetSync.push(ctx, state)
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

    fun say(text: String) {
        message = text
        revision++
    }

    fun consumeMessage() {
        message = null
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
                val speciesId = PokeApi.pickEggSpeciesId(cur.eggTier)
                if (speciesId <= 0) throw IllegalStateException("알 종을 뽑지 못했습니다")
                val line = PokeApi.resolveLine(speciesId, rate)
                if (line == null) throw IllegalStateException("진화 라인을 불러오지 못했습니다")
                val target = state.pokemon.current
                if (target != null && target.speciesId == null) {
                    Game.applyEggSpecies(target, line.toGameLine())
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

    fun addItem(title: String, emoji: String, deadline: String?, carryOver: Boolean) {
        Game.addAdHoc(state, title, emoji, deadline, carryOver)
        refresh()
        say("“$title” 추가했어요")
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

    private fun finishRetro(key: String) {
        Game.refreshRetroLog(state, key)
        val after = state.dailyLogs[key]?.let { Game.summarize(state, it).xp } ?: 0.0
        val granted = Game.creditRetroXp(state, key, after)
        refresh()
        if (granted > 0) say("소급 반영 · +${Math.round(granted)} XP를 지금 포켓몬에게 줬어요")
        else say("과거 기록을 고쳤어요")
    }

    fun retroSet(key: String, itemId: String, status: String) {
        Game.setRetroStatus(state, key, itemId, status)
        finishRetro(key)
    }

    fun retroAll(key: String, complete: Boolean) {
        Game.setRetroAll(state, key, complete)
        finishRetro(key)
    }

    /** 기록이 아예 없는 과거 날짜를 그 요일의 고정 루틴으로 채운다. */
    fun retroFill(key: String) {
        Game.setRetroAll(state, key, true)
        finishRetro(key)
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

    /* ── 설정 ─────────────────────────────────────── */

    fun setGoal(v: Int) {
        state.settings.dailyGoalCount = maxOf(0, minOf(30, v))
        refresh(announce = false)
        say(if (v > 0) "오늘 목표를 ${v}개로 설정했어요" else "오늘 목표를 체크리스트 전체로 되돌렸어요")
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

    fun resetAll() {
        SaveStore.clear(ctx)
        state = SaveCodec.createDefaultState()
        Game.ensureTodayLog(state, state.meta.activeDate)
        selectedDate = state.meta.activeDate
        persist()
        refresh(announce = false)
        say("처음 상태로 초기화했어요")
    }

    /* ── 화면 계산 도우미 ──────────────────────────── */

    fun dayStats(key: String = state.meta.activeDate): Game.Stats = Game.dayStats(state, key)

    fun streak(): Int = Game.streak(state)

    fun levelOf(xp: Double): Int = Game.levelOf(xp)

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
        private const val KEY_LEGACY_PENDING = "legacy_pending"
        val EMOJI_SET = listOf(
            "💧", "🧘", "🚿", "📖", "🧹", "💊", "🏃", "🦷", "🛏️", "🍎", "🧴", "📝", "🎧", "🌱", "☀️", "🧺", "⏰", "✏️", "📚",
        )
    }
}
