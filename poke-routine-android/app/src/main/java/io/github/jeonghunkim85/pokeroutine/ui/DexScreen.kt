package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlin.math.ceil

/**
 * 도감 — 진화 단계별로 등록된 포켓몬을 세대·등급·이로치·이름/번호로 찾아본다.
 * 웹앱 js/dex.js 와 같은 필터·표시 규칙.
 *
 * · 폰(< 600dp): 지금까지의 한 줄 필터 + 그리드 + 상세 다이얼로그 그대로.
 * · 태블릿: 넓으면(≥ 900dp) 목업처럼 왼쪽 필터 패널 · 가운데 5~6열 그리드 · 오른쪽 상세 패널,
 *   세로 태블릿이면 필터를 위에 두고 그리드만 넓히며 상세는 다이얼로그로 연다.
 */
@Composable
fun DexScreen(vm: AppViewModel, tablet: Boolean = false, wide: Boolean = false) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    var gen by remember { mutableIntStateOf(0) }
    var shinyOnly by remember { mutableStateOf(false) }
    var rarityFilter by remember { mutableStateOf("all") }
    var stageFilter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<DexEntry?>(null) }

    val all = vm.dexEntries()

    /* 등급 필터 — 배지와 같은 기준(그 진화 라인의 최종형 종)의 등급을 한 번 모아 둔다 */
    var rarityMap by remember(all.size) { mutableStateOf<Map<Int, PokeApi.Rarity>>(emptyMap()) }
    val rarityIds = remember(all.size, all.firstOrNull()?.id) {
        all.map { dexRarityId(it) }.filter { it > 0 }.distinct()
    }
    LaunchedEffect(rarityIds) {
        val known = HashMap<Int, PokeApi.Rarity>()
        for (id in rarityIds) {
            val sp = runCatching { PokeApi.species(id) }.getOrNull() ?: continue
            known[id] = sp.rarity
        }
        rarityMap = known
    }

    val shown = all.filter { e ->
        dexMatches(
            e,
            gen = gen,
            shinyOnly = shinyOnly,
            rarityFilter = rarityFilter,
            rarityKey = rarityMap[dexRarityId(e)]?.key,
            query = query,
        ) && stageMatches(e, stageFilter)
    }

    if (!tablet) {
        PhoneDexBody(
            all = all,
            shown = shown,
            gen = gen,
            shinyOnly = shinyOnly,
            rarityFilter = rarityFilter,
            query = query,
            onGen = { gen = it },
            onShiny = { shinyOnly = !shinyOnly },
            onRarity = { rarityFilter = it },
            onQuery = { query = it },
            onPick = { selected = it },
        )
    } else {
        val pick = all.firstOrNull { it.speciesId == vm.state.pokemon.current?.speciesId }
            ?: shown.firstOrNull()
        val detail = selected ?: pick
        TabletDexBody(
            vm = vm,
            shown = shown,
            all = all,
            gen = gen,
            shinyOnly = shinyOnly,
            rarityFilter = rarityFilter,
            stageFilter = stageFilter,
            query = query,
            onGen = { gen = it },
            onShiny = { shinyOnly = !shinyOnly },
            onRarity = { rarityFilter = it },
            onStage = { stageFilter = it },
            onQuery = { query = it },
            onPick = { selected = it },
            detail = detail,
            wide = wide,
        )
    }

    /* 넓은 태블릿은 오른쪽 상세 패널이 있으니 다이얼로그를 띄우지 않는다 */
    if (!(tablet && wide)) {
        selected?.let { e -> DexDetailDialog(e, onDismiss = { selected = null }) }
    }
}

/* ── 폰 화면 (v2.0.7 그대로) ─────────────────────── */

@Composable
private fun PhoneDexBody(
    all: List<DexEntry>,
    shown: List<DexEntry>,
    gen: Int,
    shinyOnly: Boolean,
    rarityFilter: String,
    query: String,
    onGen: (Int) -> Unit,
    onShiny: () -> Unit,
    onRarity: (String) -> Unit,
    onQuery: (String) -> Unit,
    onPick: (DexEntry) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("도감", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${all.size} / ${PokeApi.MAX_DEX}종 보유 · ✨ 이로치 ${all.count { it.isShiny }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SmallButton(if (shinyOnly) "✨ 이로치만" else "전체", onClick = onShiny, primary = shinyOnly)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            for (g in 0..5) {
                SmallButton(
                    text = if (g == 0) "전체" else "${g}세대",
                    onClick = { onGen(g) },
                    primary = gen == g,
                )
            }
        }
        /* 등급 필터 — 세대·이로치·검색 필터와 AND 로 함께 걸린다 */
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 2.dp).horizontalScroll(rememberScrollState()),
        ) {
            SmallButton(text = "전체 등급", onClick = { onRarity("all") }, primary = rarityFilter == "all")
            for (r in PokeApi.Rarity.entries) {
                SmallButton(text = r.label, onClick = { onRarity(r.key) }, primary = rarityFilter == r.key)
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("이름·번호 검색", fontSize = 13.sp) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        if (all.isEmpty()) {
            EmptyBox("아직 도감이 비어 있어요", "오늘 루틴을 100% 채우면 첫 포켓몬이 등록돼요.")
            return@Column
        }
        if (shown.isEmpty()) {
            EmptyBox("조건에 맞는 포켓몬이 없어요", "필터나 검색어를 바꿔 보세요.")
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(shown, key = { it.id + it.key }) { e ->
                DexCell(e) { onPick(e) }
            }
        }
    }
}

/* ── 태블릿 화면 ─────────────────────────────────── */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabletDexBody(
    vm: AppViewModel,
    all: List<DexEntry>,
    shown: List<DexEntry>,
    gen: Int,
    shinyOnly: Boolean,
    rarityFilter: String,
    stageFilter: String,
    query: String,
    onGen: (Int) -> Unit,
    onShiny: () -> Unit,
    onRarity: (String) -> Unit,
    onStage: (String) -> Unit,
    onQuery: (String) -> Unit,
    onPick: (DexEntry) -> Unit,
    detail: DexEntry?,
    wide: Boolean,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        /* 머리말 — 제목·요약 + 검색 + 이로치 토글 (목업 pagehead) */
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("도감", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${all.size} / ${PokeApi.MAX_DEX}종 보유 · ✨ 이로치 ${all.count { it.isShiny }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text("🔍 이름·번호 검색", fontSize = 12.5.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.width(if (wide) 224.dp else 190.dp),
            )
            Spacer(Modifier.width(8.dp))
            SmallButton(if (shinyOnly) "✨ 이로치만" else "✨ 이로치만", onClick = onShiny, primary = shinyOnly)
        }

        if (all.isEmpty()) {
            EmptyBox("아직 도감이 비어 있어요", "오늘 루틴을 100% 채우면 첫 포켓몬이 등록돼요.")
            return@Column
        }

        if (wide) {
            Row(
                modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(
                    modifier = Modifier
                        .width(TabletLayout.DEX_FILTER_DP.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                ) {
                    DexFilterGroup("세대") {
                        FilterChip("전체", gen == 0) { onGen(0) }
                        for (g in 1..5) FilterChip("${g}세대", gen == g) { onGen(g) }
                    }
                    Spacer(Modifier.height(14.dp))
                    DexFilterGroup("등급") {
                        FilterChip("전체 등급", rarityFilter == "all", soft = rarityFilter != "all") { onRarity("all") }
                        for (r in PokeApi.Rarity.entries) {
                            FilterChip(r.label, rarityFilter == r.key) { onRarity(r.key) }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    DexFilterGroup("단계") {
                        FilterChip("전체", stageFilter == "all", soft = stageFilter != "all") { onStage("all") }
                        FilterChip("최종 진화", stageFilter == "final") { onStage("final") }
                        FilterChip("미진화", stageFilter == "notFinal") { onStage("notFinal") }
                    }
                    Spacer(Modifier.height(14.dp))
                    DexGoalCard(vm)
                }

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val cols = TabletLayout.dexColumns(maxWidth.value.toInt())
                    if (shown.isEmpty()) {
                        EmptyBox("조건에 맞는 포켓몬이 없어요", "필터나 검색어를 바꿔 보세요.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(bottom = 20.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(shown, key = { it.id + it.key }) { e ->
                                DexCell(e, selected = detail != null && e.key == detail.key && e.id == detail.id) { onPick(e) }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .width(TabletLayout.DEX_DETAIL_DP.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (detail == null) {
                        PokeCard { EmptyBox("포켓몬을 골라 보세요", "왼쪽 그리드에서 카드를 누르면 자세히 보여 줘요.") }
                    } else {
                        DexDetailPanel(vm, detail)
                    }
                }
            }
        } else {
            /* 세로 태블릿 — 필터를 위에 펼쳐 두고 그리드를 넓게 */
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip("전체 세대", gen == 0) { onGen(0) }
                for (g in 1..5) FilterChip("${g}세대", gen == g) { onGen(g) }
                FilterChip("전체 등급", rarityFilter == "all") { onRarity("all") }
                for (r in PokeApi.Rarity.entries) FilterChip(r.label, rarityFilter == r.key) { onRarity(r.key) }
                FilterChip("최종 진화", stageFilter == "final") { onStage("final") }
                FilterChip("미진화", stageFilter == "notFinal") { onStage("notFinal") }
            }
            if (shown.isEmpty()) {
                EmptyBox("조건에 맞는 포켓몬이 없어요", "필터나 검색어를 바꿔 보세요.")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shown, key = { it.id + it.key }) { e -> DexCell(e) { onPick(e) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DexFilterGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.muted)
        Spacer(Modifier.height(7.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) { content() }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, soft: Boolean = false, onClick: () -> Unit) {
    Surface(
        color = when {
            on -> PokeColors.yellow
            soft -> Color(0xFFF7F4ED)
            else -> Color.White
        },
        shape = RoundedCornerShape(9.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            when {
                on -> PokeColors.yellow
                soft -> Color.Transparent
                else -> PokeColors.line
            },
        ),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                on -> Color(0xFF3A2A00)
                soft -> PokeColors.muted
                else -> PokeColors.ink
            },
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

/** 필터 패널 맨 아래 '오늘의 도감 목표' — 지금 키우는 포켓몬이 진화까지 얼마나 남았는지 */
@Composable
private fun DexGoalCard(vm: AppViewModel) {
    val st = vm.state
    val p = st.pokemon.current
    val xp = vm.currentXp()
    val next = Game.nextThresholdFor(xp)
    val ready = p != null && p.speciesId != null
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFFFFFDF3), Color(0xFFFFF8E6))))
            .border(1.dp, Color(0xFFF6DFAE), RoundedCornerShape(14.dp))
            .padding(10.dp),
    ) {
        Column {
            Text("🎯 오늘의 도감 목표", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep)
            Spacer(Modifier.height(4.dp))
            Text(
                if (!ready) "루틴을 30% 채우면 알이 부화해요"
                else "${Game.stageVisual(p!!)?.name ?: "포켓몬"}이 ${next.label}까지 ${maxOf(0, ceil(next.at - xp).toInt())} XP",
                fontSize = 10.5.sp,
                color = Color(0xFF8A5A08),
                lineHeight = 15.sp,
            )
        }
    }
}

/** 오른쪽 상세 패널 — 상세 카드 + 진행 + 진화 라인 + 사탕 안내 (목업 dex detail) */
@Composable
private fun DexDetailPanel(vm: AppViewModel, e: DexEntry) {
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFFFFF9EA))
                    .border(1.dp, Color(0xFFFBEED2), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                SpriteImage(
                    primary = PokeApi.showdownSprite(e.finalId, e.isShiny),
                    fallback = PokeApi.plainSprite(e.finalId, e.isShiny),
                    modifier = Modifier.size(74.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    (if (e.isShiny) "✨ " else "") + e.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${e.nature.ifEmpty { "—" }} · ${e.generation.takeIf { it > 0 } ?: Util.generationOf(e.speciesId)}세대",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(4.dp))
                DexTypePills(e.finalId.takeIf { it > 0 } ?: e.speciesId, small = true)
            }
        }
        Spacer(Modifier.height(8.dp))
        DividerLine()
        Spacer(Modifier.height(6.dp))
        LabeledRow("도감", Util.dexNoText(e.dexNo))
        Row(modifier = Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("등급", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(84.dp))
            RarityBadge(e.finalId.takeIf { it > 0 } ?: e.speciesId)
        }
        LabeledRow("단계", if (e.stageCount > 1) "${e.stage} / ${e.stageCount}단계" else "단일 진화")
        LabeledRow("기록", if (e.count > 1) "${e.count}번 등록" else "첫 등록")
        Spacer(Modifier.height(6.dp))
        DividerLine()
        Spacer(Modifier.height(6.dp))
        LabeledRow("등록일", e.firstSeenAt?.let { dayText(it) } ?: "—")
        LabeledRow("부화", e.hatchedAt?.let { dayText(it) } ?: "—")
        LabeledRow("졸업", e.graduatedAt?.let { dayText(it) } ?: "—")
        Spacer(Modifier.height(10.dp))
        Text("진화 라인", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(4.dp))
        EvolutionLine(e)
        CurrentProgressSection(vm, e)
        Spacer(Modifier.height(10.dp))
        CandyGuide(vm)
    }
}

/** 도감 상세의 종류 배지 — 타입을 못 받으면 조용히 넘어간다 */
@Composable
private fun DexTypePills(speciesId: Int, small: Boolean = false) {
    var info by remember(speciesId) { mutableStateOf<PokeApi.PokemonInfo?>(null) }
    var failed by remember(speciesId) { mutableStateOf(false) }
    LaunchedEffect(speciesId) {
        info = null
        failed = false
        val got = PokeApi.pokemonInfo(speciesId)
        if (got == null) failed = true else info = got
    }
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            failed -> Unit
            info == null -> Pill("타입…", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
            else -> for (t in info!!.types) {
                Pill(
                    PokeApi.TYPE_KO[t] ?: t,
                    bg = PokeColors.blueSoft,
                    fg = PokeColors.blue,
                )
            }
        }
    }
}

@Composable
private fun EvolutionLine(e: DexEntry) {
    val chain = if (e.names.isNotEmpty()) e.names else listOf(e.name)
    val total = maxOf(1, e.stageCount)
    val stage = e.stage.coerceIn(1, total)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        chain.forEachIndexed { i, n ->
            if (i > 0) Text(" → ", color = PokeColors.muted, fontSize = 11.5.sp)
            Text(
                n,
                fontSize = 11.5.sp,
                fontWeight = if (i == stage - 1) FontWeight.Bold else FontWeight.Normal,
                color = if (i == stage - 1) PokeColors.ink else PokeColors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/** 지금 키우는 포켓몬이면 진행도·진화까지 남은 XP 를 보여 준다 */
@Composable
private fun CurrentProgressSection(vm: AppViewModel, e: DexEntry) {
    val cur = vm.state.pokemon.current
    val isCurrent = cur != null && cur.speciesId != null && cur.speciesId == e.speciesId
    if (!isCurrent) return
    val xp = vm.currentXp()
    val next = Game.nextThresholdFor(xp)
    Spacer(Modifier.height(10.dp))
    XpBar((xp / Game.GRADUATE_XP).toFloat(), height = 10)
    Spacer(Modifier.height(4.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${Math.round(xp)} / 100 XP", fontSize = 10.5.sp, color = PokeColors.ink)
        Text("${next.label}까지 ${maxOf(0, ceil(next.at - xp).toInt())} XP", fontSize = 10.5.sp, color = PokeColors.muted)
    }
}

/** 사탕 안내 — 사탕 1개 = +25 XP, 이로치 확률 */
@Composable
private fun CandyGuide(vm: AppViewModel) {
    val candy = vm.state.bag.candy
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFFFFBF0))
            .border(1.dp, Color(0xFFF6E7C8), RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Column {
            Text("🍬 보유 사탕 ${candy}개", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A5A08))
            Spacer(Modifier.height(3.dp))
            Text(
                "사탕 1개 = +25 XP · 가방에서 쓰면 지금 키우는 포켓몬에게 바로 들어가요\n" +
                    "✨ 이로치 확률 1/32 · 빛나는 부적 1/8",
                fontSize = 10.5.sp,
                color = Color(0xFF8A5A08),
                lineHeight = 15.sp,
            )
        }
    }
}

/* ── 그리드 셀 · 상세 다이얼로그 ─────────────────── */

@Composable
private fun DexCell(e: DexEntry, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(PokeColors.card)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) PokeColors.yellowDeep else if (e.isShiny) PokeColors.yellow else PokeColors.line,
                shape,
            )
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("#${e.dexNo}", fontSize = 9.5.sp, color = PokeColors.muted)
            if (e.stageCount > 1) Text("${e.stage}단계", fontSize = 9.sp, color = PokeColors.blue)
        }
        SpriteImage(
            primary = PokeApi.showdownSprite(e.finalId, e.isShiny),
            fallback = PokeApi.plainSprite(e.finalId, e.isShiny),
            modifier = Modifier.size(64.dp),
        )
        Text(
            (if (e.isShiny) "✨ " else "") + e.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        RarityBadge(e.finalId.takeIf { it > 0 } ?: e.speciesId, small = true, modifier = Modifier.padding(top = 1.dp))
        if (e.count > 1) Text("×${e.count}", fontSize = 9.sp, color = PokeColors.muted)
    }
}

@Composable
private fun DexDetailDialog(e: DexEntry, onDismiss: () -> Unit) {
    var info by remember { mutableStateOf<PokeApi.PokemonInfo?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(e.finalId) {
        info = null
        failed = false
        val got = PokeApi.pokemonInfo(e.finalId.takeIf { it > 0 } ?: e.speciesId)
        if (got == null) failed = true else info = got
    }
    val total = maxOf(1, e.stageCount)
    val stage = e.stage.coerceIn(1, total)
    val chain = if (e.names.isNotEmpty()) e.names else listOf(e.name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (e.isShiny) "✨ " else "") + e.name, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpriteImage(
                        primary = PokeApi.showdownSprite(e.finalId, e.isShiny),
                        fallback = PokeApi.plainSprite(e.finalId, e.isShiny),
                        modifier = Modifier.size(96.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        LabeledRow("도감", Util.dexNoText(e.dexNo))
                        Row(modifier = Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("등급", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(84.dp))
                            RarityBadge(e.finalId.takeIf { it > 0 } ?: e.speciesId)
                        }
                        LabeledRow("단계", if (total > 1) "${stage} / ${total}단계" else "단일 진화")
                        LabeledRow("세대", "${e.generation.takeIf { it > 0 } ?: Util.generationOf(e.speciesId)}세대")
                        LabeledRow("성격", e.nature.ifEmpty { "—" })
                    }
                }
                Spacer(Modifier.height(6.dp))
                LabeledRow("등록일", e.firstSeenAt?.let { dayText(it) } ?: "—")
                LabeledRow("부화", e.hatchedAt?.let { dayText(it) } ?: "—")
                LabeledRow("졸업", e.graduatedAt?.let { dayText(it) } ?: "—")
                LabeledRow("기록", if (e.count > 1) "${e.count}번 등록" else "첫 등록")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        failed -> Pill("타입 정보 없음", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                        info == null -> Pill("타입 불러오는 중…", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                        else -> for (t in info!!.types) {
                            Pill(PokeApi.TYPE_KO[t] ?: t, bg = PokeColors.blueSoft, fg = PokeColors.blue)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("진화 라인", style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    chain.forEachIndexed { i, n ->
                        if (i > 0) Text(" → ", color = PokeColors.muted, fontSize = 12.sp)
                        Text(
                            n,
                            fontSize = 12.sp,
                            fontWeight = if (i == stage - 1) FontWeight.Bold else FontWeight.Normal,
                            color = if (i == stage - 1) PokeColors.ink else PokeColors.muted,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

private fun dayText(key: String): String {
    val d = Util.parseDateKey(key) ?: return key
    return "${d.year}.${Util.pad2(d.monthValue)}.${Util.pad2(d.dayOfMonth)}"
}

/* ── 필터 규칙(단위 테스트 대상) — 웹앱 js/dex.js · js/util.js dexMatches 와 같다 ── */

/** 등급을 볼 때 쓰는 종 id — 배지와 같이 그 진화 라인의 최종형 종을 기준으로 한다. */
internal fun dexRarityId(e: DexEntry): Int = if (e.finalId > 0) e.finalId else e.speciesId

/** 등급 필터: 'all' 은 모두 통과, 등급을 아직 모르면(null) 등급 필터에서는 빠진다. */
internal fun rarityMatches(rarityKey: String?, filter: String): Boolean {
    if (filter.isEmpty() || filter == "all") return true
    return rarityKey != null && rarityKey == filter
}

/**
 * 단계 필터(태블릿 도감) — 'final' 최종 진화, 'notFinal' 아직 진화할 수 있는 모습.
 * 단일 진화 라인(stageCount ≤ 1)은 최종 진화로 본다.
 */
internal fun stageMatches(e: DexEntry, filter: String): Boolean = when (filter) {
    "final" -> e.stageCount <= 1 || e.stage >= e.stageCount
    "notFinal" -> e.stageCount > 1 && e.stage < e.stageCount
    else -> true
}

/** 도감 AND 필터 — 세대 · 등급 · 이로치 · 이름/번호 검색을 모두 함께 만족해야 보인다. */
internal fun dexMatches(
    e: DexEntry,
    gen: Int,
    shinyOnly: Boolean,
    rarityFilter: String,
    rarityKey: String?,
    query: String,
): Boolean {
    if (gen != 0 && Util.generationOf(e.speciesId) != gen) return false
    if (shinyOnly && !e.isShiny) return false
    if (!rarityMatches(rarityKey, rarityFilter)) return false
    val q = query.trim()
    if (q.isEmpty()) return true
    if (e.name.contains(q, ignoreCase = true)) return true
    /* 번호는 원래 값(39)과 표기형(0039·No.0039) 모두로 찾는다 */
    val digits = q.replace("No.", "").replace("#", "").filter { it.isDigit() }
    if (digits.isEmpty()) return false
    val no = e.dexNo.toString()
    return no.contains(digits) || no.padStart(4, '0').contains(digits)
}
