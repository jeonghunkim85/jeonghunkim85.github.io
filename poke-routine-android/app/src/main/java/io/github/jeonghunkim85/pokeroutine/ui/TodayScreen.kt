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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.CurrentPokemon
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 오늘 화면 — 포켓몬 스테이지 카드 + 오늘의 체크리스트.
 * 웹앱 대시보드의 stage-card · today-card 를 네이티브로 옮긴 것.
 */
@Composable
fun TodayScreen(
    vm: AppViewModel,
    onShop: () -> Unit,
    onAddItem: () -> Unit,
    onItemMenu: (String) -> Unit,
    onHistory: () -> Unit = {},
) {
    /* 세이브가 바뀔 때마다 이 화면이 다시 그려지도록 revision 을 읽어 둔다 — 아래 key 에도 넣는다 */
    val rev = vm.revision
    val st = vm.state
    val day = st.meta.activeDate
    val stats = vm.dayStats()
    val p = st.pokemon.current
    val events = vm.eventQueue.isEmpty()

    var bubble by remember { mutableStateOf<String?>(null) }
    var uncheckTarget by remember { mutableStateOf<LogItem?>(null) }
    var showEggRetry by remember { mutableStateOf(false) }

    LaunchedEffect(bubble) {
        if (bubble != null) {
            delay(2800)
            bubble = null
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TodayHeader(vm, onHistory)
        PokeCard {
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
        }
        PokeCard {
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
                Spacer(Modifier.height(10.dp))
                val log = st.dailyLogs[day]
                if (log == null || log.items.isEmpty()) {
                    EmptyBox("오늘 할 일이 없어요", "루틴을 추가하거나 ＋ 할 일 추가로 오늘만의 일을 넣어 보세요.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (it in log.items) {
                            /* 상태·완료시각이 바뀔 때마다 행을 다시 그리도록 키를 잡아 둔다(체크 표시가 남아 있던 문제) */
                            key(it.id, it.status, it.completedAt, it.xpEarned, rev) {
                                ChecklistRow(
                                    item = it,
                                    onCheck = {
                                        if (it.isChecked) uncheckTarget = it else vm.check(it.id)
                                    },
                                    onMore = { onItemMenu(it.id) },
                                )
                            }
                        }
                    }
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
    if (showEggRetry) {
        showEggRetry = false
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

@Composable
private fun TodayHeader(vm: AppViewModel, onHistory: () -> Unit) {
    val st = vm.state
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(Util.formatDateLong(st.meta.activeDate), style = MaterialTheme.typography.titleMedium)
            val streak = vm.streak()
            Text(
                "🔥 ${streak}일 연속",
                style = MaterialTheme.typography.bodySmall,
                color = if (streak > 0) PokeColors.orange else PokeColors.muted,
            )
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
