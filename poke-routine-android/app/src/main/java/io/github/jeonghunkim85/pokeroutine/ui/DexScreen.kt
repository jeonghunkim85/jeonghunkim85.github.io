package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.net.PokeApi

/**
 * 도감 — 진화 단계별로 등록된 포켓몬을 세대·이로치·이름/번호로 찾아본다.
 * 웹앱 js/dex.js 와 같은 필터·표시 규칙.
 */
@Composable
fun DexScreen(vm: AppViewModel) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    var gen by remember { mutableIntStateOf(0) }
    var shinyOnly by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<DexEntry?>(null) }

    val all = vm.dexEntries()
    val shown = all.filter { e ->
        (gen == 0 || Util.generationOf(e.speciesId) == gen) &&
            (!shinyOnly || e.isShiny) &&
            (query.isBlank() || e.name.contains(query.trim(), ignoreCase = true) ||
                e.dexNo.toString().contains(query.trim().replace("#", "").replace("No.", "")))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("도감", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${all.size} / ${PokeApi.MAX_DEX}종 보유 · ✨ 이로치 ${all.count { it.isShiny }}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SmallButton(if (shinyOnly) "✨ 이로치만" else "전체", onClick = { shinyOnly = !shinyOnly }, primary = shinyOnly)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            for (g in 0..5) {
                SmallButton(
                    text = if (g == 0) "전체" else "${g}세대",
                    onClick = { gen = g },
                    primary = gen == g,
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(shown, key = { it.id + it.key }) { e ->
                DexCell(e) { selected = e }
            }
        }
    }

    selected?.let { e ->
        DexDetailDialog(e, onDismiss = { selected = null })
    }
}

@Composable
private fun DexCell(e: DexEntry, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(PokeColors.card)
            .border(1.dp, if (e.isShiny) PokeColors.yellow else PokeColors.line, RoundedCornerShape(16.dp))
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
