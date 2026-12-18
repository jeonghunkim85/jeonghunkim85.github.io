package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 오늘 화면 — 포켓몬 스테이지 카드 + 오늘의 체크리스트.
 * 웹앱 대시보드의 stage-card · today-card 를 네이티브로 옮긴 것.
 *
 * 폰(< 600dp)은 예전 그대로 이 화면 하나를 그대로 쓴다.
 * 태블릿은 [TabletTodayHeader] + [StageCard] + [WeekAchievementCard] + [ChecklistCard] 를
 * 목업(시안 A) 배치로 조립한다(MainActivity 의 TodayTab).
 */
@Composable
fun TodayScreen(
    vm: AppViewModel,
    onShop: () -> Unit,
    onAddItem: () -> Unit,
    onItemMenu: (String) -> Unit,
    onHistory: () -> Unit = {},
    onBattle: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TodayHeader(vm, onHistory, onBattle)
        StageCard(vm, onShop)
        ChecklistCard(vm, onAddItem, onItemMenu)
    }
}

/* ── 머리말 ───────────────────────────────────────── */

@Composable
private fun TodayHeader(vm: AppViewModel, onHistory: () -> Unit, onBattle: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(Util.formatDateLong(st.meta.activeDate), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val streak = vm.streak()
                Text(
                    "🔥 ${streak}일 연속",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (streak > 0) PokeColors.orange else PokeColors.muted,
                )
                /* 헤더 🎟 도전권 칲 — 배틀 기능이 켜져 있을 때만 */
                if (vm.battleEnabled()) {
                    val ti = vm.battleTickets()
                    Pill(
                        "🎟 ${ti.remaining}",
                        bg = if (ti.remaining > 0) PokeColors.yellowSoft else Color(0xFFF3F1EC),
                        fg = if (ti.remaining > 0) PokeColors.yellowDeep else PokeColors.muted,
                    )
                }
            }
        }
        if (vm.battleEnabled()) {
            BattleEntryButton(vm, onBattle)
            Spacer(Modifier.width(5.dp))
        }
        SmallButton(text = "📜 기록", onClick = onHistory)
        Spacer(Modifier.width(6.dp))
        val unlocked = vm.isUnlocked()
        SmallButton(
            text = if (unlocked) "🔓 부모님 모드${vm.remainingMinutes().let { if (it > 0) " · ${it}분" else "" }}" else "🔒 부모님 잠금",
            onClick = { vm.lockNow() },
            primary = unlocked,
        )
    }
}

/** 오늘 화면의 ⚔️ 배틀! 진입 버튼 — 도감이 비면 알 안내로 바뀌고, 기능이 꺼지면 안 그린다 */
@Composable
private fun BattleEntryButton(vm: AppViewModel, onBattle: () -> Unit) {
    val hasDex = vm.state.pokemon.pokedex.isNotEmpty()
    val ti = vm.battleTickets()
    if (!hasDex) {
        SmallButton(text = "🥚 알 부화하면 배틀", onClick = {}, enabled = false)
    } else {
        SmallButton(text = "⚔️ 배틀!", onClick = onBattle, primary = ti.remaining > 0)
    }
}

/** 태블릿 머리말 — 목업의 pagehead(제목 + 날짜·연속 + 기록·잠금 버튼) */
@Composable
fun TabletTodayHeader(
    vm: AppViewModel,
    onHistory: () -> Unit,
    onLock: () -> Unit,
    onBattle: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val unlocked = vm.isUnlocked()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text("오늘 할 일", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Util.formatDateLong(st.meta.activeDate), style = MaterialTheme.typography.bodySmall)
                val streak = vm.streak()
                if (streak > 0) {
                    Text(" · ", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "🔥 ${streak}일 연속",
                        style = MaterialTheme.typography.bodySmall,
                        color = PokeColors.orange,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (vm.battleEnabled()) {
                    Spacer(Modifier.width(8.dp))
                    val ti = vm.battleTickets()
                    Pill(
                        "🎟 ${ti.remaining} / ${ti.cap}",
                        bg = if (ti.remaining > 0) PokeColors.yellowSoft else Color(0xFFF3F1EC),
                        fg = if (ti.remaining > 0) PokeColors.yellowDeep else PokeColors.muted,
                    )
                }
            }
        }
        if (vm.battleEnabled()) {
            BattleEntryButton(vm, onBattle)
            Spacer(Modifier.width(6.dp))
        }
        SmallButton(text = "📜 기록", onClick = onHistory)
        Spacer(Modifier.width(6.dp))
        SmallButton(
            text = if (unlocked) "🔓 부모님 모드${vm.remainingMinutes().let { if (it > 0) " · ${it}분" else "" }}" else "🔒 부모님 잠금",
            onClick = { if (unlocked) vm.lockNow() else onLock() },
            primary = unlocked,
        )
    }
}

/* ── 포켓몬 스테이지 카드 ─────────────────────────── */

/**
 * 스테이지 카드. 태블릿에서는 `onBag` 을 넘겨 아래에 상점·사탕 바로가기를 붙인다(목업 stage-actions).
 * 폰은 `onBag = null` 이라 예전과 똑같이 그려진다.
 */
@Composable
fun StageCard(
    vm: AppViewModel,
    onShop: () -> Unit,
    onBag: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val p = st.pokemon.current
    var bubble by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bubble) {
        if (bubble != null) {
            delay(2800)
            bubble = null
        }
    }

    PokeCard(modifier = modifier) {
        StageTopRow(vm, onShop)
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints {
            val wide = maxWidth >= 520.dp
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StageSprite(vm, size = 168) { bubble = vm.bubbleText() }
                    Spacer(Modifier.width(18.dp))
                    Column(modifier = Modifier.weight(1f)) { StageInfo(vm) }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StageSprite(vm, size = 132) { bubble = vm.bubbleText() }
                    Spacer(Modifier.height(8.dp))
                    StageInfo(vm)
                }
            }
        }
        if (p != null && p.speciesId == null && vm.eggPending) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("알 종을 정하는 중…", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(8.dp))
                SmallButton("다시 시도", onClick = { vm.retryEgg() })
            }
        }
        val b = bubble
        if (b != null) {
            Spacer(Modifier.height(10.dp))
            SurfaceBubble(b)
        }
        if (onBag != null) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("🛒 상점 · 🪙 ${st.coins}", onClick = onShop, modifier = Modifier.weight(1f))
                SmallButton(
                    "🍬 사탕 ${st.bag.candy}개",
                    onClick = onBag,
                    modifier = Modifier.weight(1f),
                    primary = st.bag.candy > 0,
                )
            }
        }
    }
}

@Composable
private fun SurfaceBubble(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PokeColors.yellowSoft)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = PokeColors.yellowDeep)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageTopRow(vm: AppViewModel, onShop: () -> Unit) {
    val st = vm.state
    val p = st.pokemon.current
    val xp = vm.currentXp()
    val idx = Game.stageIndexFor(xp)
    val visualIdx = if (p != null && p.speciesId != null) idx else 0
    val labels = listOf("🥚 알", "🐣 부화", "✨ 2단계", "💫 3단계")
    val visual = p?.let { Game.stageVisual(it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        /* 단계·이로치·성격·등급 칩은 좁은 화면에서 줄바꿈되도록 FlowRow 로 묶는다(웹앱 flex-wrap 과 같음) */
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Pill(labels.getOrElse(visualIdx) { labels[0] })
            if (p?.isShiny == true && visualIdx > 0) Pill("✨ 이로치", bg = PokeColors.blueSoft, fg = PokeColors.blue)
            if (p != null && visualIdx > 0) Pill(p.nature.ifEmpty { "—" }, bg = PokeColors.greenSoft, fg = PokeColors.green)
            /* 등급 배지 — 부화한 뒤(단계 ≥ 1) 지금 보이는 모습의 종 기준 */
            if (visualIdx > 0) RarityBadge(visual?.spriteId, small = true)
        }
        Surface(
            color = PokeColors.yellowSoft,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.clickable(onClick = onShop),
        ) {
            Text(
                "🛒 상점 🪙 ${st.coins}",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = PokeColors.yellowDeep,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        Pill(if (visualIdx == 0) "Lv.—" else "Lv.${vm.levelOf(xp)}", bg = Color(0xFFF3F1EC), fg = PokeColors.ink)
    }
}

@Composable
private fun StageSprite(vm: AppViewModel, size: Int, onTap: () -> Unit) {
    val st = vm.state
    val p = st.pokemon.current
    val xp = vm.currentXp()
    val visualIdx = if (p != null && p.speciesId != null) Game.stageIndexFor(xp) else 0
    val isEgg = visualIdx == 0
    val v = p?.let { Game.stageVisual(it) }
    /* 탭하면 웹앱과 같은 점프(0.55초, css @keyframes jump) — 조금 떴다 내려오며 살짝 커졌다 작아진다 */
    val scope = rememberCoroutineScope()
    val jump = remember { Animatable(0f) }
    Box(
        modifier = Modifier
            .size(size.dp)
            .graphicsLayer {
                val frame = jumpFrame(jump.value)
                translationY = frame.first.dp.toPx()
                scaleX = frame.second
                scaleY = frame.second
            }
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFFFFF9EA))
            .clickable {
                onTap()
                scope.launch {
                    jump.snapTo(0f)
                    jump.animateTo(1f, tween(durationMillis = 550, easing = CubicBezierEasing(0.3f, 1.6f, 0.5f, 1f)))
                    jump.snapTo(0f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isEgg || v == null || v.spriteId == 0) {
            EggArt(modifier = Modifier.size((size * 0.62f).dp))
        } else {
            SpriteImage(
                primary = PokeApi.showdownSprite(v.spriteId, p.isShiny),
                fallback = PokeApi.animatedSprite(v.spriteId, p.isShiny),
                modifier = Modifier.size((size * 0.86f).dp),
            )
        }
    }
}

@Composable
private fun StageInfo(vm: AppViewModel) {
    val st = vm.state
    val p = st.pokemon.current
    val stats = vm.dayStats()
    val xp = vm.currentXp()
    val idx = Game.stageIndexFor(xp)
    val visualIdx = if (p != null && p.speciesId != null) idx else 0
    val isEgg = visualIdx == 0
    val v = p?.let { Game.stageVisual(it) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            if (isEgg) "알" else (v?.name ?: "포켓몬"),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            if (isEgg) {
                if (p?.pending == true) "알이 도착했어요 · 준비 중…" else "루틴을 30% 채우면 부화해요"
            } else {
                "${p?.nature ?: ""} · ${Util.generationOf(p?.speciesId ?: 0)}세대"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        val names = v?.chainNames ?: emptyList()
        if (!isEgg && names.size >= 2) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val ci = (visualIdx - 1).coerceIn(0, names.size - 1)
                names.forEachIndexed { i, n ->
                    if (i > 0) Text(" → ", color = PokeColors.muted, fontSize = 12.sp)
                    Text(
                        n,
                        fontSize = 12.sp,
                        fontWeight = if (i == ci) FontWeight.Bold else FontWeight.Normal,
                        color = if (i == ci) PokeColors.ink else PokeColors.muted,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        XpBar((xp / Game.GRADUATE_XP).toFloat())
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${Math.round(xp)} / 100 XP", style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
            val next = Game.nextThresholdFor(xp)
            Text(
                "${next.label}까지 ${maxOf(0, ceil(next.at - xp).toInt())} XP",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (stats.total > 0) {
                "오늘 목표 ${stats.goal}개 · 체크 1개 ≈ ${Math.round(stats.per)} XP (지각 70%)" +
                    (if (stats.xpOver > 0) " · 예산보다 +${Math.round(stats.xpOver)} XP 더 벌었어요" else "")
            } else "오늘 체크리스트가 비어 있어요",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/* ── 이번 주 달성률 (태블릿) ──────────────────────── */

/**
 * 목업의 '이번 주 달성률' 미니 카드 — 월~일 막대 + ⭐ + 오늘 표시.
 * 오른쪽 '📅 월별 보기'를 누르면 월별 기록 화면으로 넘어간다.
 */
@Composable
fun WeekAchievementCard(
    vm: AppViewModel,
    onOpenMonthly: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val week = WeekStats.week(st, st.meta.activeDate)
    val maxBar = 56

    PokeCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("이번 주 달성률", style = MaterialTheme.typography.titleMedium)
                Text(week.caption, style = MaterialTheme.typography.labelSmall)
            }
            SmallButton("📅 월별 보기", onClick = onOpenMonthly)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(108.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (d in week.days) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(
                        if (d.achieved) "⭐" else "",
                        fontSize = 9.5.sp,
                        color = PokeColors.yellowDeep,
                        modifier = Modifier.height(12.dp),
                    )
                    Text(
                        d.percentText,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PokeColors.muted,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(maxOf(5, Math.round(maxBar * d.barFraction).toInt()).dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                            .background(
                                when {
                                    d.isFuture || !d.hasData -> Color(0xFFF1EDE4)
                                    d.isToday -> PokeColors.yellowSoft
                                    else -> PokeColors.greenSoft
                                },
                            )
                            .then(
                                if (d.isToday) {
                                    Modifier.border(1.5.dp, PokeColors.yellow, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                                } else Modifier,
                            ),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${d.weekdayLabel} ${d.dayOfMonth}",
                        fontSize = 10.sp,
                        fontWeight = if (d.isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (d.isToday) PokeColors.yellowDeep else PokeColors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/* ── 오늘의 체크리스트 ───────────────────────────── */

/**
 * 체크리스트 카드.
 * · 폰·세로 태블릿: `fill = false` — 지금까지처럼 카드가 내용만큼 늘어난다(바깥 스크롤).
 * · 가로 태블릿: `fill = true` — 화면 높이를 채우고 목록만 안에서 스크롤한다(목업 오른쪽 열).
 * `goalBanner = true` 면 맨 아래에 목표 보상 배너를 붙인다.
 */
@Composable
fun ChecklistCard(
    vm: AppViewModel,
    onAddItem: () -> Unit,
    onItemMenu: (String) -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    goalBanner: Boolean = false,
) {
    val rev = vm.revision
    val st = vm.state
    val day = st.meta.activeDate
    val stats = vm.dayStats()
    val log = st.dailyLogs[day]
    val items = log?.items ?: emptyList()
    var uncheckTarget by remember { mutableStateOf<LogItem?>(null) }

    if (fill) {
        Surface(
            modifier = modifier.fillMaxSize(),
            shape = RoundedCornerShape(20.dp),
            color = PokeColors.card,
            border = androidx.compose.foundation.BorderStroke(1.dp, PokeColors.line),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                ChecklistHead(stats = stats, onAddItem = onAddItem)
                Spacer(Modifier.height(10.dp))
                if (items.isEmpty()) {
                    EmptyBox("오늘 할 일이 없어요", "루틴을 추가하거나 ＋ 할 일 추가로 오늘만의 일을 넣어 보세요.")
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 6.dp),
                    ) {
                        items(items, key = { it.id }) { row ->
                            key(row.id, row.status, row.completedAt, row.xpEarned, rev) {
                                ChecklistRow(
                                    item = row,
                                    onCheck = { if (row.isChecked) uncheckTarget = row else vm.check(row.id) },
                                    onMore = { onItemMenu(row.id) },
                                )
                            }
                        }
                    }
                }
                if (goalBanner) {
                    Spacer(Modifier.height(8.dp))
                    GoalRewardBanner(stats)
                }
            }
        }
    } else {
        PokeCard(modifier = modifier) {
            ChecklistHead(stats = stats, onAddItem = onAddItem)
            Spacer(Modifier.height(10.dp))
            if (items.isEmpty()) {
                EmptyBox("오늘 할 일이 없어요", "루틴을 추가하거나 ＋ 할 일 추가로 오늘만의 일을 넣어 보세요.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in items) {
                        key(row.id, row.status, row.completedAt, row.xpEarned, rev) {
                            ChecklistRow(
                                item = row,
                                onCheck = { if (row.isChecked) uncheckTarget = row else vm.check(row.id) },
                                onMore = { onItemMenu(row.id) },
                            )
                        }
                    }
                }
            }
            if (goalBanner) {
                Spacer(Modifier.height(10.dp))
                GoalRewardBanner(stats)
            }
        }
    }

    val target = uncheckTarget
    if (target != null) {
        ConfirmDialog(
            title = "완료 취소",
            message = "‘${target.title}’ 완료를 취소할까요?\n해제하면 오늘 얻은 XP도 함께 줄어들어요.",
            confirmText = "해제",
            danger = true,
            onConfirm = { vm.check(target.id) },
            onDismiss = { uncheckTarget = null },
        )
    }
}

/** 체크리스트 머리말 — 제목·완료 요약·＋ 할 일 추가·XP 바 */
@Composable
private fun ChecklistHead(stats: Game.Stats, onAddItem: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("오늘의 체크리스트", style = MaterialTheme.typography.titleMedium)
            Text(
                if (stats.total > 0) {
                    "${stats.done + stats.late} / ${stats.total} 완료 · ${Math.round(stats.ratio * 100)}%" +
                        (if (stats.xpEarned > 0) " · +${Math.round(stats.xpEarned)} XP" else "")
                } else "오늘 할 일이 없어요",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        SmallButton("＋ 할 일 추가", onClick = onAddItem, primary = true)
    }
    Spacer(Modifier.height(10.dp))
    XpBar((stats.ratio).toFloat(), height = 8)
}

/** 목표 보상 배너 — 목업의 reward(다 채우면 +30 🪙 · 🍬 사탕 1개) */
@Composable
fun GoalRewardBanner(stats: Game.Stats) {
    val done = stats.done + stats.late
    val goal = maxOf(1, stats.goal)
    val fraction = (done.toFloat() / goal).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF8E6), Color(0xFFFFF3D6))))
            .border(1.dp, Color(0xFFF6DFAE), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "오늘 목표 ${stats.goal}개 중 ${done}개 완료 — 다 채우면 " +
                    "+${Shop.DAILY_GOAL_BONUS_COINS} 🪙 와 🍬 이상한 사탕 ${Shop.DAILY_GOAL_BONUS_CANDY}개",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF8A5A08),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Box(
                    modifier = Modifier
                        .width(88.dp)
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFFF2E2BC)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .height(7.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(PokeColors.yellow),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text("$done / ${stats.goal}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep)
            }
        }
    }
}

@Composable
private fun ChecklistRow(item: LogItem, onCheck: () -> Unit, onMore: () -> Unit) {
    val done = item.status == LogItem.STATUS_DONE
    val checked = item.isChecked
    val late = item.status == LogItem.STATUS_LATE
    val missed = item.status == LogItem.STATUS_MISSED
    val deadline = item.deadline ?: "23:59"
    val left = Util.minutesLeft(deadline)
    val pending = item.status == LogItem.STATUS_PENDING
    val urgent = pending && left in 0..30
    val overdue = pending && left < 0

    /* 상태별 배경·테두리 — 웹앱 app.css 의 .item.is-done/.is-late/.is-missed/.is-urgent 와 같은 색감 */
    val bg: Color
    val edge: Color
    when {
        done -> { bg = Color(0xFFE6F7EE); edge = Color(0xFFBBEAD2) }
        late -> { bg = Color(0xFFFFF7E6); edge = Color(0xFFF4D99A) }
        missed -> { bg = Color(0xFFFAFAFA); edge = Color(0xFFE5E5E5) }
        urgent || overdue -> { bg = Color(0xFFFFF1E6); edge = Color(0xFFFFD3AE) }
        else -> { bg = Color.White; edge = PokeColors.line }
    }
    val titleColor = when {
        done -> Color(0xFF0E7A53)
        late -> Color(0xFF92610B)
        missed -> PokeColors.muted
        else -> PokeColors.ink
    }
    val timeColor = when {
        done -> Color(0xFF0E7A53)
        late -> Color(0xFF92610B)
        else -> PokeColors.muted
    }
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, edge, shape)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CheckCircle(checked = checked, late = late, onClick = onCheck)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.emoji, fontSize = 15.sp)
                Spacer(Modifier.width(5.dp))
                Text(
                    item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (done || late) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = titleColor,
                    textDecoration = if (missed) TextDecoration.LineThrough else null,
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.doubleXp) Pill("⭐ 2배 XP", bg = PokeColors.blueSoft, fg = PokeColors.blue)
                when {
                    done -> {
                        Pill("완료", bg = Color(0xFFD1FAE5), fg = Color(0xFF065F46))
                        Text("${item.completedAt ?: ""} 완료", style = MaterialTheme.typography.labelSmall, color = timeColor)
                        if (item.isAdHoc) Pill("오늘만", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                    }
                    late -> {
                        Pill("지각", bg = PokeColors.orangeSoft, fg = PokeColors.orange)
                        Text("${item.completedAt ?: ""} 완료", style = MaterialTheme.typography.labelSmall, color = timeColor)
                        if (item.isAdHoc) Pill("오늘만", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                    }
                    missed -> {
                        Pill("미완료", bg = PokeColors.redSoft, fg = PokeColors.red)
                        Text("마감 $deadline", style = MaterialTheme.typography.labelSmall)
                    }
                    else -> {
                        Text("마감 $deadline", style = MaterialTheme.typography.labelSmall)
                        when {
                            urgent -> {
                                Pill("임박", bg = PokeColors.orangeSoft, fg = PokeColors.orange)
                                Text("${left}분 남음", style = MaterialTheme.typography.labelSmall, color = PokeColors.orange)
                            }
                            overdue -> {
                                Pill("마감 지남", bg = PokeColors.redSoft, fg = PokeColors.red)
                                Text("${Util.humanLeft(-left)} 지남", style = MaterialTheme.typography.labelSmall, color = PokeColors.red)
                            }
                            left < 360 -> Text("· ${Util.humanLeft(left)} 남음", style = MaterialTheme.typography.labelSmall)
                        }
                        if (item.isAdHoc) Pill("오늘만", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                        if (item.carryOver) Pill("이월", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(
            "+${Math.round(if (pending || missed) item.xpMax else item.xpEarned)} XP",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (done) Color(0xFF0E7A53) else if (late) Color(0xFF92610B) else PokeColors.muted,
        )
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onMore),
            contentAlignment = Alignment.Center,
        ) {
            Text("⋯", fontSize = 17.sp, color = PokeColors.muted)
        }
    }
}

/**
 * 웹앱 css `@keyframes jump`(.55s) 를 그대로 옮긴 값 — (위로 뜬 높이 dp, 확대 배율).
 * 0% → 32%(-26dp·1.06) → 62%(0·0.97) → 80%(-8dp) → 100%(0·1)
 * 값을 80% 지점에 넣지 않은 배율은 css 처럼 62%→100% 구간에서 이어서 보간한다.
 */
internal fun jumpFrame(t: Float): Pair<Float, Float> {
    val k = t.coerceIn(0f, 1f)
    val y = when {
        k <= 0.32f -> lerpF(0f, -26f, k / 0.32f)
        k <= 0.62f -> lerpF(-26f, 0f, (k - 0.32f) / 0.30f)
        k <= 0.80f -> lerpF(0f, -8f, (k - 0.62f) / 0.18f)
        else -> lerpF(-8f, 0f, (k - 0.80f) / 0.20f)
    }
    val scale = when {
        k <= 0.32f -> lerpF(1f, 1.06f, k / 0.32f)
        k <= 0.62f -> lerpF(1.06f, 0.97f, (k - 0.32f) / 0.30f)
        else -> lerpF(0.97f, 1f, (k - 0.62f) / 0.38f)
    }
    return y to scale
}

private fun lerpF(a: Float, b: Float, f: Float): Float = a + (b - a) * f.coerceIn(0f, 1f)
