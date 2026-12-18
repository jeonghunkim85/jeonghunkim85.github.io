package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.data.DexEntry
import io.github.jeonghunkim85.pokeroutine.game.Battle
import io.github.jeonghunkim85.pokeroutine.game.BaseStats
import io.github.jeonghunkim85.pokeroutine.net.PokeApi

/**
 * ⚔️ 배틀 화면 (v2.1.1 · SP 기력) — 웹앱 `js/battle-ui.js` 를 Compose 로 옮긴 것.
 * 로비(난이도·파티 편성·도감 그리드) → 배틀(상대/내 패널·SP 칩·기술 4버튼·교체) → 결과(코인·배지·생존) 순.
 * 규칙·계산은 game/Battle.kt, 진행·연출 상태는 AppViewModel 이 들고 여기서는 그리기만 한다.
 */

private val TYPE_ICON = mapOf(
    "normal" to "⭐", "fire" to "🔥", "water" to "💧", "electric" to "⚡", "grass" to "🌿", "ice" to "🧊",
    "fighting" to "🥊", "poison" to "☠️", "ground" to "⛰️", "flying" to "🪽", "psychic" to "🔮", "bug" to "🐛",
    "rock" to "🪨", "ghost" to "👻", "dragon" to "🐉", "dark" to "🌑", "steel" to "⚙️", "fairy" to "✨",
)
private val TIER_ICON = mapOf("gym" to "🥊", "champion" to "👑", "practice" to "🎈")

private fun typeColors(type: String): Pair<Color, Color> = when (type) {
    "fire" -> Color(0xFFFFE7D6) to Color(0xFFC2410C)
    "water" -> Color(0xFFE0EEFF) to Color(0xFF1D4ED8)
    "electric" -> Color(0xFFFFF4C2) to Color(0xFF946200)
    "grass" -> Color(0xFFE1F5E6) to Color(0xFF1E7B45)
    "ice" -> Color(0xFFE0F5FA) to Color(0xFF0E7490)
    "fighting" -> Color(0xFFFFE4E1) to Color(0xFFB91C1C)
    "poison" -> Color(0xFFF1E3FF) to Color(0xFF7E22CE)
    "ground" -> Color(0xFFF4EADB) to Color(0xFF8A5A24)
    "flying" -> Color(0xFFE8EEFF) to Color(0xFF4F46E5)
    "psychic" -> Color(0xFFFFE1EE) to Color(0xFFBE185D)
    "bug" -> Color(0xFFEDF5D8) to Color(0xFF4D7C0F)
    "rock" -> Color(0xFFEEEADC) to Color(0xFF78613C)
    "ghost" -> Color(0xFFE9E4FA) to Color(0xFF5B21B6)
    "dragon" -> Color(0xFFE0E7FF) to Color(0xFF3730A3)
    "dark" -> Color(0xFFE7E5E4) to Color(0xFF44403C)
    "steel" -> Color(0xFFE7ECF0) to Color(0xFF475569)
    "fairy" -> Color(0xFFFFE4F1) to Color(0xFFDB2777)
    else -> Color(0xFFF3F1EC) to Color(0xFF57606A)
}

private fun rarityOfKey(key: String): PokeApi.Rarity =
    PokeApi.Rarity.entries.firstOrNull { it.key == key } ?: PokeApi.Rarity.COMMON

private fun hpPct(mon: Battle.BattleMon): Int =
    maxOf(0, minOf(100, Math.round((mon.hp.toFloat() / maxOf(1, mon.maxHp)) * 100)))

private fun statusEffectText(rec: io.github.jeonghunkim85.pokeroutine.game.MoveRec): String {
    val e = rec.e ?: return "효과 없음"
    if (e.heal != null) return "체력 ${e.heal}% 회복"
    if (e.boost != null) {
        return e.boost.entries.joinToString(" · ") { (k, v) ->
            "${Battle.STAT_KO[k] ?: k} ${if (v > 0) "↑${if (v > 1) v.toString() else ""}" else ""}".trim()
        }
    }
    if (e.ailment != null) return "${Battle.AILMENT_KO[e.ailment] ?: e.ailment} 상태"
    return "효과 없음"
}

/* ── 진입 ───────────────────────────────────────── */

@Composable
fun BattleScreen(vm: AppViewModel, onToday: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val uiRev = vm.battleUiRev
    val session = vm.battleSession
    val result = vm.battleResult
    when {
        session != null -> BattleStage(vm, session, onToday)
        result != null -> BattleResultScreen(vm, result, onToday)
        else -> BattleLobby(vm, onToday)
    }
}

/* ── 공통 조각 ──────────────────────────────────── */

@Composable
private fun TypeChip(type: String, small: Boolean = false) {
    val (bg, fg) = typeColors(type)
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            "${TYPE_ICON[type] ?: ""} ${PokeApi.TYPE_KO[type] ?: type}",
            fontSize = if (small) 9.5.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = if (small) 5.dp else 7.dp, vertical = if (small) 1.dp else 2.dp),
        )
    }
}

@Composable
private fun BattleRarityChip(key: String, small: Boolean = true) {
    val (bg, fg) = rarityColors(rarityOfKey(key))
    Surface(color = bg, shape = RoundedCornerShape(999.dp)) {
        Text(
            Battle.rarityLabel(key),
            fontSize = if (small) 9.5.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = if (small) 5.dp else 9.dp, vertical = if (small) 1.dp else 3.dp),
        )
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true) {
    val bg = when {
        !enabled -> Color(0xFFF3F1EC)
        primary -> PokeColors.yellow
        else -> Color.White
    }
    val fg = when {
        !enabled -> PokeColors.muted
        primary -> Color(0xFF3A2A00)
        else -> PokeColors.ink
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (enabled && primary) PokeColors.yellow else PokeColors.line),
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
        )
    }
}

@Composable
private fun Sprite(id: Int, shiny: Boolean, size: Int) {
    if (id <= 0) {
        EggArt(modifier = Modifier.size(size.dp))
        return
    }
    SpriteImage(
        primary = PokeApi.showdownSprite(id, shiny),
        fallback = PokeApi.animatedSprite(id, shiny),
        modifier = Modifier.size(size.dp),
    )
}

/* ── 로비 · 파티 편성 ───────────────────────────── */

@Composable
private fun BattleLobby(vm: AppViewModel, onToday: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val uiRev = vm.battleUiRev
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val sb = st.settings.battle
    val ti = vm.battleTickets()
    val cast = st.battle
    val pokedex = st.pokemon.pokedex.sortedBy { it.dexNo }
    val byKey = pokedex.associateBy { it.key }
    val partyKeys = cast.party.filter { byKey.containsKey(it) }.take(6)
    val tier = if (vm.battleTier == "practice" && !sb.practice) "gym" else vm.battleTier
    val dateKey = st.meta.activeDate
    val opps = remember(dateKey, pokedex.size) {
        mapOf(
            "gym" to Battle.pickOpponent(dateKey, "gym"),
            "champion" to Battle.pickOpponent(dateKey, "champion"),
            "practice" to Battle.pickOpponent(dateKey, "practice"),
        )
    }
    val selOpp = opps[tier]
    val selLead = selOpp?.party?.firstOrNull()
    val tablet = LocalConfiguration.current.screenWidthDp >= 600
    val cols = if (tablet) 6 else 4

    LaunchedEffect(partyKeys.joinToString(","), pokedex.size, dateKey, tier) {
        vm.ensureBattleLobbyInfo()
    }

    val filtered = pokedex.filter { e ->
        when (vm.battleDexFilter) {
            "all" -> true
            "shiny" -> e.isShiny
            else -> vm.battleRarityOf(e) == vm.battleDexFilter
        }
    }.sortedBy { it.dexNo }
    val dexRows = filtered.chunked(cols)
    val leadCount = if (tier == "champion") 6 else 3
    val starters = partyKeys.take(leadCount).mapNotNull { byKey[it] }
    val startable = if (tier == "practice") sb.practice else ti.remaining > 0
    val startLabel = when (tier) {
        "gym" -> "🏁 관장전 시작"
        "champion" -> "🏁 챔피언전 시작"
        else -> "🏁 연습 시작"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = if (tablet) 20.dp else 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        /* 헤더 */
        item {
            PokeCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("⚔️ 배틀 · 파티 편성", style = MaterialTheme.typography.titleMedium)
                        val modeText = if (ti.mode == "check") {
                            "오늘 체크 ${ti.checked}개 → 도전권 ${ti.remaining}장 남음"
                        } else {
                            "오늘 목표 ${if (ti.goalAchieved) "달성 ✓" else "미달성"} → 도전권 ${ti.remaining}장 남음"
                        }
                        Text("$dateKey · $modeText", style = MaterialTheme.typography.bodySmall)
                    }
                    Pill("🎟 ${ti.remaining} / ${ti.cap}", bg = if (ti.remaining > 0) PokeColors.yellowSoft else Color(0xFFF3F1EC), fg = if (ti.remaining > 0) PokeColors.yellowDeep else PokeColors.muted)
                    Spacer(Modifier.width(6.dp))
                    Pill("🪙 ${maxOf(0, st.coins)}")
                    Spacer(Modifier.width(6.dp))
                    SmallButton("닫기", onClick = onToday)
                }
            }
        }

        if (pokedex.isEmpty()) {
            item {
                NoticeBox("🥚 도감이 비어 있어요. 알이 부화하면 배틀할 수 있어요!", warn = false)
            }
        }
        if (pokedex.isNotEmpty() && ti.remaining <= 0 && tier != "practice") {
            val msg = if (sb.ticketMode == "check") "오늘 체크한 항목 수만큼 도전권이 생겨요! (체크 1개 = 🎟 1장)"
            else "오늘 목표를 달성하면 도전권 ${ti.cap}장이 열려요!"
            item { NoticeBox("🎟 $msg", warn = true) }
        }

        /* 난이도 카드 */
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val gymOpp = opps["gym"]?.opponent
                val champOpp = opps["champion"]?.opponent
                val pracOpp = opps["practice"]?.opponent
                val gymOwned = gymOpp?.badge != null && cast.badges.contains(gymOpp.badge)
                TierCard(
                    tier = "gym", title = "관장전 3:3",
                    sub = "관장전 3:3 · 승리 +${Battle.REWARDS["gym"]?.get("win")}🪙 · ${if (gymOwned) "배지 보유 ✓" else "첫 승리 배지"}",
                    opp = gymOpp, selected = tier == "gym", enabled = true, onClick = { vm.battleSetTier("gym") },
                )
                TierCard(
                    tier = "champion", title = "챔피언전 6:6",
                    sub = "챔피언전 6:6 · 승리 +${Battle.REWARDS["champion"]?.get("win")}🪙 · ${if (cast.trophy) "트로피 보유 ✓" else "첫 승리 트로피"}",
                    opp = champOpp, selected = tier == "champion", enabled = true, onClick = { vm.battleSetTier("champion") },
                )
                if (sb.practice) {
                    TierCard(
                        tier = "practice", title = "연습 모드 3:3",
                        sub = "도전권 0 · 보상 0 · 상대가 쓸 기술을 예고해요",
                        opp = pracOpp, selected = tier == "practice", enabled = true, onClick = { vm.battleSetTier("practice") },
                    )
                } else {
                    Surface(
                        color = Color(0xFFFAF8F3),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, PokeColors.line),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("🎈 연습 모드 — OFF", fontWeight = FontWeight.Bold, color = PokeColors.muted)
                            Text("부모님 설정에서 켜면 여기에 나타나요. 도전권 0 · 보상 0 · 상대 기술 예고.", style = MaterialTheme.typography.labelSmall)
                            Text("🔒 부모님 설정 > 배틀 > 연습 모드 허용 (기본 OFF)", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        /* 내 파티 6칸 */
        item {
            PokeCard(padding = 14) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🎯 내 파티 ${partyKeys.size} / 6", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    SmallButton("✨ 추천 자동 편성", onClick = { vm.battleRecommend() }, enabled = !vm.battleBusy, primary = true)
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0 until 6) {
                        val key = partyKeys.getOrNull(i)
                        val entry = if (key != null) byKey[key] else null
                        if (entry == null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFFFAF8F3))
                                    .border(1.dp, PokeColors.line, RoundedCornerShape(12.dp))
                                    .clickable { vm.say("아래 도감에서 포켓몬을 눌러 파티에 넣어요") }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("＋", fontSize = 16.sp, color = PokeColors.muted)
                                Spacer(Modifier.width(6.dp))
                                Text("빈 칸 — 도감에서 추가", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            PartySlotRow(
                                vm = vm, index = i, entry = entry,
                                info = vm.battleInfoOf(entry.key),
                                hint = bestHintForInfo(vm.battleInfoOf(entry.key), selLead?.types ?: emptyList()),
                                canUp = i > 0, canDown = i < partyKeys.size - 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("↕ 위에서부터 출전 순서 · 관장전 3:3은 앞 3마리, 챔피언전 6:6은 파티 전부 출전", style = MaterialTheme.typography.labelSmall)
            }
        }

        /* 도감 머리 + 필터 */
        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📖 도감에서 선택", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(6.dp))
                    Text("보유 ${pokedex.size}마리", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    val filters = listOf(
                        "all" to "전체", "common" to "일반", "uncommon" to "고급", "rare" to "희귀",
                        "legendary" to "전설", "mythical" to "환상", "shiny" to "✨ 이로치",
                    )
                    for ((v, label) in filters) {
                        val on = vm.battleDexFilter == v
                        Surface(
                            color = if (on) PokeColors.yellow else Color.White,
                            shape = RoundedCornerShape(999.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (on) PokeColors.yellow else PokeColors.line),
                            modifier = Modifier.clickable { vm.battleSetDexFilter(v) },
                        ) {
                            Text(
                                label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (on) Color(0xFF3A2A00) else PokeColors.ink,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        /* 도감 그리드 */
        if (dexRows.isEmpty()) {
            item { EmptyBox("조건에 맞는 포켓몬이 없어요.") }
        } else {
            items(dexRows.size) { rowIdx ->
                val row = dexRows[rowIdx]
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (e in row) {
                        val inParty = partyKeys.contains(e.key)
                        DexPickCard(
                            vm = vm, entry = e, inParty = inParty,
                            info = vm.battleInfoOf(e.key), rarity = vm.battleRarityOf(e),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    for (k in row.size until cols) Spacer(Modifier.weight(1f))
                }
            }
        }

        item {
            Text(
                "💡 카드를 누르면 파티에 추가/빼기 · 카드 안 숫자는 50레벨 최종 스탯(등급·성격 반영)",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        /* 하단 요약 + 시작 */
        item {
            PokeCard {
                val starterNames = starters.joinToString(" · ") { "${it.name}${if (it.isShiny) " ✨" else ""}" }.ifEmpty { "없음" }
                Text(
                    "선택 ${partyKeys.size} / 6 · ${Battle.TIER_LABEL[tier]} ${leadCount}:${leadCount} 출전: $starterNames",
                    style = MaterialTheme.typography.bodySmall,
                    color = PokeColors.ink,
                )
                val hintParts = starters.mapNotNull { e ->
                    val h = bestHintForInfo(vm.battleInfoOf(e.key), selLead?.types ?: emptyList())
                    if (h.isNotEmpty()) "${e.name} — $h" else null
                }
                if (hintParts.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "상대 ${selOpp?.opponent?.name ?: ""} 기준 — ${hintParts.joinToString(" · ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = PokeColors.yellowDeep,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (tier == "practice") "도전권 0장 · 보상 없음" else "🎟 도전권 1장 사용",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    BigButton(
                        text = if (vm.battleBusy) "준비 중…" else startLabel,
                        onClick = { vm.battleStart(tier) },
                        modifier = Modifier.width(190.dp),
                        enabled = startable && pokedex.isNotEmpty() && !vm.battleBusy,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeBox(text: String, warn: Boolean) {
    Surface(
        color = if (warn) PokeColors.orangeSoft else PokeColors.yellowSoft,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (warn) PokeColors.orange else PokeColors.yellowDeep,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun TierCard(
    tier: String,
    title: String,
    sub: String,
    opp: io.github.jeonghunkim85.pokeroutine.game.Opponent?,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) PokeColors.yellowSoft else Color.White,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp, if (selected) PokeColors.yellow else PokeColors.line),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) PokeColors.yellow else Color.White)
                    .border(1.5.dp, if (selected) PokeColors.yellow else PokeColors.line, RoundedCornerShape(999.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Text("✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3A2A00))
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("${TIER_ICON[tier] ?: ""} $title", fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = PokeColors.ink)
                Text(sub, style = MaterialTheme.typography.labelSmall)
                if (opp != null) {
                    Text(
                        "${opp.emoji} ${opp.name} — ${opp.party.joinToString(" · ") { it.name }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PokeColors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PartySlotRow(
    vm: AppViewModel,
    index: Int,
    entry: DexEntry,
    info: Battle.MonInfo?,
    hint: String,
    canUp: Boolean,
    canDown: Boolean,
) {
    val stats = info?.let { Battle.buildStats(it.stats, entry.nature.ifEmpty { "성실" }, it.rarity.ifEmpty { "common" }) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFFFFFBF0))
            .border(1.dp, PokeColors.line, shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${index + 1}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep, modifier = Modifier.width(14.dp))
        Box(
            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF9EA)),
            contentAlignment = Alignment.Center,
        ) { Sprite(entry.speciesId, entry.isShiny, 38) }
        Spacer(Modifier.width(7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${entry.name}${if (entry.isShiny) " ✨" else ""}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PokeColors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(4.dp))
                BattleRarityChip(info?.rarity ?: vm.battleRarityOf(entry))
            }
            if (info != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 2.dp)) {
                    for (t in info.types.take(2)) TypeChip(t, small = true)
                }
                val s = stats
                Text(
                    if (s != null) "❤${s.hp} ⚔${s.atk} ✦${s.spa} ⚡${s.spe}" else "정보 불러오는 중…",
                    fontSize = 10.sp,
                    color = PokeColors.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (hint.isNotEmpty()) {
                    Text(hint, fontSize = 10.sp, color = PokeColors.yellowDeep, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text("정보 불러오는 중…", style = MaterialTheme.typography.labelSmall)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                SmallButton("▲", onClick = { vm.battleMoveParty(index, -1) }, enabled = canUp)
                SmallButton("▼", onClick = { vm.battleMoveParty(index, 1) }, enabled = canDown)
            }
            Spacer(Modifier.height(3.dp))
            SmallButton("✕", onClick = { vm.battleMoveParty(index, 0) })
        }
    }
}

@Composable
private fun DexPickCard(
    vm: AppViewModel,
    entry: DexEntry,
    inParty: Boolean,
    info: Battle.MonInfo?,
    rarity: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val stats: BaseStats? = info?.let { Battle.buildStats(it.stats, entry.nature.ifEmpty { "성실" }, it.rarity.ifEmpty { "common" }) }
    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (inParty) PokeColors.yellowSoft else Color.White)
                .border(if (inParty) 2.dp else 1.dp, if (inParty) PokeColors.yellow else PokeColors.line, shape)
                .clickable { vm.battleToggleParty(entry.key) }
                .padding(horizontal = 3.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Sprite(entry.speciesId, entry.isShiny, 42)
            }
            Text(
                "${entry.name}${if (entry.isShiny) " ✨" else ""}",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = PokeColors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp),
            )
            if (info != null) {
                val t = info.types.firstOrNull()
                if (t != null) TypeChip(t, small = true)
                if (stats != null) {
                    Text(
                        "❤${stats.hp} ⚔${stats.atk}",
                        fontSize = 9.sp,
                        color = PokeColors.muted,
                        maxLines = 1,
                    )
                }
            } else {
                BattleRarityChip(rarity)
            }
        }
        if (inParty) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(17.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(PokeColors.yellow),
                contentAlignment = Alignment.Center,
            ) { Text("✓", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3A2A00)) }
        }
    }
}

/** 상대 1마리 기준 최고 기술 힌트 — 웹 bestHintForInfo */
private fun bestHintForInfo(info: Battle.MonInfo?, targetTypes: List<String>): String {
    if (info == null || targetTypes.isEmpty()) return ""
    var bestName: String? = null
    var bestRec: io.github.jeonghunkim85.pokeroutine.game.MoveRec? = null
    var bestEff = 1.0
    var bestScore = 0.0
    var bestStatus = false
    for (n in info.moves4) {
        val rec = Battle.moveMeta(n) ?: continue
        if (rec.c == "status") {
            if (bestName == null && rec.e != null) {
                bestName = n; bestRec = rec; bestEff = 1.0; bestScore = 0.5; bestStatus = true
            }
            continue
        }
        val eff = Battle.effAgainst(rec.t, targetTypes)
        val score = eff * rec.p
        if (bestName == null || bestStatus || score > bestScore) {
            bestName = n; bestRec = rec; bestEff = eff; bestScore = score; bestStatus = false
        }
    }
    val rec = bestRec ?: return ""
    val badge = Battle.effBadge(bestEff, bestStatus)
    return "${rec.k} ${badge.icon} ${badge.label}"
}

/* ── 배틀 화면 ──────────────────────────────────── */

@Composable
private fun BattleStage(vm: AppViewModel, b: Battle.Session, onToday: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val uiRev = vm.battleUiRev
    val my = Battle.activeMon(b, "my")
    val opp = Battle.activeMon(b, "opp")
    if (my == null || opp == null) return
    var switchOpen by remember { mutableStateOf(false) }
    var forfeitOpen by remember { mutableStateOf(false) }
    val meta = vm.battleMeta
    val animating = vm.battleAnimating
    val tablet = LocalConfiguration.current.screenWidthDp >= 600

    val spMy = Battle.spOf(b, "my")
    val anyUsable = my.moves.indices.any { Battle.canUseMove(b, "my", it) }
    /* 최선 기술 추천 — 연습 모드에서만, 지금 SP로 쓸 수 있는 기술 중에서 (웹 bestIdx 와 같은 점수: 기대 데미지, 효과 없음 0.001) */
    var bestIdx = -1
    if (b.tier == "practice" && anyUsable) {
        var bestScore = Double.NEGATIVE_INFINITY
        my.moves.forEachIndexed { i, slot ->
            if (slot.pp > 0 && Battle.moveSpCost(slot.n) <= spMy) {
                val rec = Battle.moveMeta(slot.n)
                val score = if (rec == null || rec.c == "status") -1.0 else {
                    val eff = Battle.effAgainst(rec.t, opp.types)
                    Battle.estimateDamage(my, opp, rec) * (if (eff > 0) 1.0 else 0.001)
                }
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }
        }
    }
    val reserve = Battle.validSwitches(b, "my")
    val previewName = if (b.tier == "practice" && b.previewOppMove != null) {
        Battle.moveMeta(b.previewOppMove!!)?.k ?: b.previewOppMove
    } else null
    val size = Battle.TIER_SIZE[b.tier] ?: 3

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 960.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (tablet) 24.dp else 12.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            /* 상단 바 */
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Pill("${TIER_ICON[b.tier] ?: ""} ${Battle.TIER_LABEL[b.tier]} · $size:$size")
                Text("${b.turn}턴", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PokeColors.ink)
                Pill(meta?.opponentName ?: "상대", bg = Color(0xFFF3F1EC), fg = PokeColors.ink)
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for ((v, label) in listOf("1" to "1×", "2" to "2×", "fast" to "빠름")) {
                        val on = vm.battleSpeed == v
                        Surface(
                            color = if (on) PokeColors.yellow else Color.White,
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (on) PokeColors.yellow else PokeColors.line),
                            modifier = Modifier.clickable { vm.battleSetSpeed(v) },
                        ) {
                            Text(
                                label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (on) Color(0xFF3A2A00) else PokeColors.muted,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                SmallButton(
                    "🏳️ 그만두기",
                    onClick = { if (b.tier == "practice") vm.battleForfeitPractice() else forfeitOpen = true },
                    enabled = !animating,
                )
            }
            Spacer(Modifier.height(8.dp))

            /* 상대 패널 */
            MonPanel(mon = opp, side = "opp", session = b, lastHit = vm.battleLastHit)

            /* 로그 */
            Spacer(Modifier.height(6.dp))
            Surface(
                color = PokeColors.yellowSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${b.turn}턴", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        vm.battleLogText.ifEmpty { "기술을 골라 주세요!" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = PokeColors.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            /* 내 패널 */
            MonPanel(mon = my, side = "my", session = b, lastHit = vm.battleLastHit)

            if (previewName != null) {
                Spacer(Modifier.height(6.dp))
                Surface(color = PokeColors.blueSoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "🎈 상대가 다음에 $previewName 을(를) 쓸 것 같아!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PokeColors.blue,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            /* SP 부족 안내 — 4개 기술 모두 쓸 수 없을 때 */
            if (!anyUsable) {
                Spacer(Modifier.height(6.dp))
                Surface(color = PokeColors.orangeSoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "⚡ SP가 부족해요 — 기본 공격(0 SP)으로 이번 턴을 넘겨요. (턴이 끝나면 SP +${Battle.SP_REGEN})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PokeColors.orange,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            /* 기술 4버튼 (+ 모두 쓸 수 없으면 기본 공격 버튼) */
            Spacer(Modifier.height(10.dp))
            val rows = my.moves.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in rows) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEachIndexed { j, slot ->
                            val idx = rows.indexOf(row) * 2 + j
                            MoveButton(
                                slot = slot, idx = idx, my = my, opp = opp,
                                sp = spMy, animating = animating, isBest = idx == bestIdx,
                                onClick = { vm.battleUseMove(idx) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (!anyUsable) {
                    BasicAttackButton(
                        animating = animating,
                        onClick = { vm.battleUseMove(-1) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            /* 교체 */
            Spacer(Modifier.height(8.dp))
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, PokeColors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = reserve.isNotEmpty() && !animating) { switchOpen = true },
            ) {
                Text(
                    "🔄 교체 · 남은 ${reserve.size}마리 · 턴을 써요 · 상대가 먼저 침",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (reserve.isNotEmpty() && !animating) PokeColors.ink else PokeColors.muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 8.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (switchOpen) {
        val reserveList = reserve.mapNotNull { idx -> b.myParty.getOrNull(idx)?.let { idx to it } }
        AlertDialog(
            onDismissRequest = { switchOpen = false },
            title = { Text("🔄 누구를 내보낼까?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "상대: ${opp.name} ${opp.types.joinToString("/") { PokeApi.TYPE_KO[it] ?: it }} · ❤ ${opp.hp}/${opp.maxHp}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    for ((idx, m) in reserveList) {
                        val best = bestMoveForMon(m, opp)
                        val shape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(Color(0xFFFFFBF0))
                                .border(1.dp, PokeColors.line, shape)
                                .clickable {
                                    switchOpen = false
                                    vm.battleSwitch(idx)
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) { Sprite(m.speciesId, m.isShiny, 38) }
                            Spacer(Modifier.width(7.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${m.name}${if (m.isShiny) " ✨" else ""}",
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = PokeColors.ink,
                                )
                                Text("❤ ${m.hp}/${m.maxHp} · ${m.types.joinToString("/") { PokeApi.TYPE_KO[it] ?: it }}", style = MaterialTheme.typography.labelSmall)
                                if (best != null) {
                                    val badge = Battle.effBadge(best.eff, best.status)
                                    Text("${best.k} → ${badge.icon} ${badge.label}", fontSize = 10.5.sp, color = PokeColors.yellowDeep)
                                }
                            }
                            Text("내보내기", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { switchOpen = false }) { Text("취소하고 기술 고르기", color = PokeColors.muted) } },
            containerColor = PokeColors.card,
        )
    }

    if (forfeitOpen) {
        ConfirmDialog(
            title = "그만둘까요?",
            message = "도전권 1장을 쓰고 나갑니다. 이 판은 패배로 기록돼요.",
            confirmText = "그만두기",
            danger = true,
            onConfirm = { vm.battleForfeitConfirm() },
            onDismiss = { forfeitOpen = false },
        )
    }
}

private data class BestMove(val k: String, val eff: Double, val status: Boolean)

private fun bestMoveForMon(mon: Battle.BattleMon, target: Battle.BattleMon): BestMove? {
    var best: BestMove? = null
    var bestScore = 0.0
    for (slot in mon.moves) {
        if (slot.pp <= 0) continue
        val rec = Battle.moveMeta(slot.n) ?: continue
        if (rec.c == "status") {
            if (best == null && rec.e != null) {
                best = BestMove(rec.k, 1.0, true)
                bestScore = 0.5
            }
            continue
        }
        val eff = Battle.effAgainst(rec.t, target.types)
        val score = eff * rec.p
        if (best == null || best.status || score > bestScore) {
            best = BestMove(rec.k, eff, false)
            bestScore = score
        }
    }
    return best
}

/** ⚡ SP(기력) 칩 — 내 쪽 `⚡ SP 3/10 · 턴당 +2` / 상대 `⚡ 상대 SP 3/10` + 10칸 게이지 (웹 spChipHTML) */
@Composable
private fun SpChip(side: String, sp: Int) {
    val isOpp = side == "opp"
    val bg = if (isOpp) Color(0xFFFFF1E8) else Color(0xFFFFF7DF)
    val edge = if (isOpp) Color(0xFFF6CDB4) else Color(0xFFF3D48A)
    val fg = if (isOpp) Color(0xFF9A3412) else Color(0xFF92400E)
    val pipOff = if (isOpp) Color(0xFFF1D3C0) else Color(0xFFEBD9A8)
    val pipOn = if (isOpp) Color(0xFFEA580C) else Color(0xFFF59E0B)
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, edge),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
        ) {
            Text(
                if (isOpp) "⚡ 상대 SP $sp/${Battle.SP_MAX}" else "⚡ SP $sp/${Battle.SP_MAX}",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = fg,
                maxLines = 1,
            )
            if (!isOpp) {
                Text(
                    " · 턴당 +${Battle.SP_REGEN}",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = fg.copy(alpha = 0.85f),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0 until Battle.SP_MAX) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (i < sp) pipOn else pipOff),
                    )
                }
            }
        }
    }
}

@Composable
private fun MonPanel(mon: Battle.BattleMon, side: String, session: Battle.Session, lastHit: AppViewModel.BattleLastHit?) {
    val isOpp = side == "opp"
    val hit = if (lastHit != null && lastHit.side == side) lastHit else null
    val party = if (isOpp) session.oppParty else session.myParty
    val activeIdx = if (isOpp) session.oppActive else session.myActive
    val pct = hpPct(mon)
    val hpColor = when {
        pct > 50 -> Color(0xFF22C55E)
        pct > 20 -> PokeColors.orange
        else -> PokeColors.red
    }
    PokeCard(padding = 12) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFFFF9EA)),
                contentAlignment = Alignment.Center,
            ) {
                Sprite(mon.speciesId, mon.isShiny, 76)
                if (hit != null) {
                    Surface(
                        color = PokeColors.red,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
                    ) {
                        Text(
                            "−${hit.amount}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isOpp) {
                        Pill("상대", bg = PokeColors.orangeSoft, fg = PokeColors.orange)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        "${mon.name}${if (mon.isShiny) " ✨" else ""}",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(4.dp))
                    BattleRarityChip(mon.rarity)
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    for (t in mon.types) TypeChip(t)
                    SpChip(side = side, sp = Battle.spOf(session, side))
                    if (!isOpp) {
                        Surface(color = PokeColors.greenSoft, shape = RoundedCornerShape(999.dp)) {
                            Text(
                                "${mon.nature} · ${Battle.natureEffectText(mon.nature)}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PokeColors.green,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        if (mon.isShiny) {
                            Surface(
                                color = if (mon.guardUsed) Color(0xFFF3F1EC) else PokeColors.blueSoft,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    if (mon.guardUsed) "✨ 반짝 수호 사용함" else "✨ 반짝 수호",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (mon.guardUsed) PokeColors.muted else PokeColors.blue,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    val st = mon.status
                    if (st != null) {
                        Surface(color = PokeColors.redSoft, shape = RoundedCornerShape(999.dp)) {
                            Text(
                                Battle.AILMENT_KO[st] ?: st,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = PokeColors.red,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(999.dp)).background(PokeColors.line),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(pct / 100f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(hpColor),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("❤ ${mon.hp} / ${mon.maxHp} ($pct%)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = PokeColors.ink)
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    /* 몬스터볼 잔여 */
                    for (i in party.indices) {
                        val m = party[i]
                        val bg = when {
                            m.fainted -> Color(0xFFD6D1C7)
                            i == activeIdx -> PokeColors.yellowDeep
                            else -> PokeColors.yellow
                        }
                        Box(
                            modifier = Modifier
                                .padding(end = 3.dp)
                                .size(11.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(bg)
                                .border(1.dp, PokeColors.ink.copy(alpha = 0.25f), RoundedCornerShape(999.dp)),
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "${if (isOpp) "상대" else "내"} ${party.count { !it.fainted }}마리 남음${if (isOpp) "" else " · ${activeIdx + 1}번"}",
                        fontSize = 10.5.sp,
                        color = PokeColors.muted,
                    )
                    Spacer(Modifier.weight(1f))
                    if (!isOpp) {
                        Text(
                            "⚔${Battle.statWithRank(mon, "atk")} ✦${Battle.statWithRank(mon, "spa")} ⚡${Battle.statWithRank(mon, "spe")}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = PokeColors.muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveButton(
    slot: Battle.MoveSlot,
    idx: Int,
    my: Battle.BattleMon,
    opp: Battle.BattleMon,
    sp: Int,
    animating: Boolean,
    isBest: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rec = Battle.moveMeta(slot.n) ?: return
    val isStatus = rec.c == "status"
    val eff = if (isStatus) 1.0 else Battle.effAgainst(rec.t, opp.types)
    val badge = Battle.effBadge(eff, status = isStatus)
    val stab = !isStatus && my.types.contains(rec.t)
    val cost = Battle.moveSpCost(rec)
    val noPp = slot.pp <= 0
    val short = !noPp && sp < cost
    val usable = !noPp && !short
    val enabled = usable && !animating
    val (bg, edge) = when (badge.key) {
        "great4", "great" -> Color(0xFFE4F5EA) to Color(0xFF2E9E5B)
        "weak" -> Color(0xFFFFEBD9) to PokeColors.orange
        "none" -> Color(0xFFF3F1EC) to Color(0xFFB8B2A7)
        "status" -> Color(0xFFF1E9FF) to Color(0xFF7C3AED)
        else -> Color.White to PokeColors.line
    }
    val shape = RoundedCornerShape(14.dp)
    val border = if (isBest) BorderStroke(2.dp, PokeColors.yellow) else BorderStroke(1.dp, edge)
    val dashed = short && !isBest
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (enabled) bg else if (short) Color(0xFFFAFAFA) else Color(0xFFF7F5F0))
            .then(
                if (dashed) Modifier.drawBehind {
                    drawRoundRect(
                        color = edge,
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    )
                } else Modifier.border(border, shape)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                badge.text,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = when (badge.key) {
                    "great4", "great" -> Color(0xFF1E7B45)
                    "weak" -> PokeColors.orange
                    "none" -> PokeColors.muted
                    "status" -> Color(0xFF6D28D9)
                    else -> PokeColors.muted
                },
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            SpCostBadge(cost)
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${TYPE_ICON[rec.t] ?: ""} ${rec.k}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = if (short) PokeColors.muted else PokeColors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isBest) {
                Spacer(Modifier.width(4.dp))
                Pill("추천", bg = PokeColors.yellow, fg = Color(0xFF3A2A00))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            buildString {
                append(if (rec.c == "physical") "물리" else if (rec.c == "special") "특수" else "변화")
                if (isStatus) append(" · ${statusEffectText(rec)}")
                else append(" · 위력 ${rec.p} · 명중 ${rec.a ?: 100}%")
            },
            fontSize = 10.5.sp,
            color = PokeColors.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (stab) {
                Surface(color = PokeColors.blueSoft, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        "자속 ×1.5",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = PokeColors.blue,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Spacer(Modifier.weight(1f))
            if (short) {
                Text(
                    "SP 부족",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = PokeColors.red,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            Text(
                "PP ${slot.pp}/${slot.maxPp}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (noPp) PokeColors.red else PokeColors.ink,
            )
        }
    }
}

/** 기술 비용 배지 — 무료(0 SP) / ⚡ N SP */
@Composable
private fun SpCostBadge(cost: Int) {
    val free = cost == 0
    Surface(
        color = if (free) Color(0xFFECFDF5) else Color(0xFFEEF2FF),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, if (free) Color(0xFFA7F3D0) else Color(0xFFC7D2FE)),
    ) {
        Text(
            if (free) "무료(0 SP)" else "⚡ $cost SP",
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (free) Color(0xFF065F46) else Color(0xFF3730A3),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** 4개 기술 모두 SP·PP가 부족할 때의 0 SP 기본 공격 버튼 (index = -1) */
@Composable
private fun BasicAttackButton(animating: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rec = Battle.moveMeta("tackle")
    val moveName = rec?.k ?: "몸통박치기"
    val power = rec?.p ?: 40
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFFF0FDF7))
            .border(1.dp, Color(0xFFA7F3D0), shape)
            .clickable(enabled = !animating, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Surface(color = Color(0xFFF3F1EC), shape = RoundedCornerShape(999.dp)) {
                Text(
                    "➖ 기본 공격",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = PokeColors.muted,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            SpCostBadge(0)
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "⚔ 기본 공격($moveName · 무료 0 SP)",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = PokeColors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "물리 · 위력 $power · 명중 100% · SP 부족 시 대체 공격",
            fontSize = 10.5.sp,
            color = PokeColors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ── 결과 화면 ──────────────────────────────────── */

/** 받침 유무에 맞는 조사 — '새싹을', '미나를' */
internal fun josa(word: String, withBatchim: String, withoutBatchim: String): String {
    val s = word.trim()
    if (s.isEmpty()) return withoutBatchim
    val ch = s[s.length - 1].code
    if (ch < 0xAC00 || ch > 0xD7A3) return withoutBatchim
    return if ((ch - 0xAC00) % 28 > 0) withBatchim else withoutBatchim
}

@Composable
private fun BattleResultScreen(vm: AppViewModel, r: AppViewModel.BattleResultView, onToday: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val uiRev = vm.battleUiRev
    val isPractice = r.tier == "practice"
    val tierSize = Battle.TIER_SIZE[r.tier] ?: 3
    val title: String = when {
        r.result == "win" && r.tier == "champion" -> "🏆 챔피언을 이겼어요!"
        r.result == "win" && r.tier == "gym" -> "🏆 ${r.opponentName}${josa(r.opponentName, "을", "를")} 이겼어요!"
        r.result == "win" -> "🏆 연습 경기 승리!"
        r.result == "draw" -> "🤝 무승부!"
        else -> "😤 아쉬워요! ${r.opponentName}${josa(r.opponentName, "이", "가")} 조금 더 강했어요."
    }
    val sub: String = when {
        r.result == "win" && r.tier == "champion" -> "내 파티가 루틴 마스터를 이겼어요!"
        r.result == "win" -> "상대 파티를 모두 쓰러뜨렸어요!"
        r.result == "draw" -> "양쪽 마지막 포켓몬이 함께 쓰러졌어요."
        else -> "다음엔 이길 수 있어요!"
    }
    val retryTicket = isPractice || Battle.ticketCount(vm.state) > 0
    val retryLabel = if (isPractice) "🔁 다시 연습" else if (retryTicket) "🔁 다시 도전 (🎟1)" else "🎟 도전권이 없어요"

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("${TIER_ICON[r.tier] ?: ""} ${Battle.TIER_LABEL[r.tier]} · $tierSize:$tierSize · ${r.turns}턴")
                Spacer(Modifier.weight(1f))
                SmallButton("✅ 오늘 할 일로", onClick = onToday)
            }
            Spacer(Modifier.height(10.dp))
            PokeCard {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    color = when (r.result) {
                        "win" -> Color(0xFF1E7B45)
                        "draw" -> PokeColors.yellowDeep
                        else -> PokeColors.orange
                    },
                )
                Text(sub, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (m in r.party) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (m.fainted) Color(0xFFFAFAFA) else Color(0xFFFFFBF0))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${if (m.isShiny) "✨ " else ""}${m.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (m.fainted) PokeColors.muted else PokeColors.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (m.fainted) "기절" else "❤${m.hp} · 끝까지",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (m.fainted) PokeColors.muted else PokeColors.green,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            /* 보상 타일 */
            if (isPractice) {
                ResultTile(title = "🎈 연습 경기", sub = "도전권 0 · 보상 0 · 기록 없음", bg = PokeColors.blueSoft, fg = PokeColors.blue)
            } else {
                val coinLine = when {
                    r.coins > 0 -> "+${r.coins} 🪙"
                    r.capped -> "오늘 상한 도달"
                    else -> "보상 없음"
                }
                ResultTile(
                    title = coinLine,
                    sub = "${if (r.result == "win") "승리 코인" else "위로 코인"} · 오늘 ${r.coinsToday} / ${r.cap} 🪙 상한",
                    bg = PokeColors.yellowSoft, fg = PokeColors.yellowDeep,
                )
                if (r.newBadge != null) {
                    ResultTile(
                        title = "🏅 ${Battle.BADGE_NAME[r.newBadge] ?: r.newBadge}",
                        sub = "첫 승리! 새 배지 획득",
                        bg = PokeColors.greenSoft, fg = PokeColors.green,
                    )
                } else if (r.newTrophy) {
                    ResultTile(title = "👑 챔피언 트로피", sub = "첫 승리! 새 트로피 획득", bg = PokeColors.greenSoft, fg = PokeColors.green)
                }
                if (r.capped) {
                    ResultTile(title = "오늘 배틀 코인을 다 받았어요", sub = "내일 다시 받을 수 있어요", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("👑 ${r.turns}턴", style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
                Text("🎯 남은 파티 ${r.survivors}마리", style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
                if (!isPractice) TextView("📊 오늘 ${r.winsToday}승 ${r.lossesToday}패")
            }
            if (r.result != "win" && !isPractice) {
                Spacer(Modifier.height(4.dp))
                Text("배지·트로피는 빼앗기지 않아요!", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(12.dp))
            BigButton(
                text = retryLabel,
                onClick = { vm.battleRematch() },
                enabled = retryTicket,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SmallButton("📖 파티 바꾸기", onClick = { vm.battleBackToParty() }, modifier = Modifier.weight(1f))
                SmallButton("✅ 오늘 할 일로", onClick = onToday, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun TextView(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
}

@Composable
private fun ResultTile(title: String, sub: String, bg: Color, fg: Color) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = fg)
            Text(sub, fontSize = 11.sp, color = fg.copy(alpha = 0.85f))
        }
    }
}

