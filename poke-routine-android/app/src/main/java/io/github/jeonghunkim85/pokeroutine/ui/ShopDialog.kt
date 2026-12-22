package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.game.Shop

/**
 * 상점 · 가방 — 코인으로 사고, 가방에서 쓰거나 구매가 100% 로 되판다.
 * 부모님 잠금 없이 아이가 직접 쓸 수 있는 화면(웹앱과 같다).
 */
@Composable
fun ShopDialog(vm: AppViewModel, initialTab: String, onDismiss: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    var tab by remember { mutableStateOf(if (initialTab == "bag") "bag" else "shop") }
    val qty = remember { mutableStateMapOf<String, Int>() }
    var confirmSell by remember { mutableStateOf<Shop.Item?>(null) }
    var confirmEgg by remember { mutableStateOf<Shop.Item?>(null) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.9f),
            shape = RoundedCornerShape(24.dp),
            color = PokeColors.card,
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🛒 상점 · 🎒 가방", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("닫기", color = PokeColors.muted) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("내 코인 ", style = MaterialTheme.typography.bodyMedium)
                    Text("🪙 ${st.coins}", fontWeight = FontWeight.Bold, color = PokeColors.yellowDeep, fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("1 XP = 1 🪙", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("🛒 상점", onClick = { tab = "shop" }, primary = tab == "shop")
                    SmallButton("🎒 가방", onClick = { tab = "bag" }, primary = tab == "bag")
                }
                Spacer(Modifier.height(10.dp))
                Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (tab == "shop") {
                        for (item in Shop.SHOP_ITEMS) {
                            val owned = item.unique && st.shinyCharm
                            val have = if (item.unique) 0 else Shop.bagCount(st, item.id)
                            val q = (qty[item.id] ?: 1).coerceIn(1, 99)
                            ShopRow(
                                item = item,
                                badge = if (have > 0) "가방 $have" else null,
                                note = if (item.unique) Shop.shinyPityLine(st) else null,
                                right = {
                                    if (item.unique) {
                                        if (owned) Pill("보유 중", bg = PokeColors.greenSoft, fg = PokeColors.green)
                                        else SmallButton("${item.price} 🪙", onClick = { vm.buy(item.id, 1) })
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            QtyBox("−") { qty[item.id] = (q - 1).coerceAtLeast(1) }
                                            Text("$q", modifier = Modifier.width(26.dp), fontSize = 13.sp)
                                            QtyBox("+") { qty[item.id] = (q + 1).coerceAtMost(99) }
                                            Spacer(Modifier.width(6.dp))
                                            SmallButton(
                                                "${item.price * q} 🪙",
                                                onClick = { vm.buy(item.id, q) },
                                                primary = st.coins >= item.price * q,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "코인은 루틴을 체크할 때 얻는 XP와 똑같이 쌓이고, 하루 목표를 100% 채우면 보너스 +30 🪙 와 🍬 이상한 사탕 1개를 더 받아요.",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    } else {
                        val bagItems = Shop.SHOP_ITEMS.filter { !it.unique && Shop.bagCount(st, it.id) > 0 }
                        if (bagItems.isEmpty()) {
                            EmptyBox("가방이 비어 있어요", "상점에서 사탕·민트·알을 사 보세요.")
                        }
                        for (item in bagItems) {
                            ShopRow(
                                item = item,
                                badge = "×${Shop.bagCount(st, item.id)}",
                                right = {
                                    Row {
                                        SmallButton("사용", onClick = {
                                            if (item.egg != null) confirmEgg = item else vm.useItem(item.id)
                                        })
                                        Spacer(Modifier.width(6.dp))
                                        SmallButton("되팔기 (+${item.price} 🪙)", onClick = { confirmSell = item })
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        ShopRow(
                            item = Shop.SHOP_ITEMS.first { it.unique },
                            badge = null,
                            desc = if (st.shinyCharm) Shop.shinyPityLine(st)
                            else "아직 없어요 · ${Shop.shinyPityLine(st)}",
                            right = {
                                if (st.shinyCharm) SmallButton("되팔기 (+400 🪙)", onClick = { confirmSell = Shop.SHOP_ITEMS.first { it.unique } })
                                else Text("미보유", style = MaterialTheme.typography.labelSmall)
                            },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    confirmSell?.let { item ->
        ConfirmDialog(
            title = "${item.name}을(를) 되팔까요?",
            message = "가방에서 1개를 팔고 ${item.price} 🪙를 돌려받아요(구매가 100% 환불).",
            confirmText = "되팔기 (+${item.price} 🪙)",
            onConfirm = { vm.sell(item.id) },
            onDismiss = { confirmSell = null },
        )
    }
    confirmEgg?.let { item ->
        val cur = st.pokemon.current
        val curName = cur?.let { if (it.stage == "egg") "알" else it.name.ifEmpty { "포켓몬" } }
        ConfirmDialog(
            title = "${item.name}을(를) 쓸까요?",
            message = (if (curName != null) "지금 키우는 $curName 을(를) 버리고 " else "") +
                "새 ${item.name}을(를) 받습니다." +
                (if (cur != null && cur.stage != "egg") " 지금까지 쌓은 XP는 사라지고, 이미 도감에 등록된 진화형은 그대로 남아요." else " 알에 쌓인 XP는 사라져요."),
            confirmText = "새 알로 바꾸기",
            onConfirm = { vm.useItem(item.id) },
            onDismiss = { confirmEgg = null },
        )
    }
}

@Composable
private fun ShopRow(
    item: Shop.Item,
    badge: String?,
    right: @Composable () -> Unit,
    desc: String = item.desc,
    note: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (item.unique) PokeColors.yellowSoft.copy(alpha = 0.4f) else Color.Transparent)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.emoji, fontSize = 24.sp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                if (badge != null) {
                    Spacer(Modifier.width(6.dp))
                    Pill(badge, bg = PokeColors.greenSoft, fg = PokeColors.green)
                }
            }
            Text(desc, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) {
                /* 빛나는 부적 카드의 이로치 천장 한 줄 — 예: 보유 중 · 천장 3 / 12 · 다음 알 12.5% */
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = PokeColors.yellowDeep,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        right()
    }
}

@Composable
private fun QtyBox(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .border(1.dp, PokeColors.line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 14.sp, color = PokeColors.ink)
    }
}
