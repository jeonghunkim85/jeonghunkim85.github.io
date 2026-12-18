package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.drive.DriveSyncLogic
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.net.PokeApi

/* ── 부모님 잠금 PIN 입력 ─────────────────────────── */
@Composable
fun PinPadDialog(
    reason: String,
    vm: AppViewModel,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit,
) {
    var buf by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var showForgot by remember { mutableStateOf(false) }

    fun submit(pin: String) {
        if (pin.length != 4) {
            msg = "숫자 4자리를 입력해 주세요."
            return
        }
        if (vm.unlock(pin)) {
            onSuccess()
            onDismiss()
        } else {
            buf = ""
            msg = "비밀번호가 달라요. 다시 입력해 주세요."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🔒 부모님 잠금", fontWeight = FontWeight.Bold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(reason, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (i in 0..3) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (i < buf.length) PokeColors.yellow else PokeColors.line),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(msg, style = MaterialTheme.typography.labelSmall, color = PokeColors.red, minLines = 1)
                Spacer(Modifier.height(8.dp))
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in 0 until 4) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (k in keys.subList(row * 3, row * 3 + 3)) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFF8F6F1))
                                        .border(1.dp, PokeColors.line, RoundedCornerShape(12.dp))
                                        .clickable {
                                            when (k) {
                                                "⌫" -> buf = buf.dropLast(1)
                                                "✓" -> submit(buf)
                                                else -> if (buf.length < 4) {
                                                    buf += k
                                                    if (buf.length == 4) submit(buf)
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(k, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (vm.isDefaultPin()) {
                    Text("처음 비밀번호는 0000이에요. 설정에서 꼭 바꿔 주세요.", style = MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick = { showForgot = !showForgot }) {
                    Text("비밀번호를 잊으셨나요?", style = MaterialTheme.typography.labelSmall, color = PokeColors.muted)
                }
                if (showForgot) {
                    Text(
                        "세이브는 그대로 두고 부모님 비밀번호만 0000으로 되돌립니다. 아이가 누르지 않도록 주의해 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = {
                        vm.resetPinToDefault()
                        onSuccess()
                        onDismiss()
                    }) {
                        Text("0000으로 되돌리기", color = PokeColors.red, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("취소", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

/* ── 고정 루틴 편집 ──────────────────────────────── */
@Composable
fun RoutineEditorDialog(vm: AppViewModel, routine: Routine?, onDismiss: () -> Unit) {
    var title by remember(routine?.id) { mutableStateOf(routine?.title ?: "") }
    var emoji by remember(routine?.id) { mutableStateOf(routine?.emoji ?: "✅") }
    var deadline by remember(routine?.id) { mutableStateOf(routine?.deadline ?: "") }
    var days by remember(routine?.id) { mutableStateOf(routine?.days?.toList() ?: listOf(0, 1, 2, 3, 4, 5, 6)) }
    var doubleXp by remember(routine?.id) { mutableStateOf(routine?.doubleXp ?: false) }
    var active by remember(routine?.id) { mutableStateOf(routine?.active ?: true) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (routine == null) "고정 루틴 추가" else "고정 루틴 수정", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("루틴 이름", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    singleLine = true,
                    placeholder = { Text("예) 샤워 끝내기", fontSize = 13.sp) },
                )
                Spacer(Modifier.height(8.dp))
                Text("아이콘", style = MaterialTheme.typography.labelSmall)
                /* 아이콘 줄은 가로 목록이다 — 세로 스크롤(바깥 Column) 안에 세로 스크롤을 겹치면
                   Compose 가 'infinity maximum height' 로 IllegalStateException 을 던져 앱이 죽는다.
                   (v2.0.7 크래시 원인) 그래서 반드시 가로 스크롤을 쓴다. */
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (em in (listOf(emoji) + AppViewModel.EMOJI_SET).distinct()) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (em == emoji) PokeColors.yellowSoft else Color(0xFFF8F6F1))
                                .border(1.dp, if (em == emoji) PokeColors.yellow else PokeColors.line, RoundedCornerShape(9.dp))
                                .clickable { emoji = em },
                            contentAlignment = Alignment.Center,
                        ) { Text(em, fontSize = 16.sp) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("마감 시각 (비우면 23:59)", style = MaterialTheme.typography.labelSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = deadline,
                        onValueChange = { v -> deadline = v.filter { it.isDigit() || it == ':' }.take(5) },
                        singleLine = true,
                        placeholder = { Text("21:30", fontSize = 13.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(120.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    SmallButton("시간 없음", onClick = { deadline = "" })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    for (t in listOf("08:00", "12:00", "18:00", "21:00", "23:59")) {
                        SmallButton(t, onClick = { deadline = t })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("반복 요일", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 0..6) {
                        val on = days.contains(i)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (on) PokeColors.yellow else Color(0xFFF8F6F1))
                                .border(1.dp, if (on) PokeColors.yellow else PokeColors.line, CircleShape)
                                .clickable { days = if (on) days - i else (days + i).sorted() },
                            contentAlignment = Alignment.Center,
                        ) { Text(Util.WEEKDAYS[i], fontSize = 12.sp) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    SmallButton("매일", onClick = { days = listOf(0, 1, 2, 3, 4, 5, 6) })
                    SmallButton("평일", onClick = { days = listOf(1, 2, 3, 4, 5) })
                    SmallButton("주말", onClick = { days = listOf(0, 6) })
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("⭐ 2배 XP", style = MaterialTheme.typography.bodyMedium)
                        Text("샤워하기처럼 어려운 항목은 체크 한 번에 두 배를 줘요", style = MaterialTheme.typography.labelSmall)
                    }
                    Switch(
                        checked = doubleXp,
                        onCheckedChange = { doubleXp = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("사용하기", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = active,
                        onCheckedChange = { active = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
                    )
                }
                error?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = PokeColors.red) }
                if (routine != null) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { confirmDelete = true }) { Text("이 루틴 삭제", color = PokeColors.red) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.trim().isEmpty()) {
                    error = "루틴 이름을 입력해 주세요."
                    return@TextButton
                }
                if (days.isEmpty()) {
                    error = "반복할 요일을 하나 이상 골라 주세요."
                    return@TextButton
                }
                val dl = deadline.trim().ifEmpty { null }
                if (dl != null && !Util.isTimeString(dl)) {
                    error = "마감 시각은 21:30 처럼 HH:MM 으로 적어 주세요."
                    return@TextButton
                }
                vm.saveRoutine(routine?.id, title, emoji, dl, days, active, doubleXp)
                onDismiss()
            }) { Text(if (routine == null) "추가" else "저장", color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )

    if (confirmDelete && routine != null) {
        ConfirmDialog(
            title = "루틴을 삭제할까요?",
            message = "“${routine.title}” 루틴이 사라집니다. 지난 기록은 그대로 남아요.",
            confirmText = "삭제",
            danger = true,
            onConfirm = {
                vm.deleteRoutine(routine.id)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/* ── 오늘만 할 일 추가 ───────────────────────────── */
@Composable
fun AddItemDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var emoji by remember { mutableStateOf("📌") }
    var deadline by remember { mutableStateOf("") }
    var carryOver by remember { mutableStateOf(false) }
    var doubleXp by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("오늘만 할 일 추가", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("오늘 체크리스트에만 들어가요. 내일로 넘기려면 아래를 켜세요.", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    singleLine = true,
                    placeholder = { Text("예) 스쿼트 20개", fontSize = 13.sp) },
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    for (em in (listOf("📌") + AppViewModel.EMOJI_SET).distinct()) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (em == emoji) PokeColors.yellowSoft else Color(0xFFF8F6F1))
                                .border(1.dp, if (em == emoji) PokeColors.yellow else PokeColors.line, RoundedCornerShape(9.dp))
                                .clickable { emoji = em },
                            contentAlignment = Alignment.Center,
                        ) { Text(em, fontSize = 15.sp) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("마감 시각 (비우면 23:59)", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(
                    value = deadline,
                    onValueChange = { v -> deadline = v.filter { it.isDigit() || it == ':' }.take(5) },
                    singleLine = true,
                    placeholder = { Text("18:00", fontSize = 13.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(140.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    for (t in listOf("08:00", "12:00", "18:00", "21:00", "23:59")) {
                        SmallButton(t, onClick = { deadline = t })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("⭐ 2배 XP", style = MaterialTheme.typography.bodyMedium)
                        Text("어려운 일이면 체크 한 번에 두 배를 줘요", style = MaterialTheme.typography.labelSmall)
                    }
                    Switch(
                        checked = doubleXp,
                        onCheckedChange = { doubleXp = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text("못 하면 내일로 넘기기", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = carryOver,
                        onCheckedChange = { carryOver = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
                    )
                }
                error?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = PokeColors.red) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (title.trim().isEmpty()) {
                    error = "할 일 이름을 입력해 주세요."
                    return@TextButton
                }
                val dl = deadline.trim().ifEmpty { null }
                if (dl != null && !Util.isTimeString(dl)) {
                    error = "마감 시각은 18:00 처럼 HH:MM 으로 적어 주세요."
                    return@TextButton
                }
                vm.addItem(title, emoji, dl, carryOver, doubleXp)
                onDismiss()
            }) { Text("추가", color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

/* ── 항목 메뉴 ───────────────────────────────────── */
@Composable
fun ItemMenuDialog(vm: AppViewModel, item: LogItem, onEditRoutine: (Routine) -> Unit, onDismiss: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    val routine = item.routineId?.let { vm.routineById(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "${if (item.deadline != null) "마감 ${item.deadline}" else "마감 23:59"} · ${if (item.routineId != null) "고정 루틴" else "오늘만 할 일"}",
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.height(10.dp))
                if (routine != null) {
                    SmallButton("✏️ 고정 루틴 수정", onClick = {
                        onDismiss()
                        onEditRoutine(routine)
                    }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                }
                SmallButton("🗑 오늘 목록에서 삭제", onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
    if (confirmDelete) {
        ConfirmDialog(
            title = "이 항목을 삭제할까요?",
            message = "“${item.title}” 항목이 오늘 목록에서 빠집니다. 고정 루틴은 그대로 남아요.",
            confirmText = "삭제",
            danger = true,
            onConfirm = {
                vm.removeItem(item.id)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/* ── 부화·진화·졸업 연출 ─────────────────────────── */
@Composable
fun EventDialog(event: Game.Event, onDismiss: () -> Unit) {
    val title = when (event.type) {
        "hatch" -> "🐣 알이 부화했어요!"
        "evolve" -> "✨ 진화했어요!"
        else -> "🎓 도감에 등록했어요!"
    }
    val subtitle = when (event.type) {
        "hatch" -> "${event.pokemon.name}이(가) 태어났어요 · 성격 ${event.pokemon.nature}"
        "evolve" -> "${event.pokemon.name}(으)로 진화했어요"
        else -> "${event.pokemon.name} 졸업! 새 알이 놓였어요"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                SpriteImage(
                    primary = PokeApi.showdownSprite(event.pokemon.spriteId, event.pokemon.isShiny),
                    fallback = PokeApi.animatedSprite(event.pokemon.spriteId, event.pokemon.isShiny),
                    modifier = Modifier.size(140.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Text(
                    "${Util.dexNoText(event.pokemon.dexNo)} · ${event.pokemon.generation}세대 · ${Math.round(event.xp)} XP",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("확인", color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold) } },
        containerColor = PokeColors.card,
    )
}

/* ── 세이브 불러오기 미리보기 ────────────────────── */
@Composable
fun ImportPreviewDialog(
    validation: SaveCodec.Validation,
    vm: AppViewModel,
    onDismiss: () -> Unit,
    title: String = "이 세이브로 불러올까요?",
    confirmText: String = "불러오기",
    onConfirm: ((SaveState) -> Unit)? = null,
) {
    val s = validation.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (validation.ok) title else "불러올 수 없어요", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                if (!validation.ok) {
                    for (e in validation.errors) Text("· $e", style = MaterialTheme.typography.bodySmall, color = PokeColors.red)
                    Spacer(Modifier.height(6.dp))
                    Text("파일이 포켓루틴 세이브인지 확인해 주세요.", style = MaterialTheme.typography.labelSmall)
                } else if (s != null) {
                    LabeledRow("포켓몬", "${s.pokemon}마리")
                    LabeledRow("기록", "${s.days}일치 (${s.dateRange})")
                    LabeledRow("루틴", "${s.routines}개 · 항목 ${s.items}개")
                    LabeledRow("현재", if (s.hasCurrent) "있음" else "없음")
                    LabeledRow("코인·가방", "🪙 ${s.coins} · 아이템 ${s.bagItems}개${if (s.shinyCharm) " · ✨ 부적" else ""}")
                    LabeledRow("배틀", "파티 ${s.battleParty}마리 · 배지 ${s.battleBadges}개")
                    LabeledRow("스키마", "v${s.version}")
                    Spacer(Modifier.height(6.dp))
                    Text("지금 기기에 저장된 데이터를 이 세이브로 덮어씁니다.", style = MaterialTheme.typography.labelSmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (validation.ok && validation.normalized != null) {
                    if (onConfirm != null) onConfirm.invoke(validation.normalized) else vm.applyImport(validation.normalized)
                }
                onDismiss()
            }, enabled = validation.ok) {
                Text(confirmText, color = if (validation.ok) PokeColors.yellowDeep else PokeColors.muted, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

/* ── Drive 동기화 충돌 — 어느 쪽을 남길지 고른다 ─────── */
@Composable
fun DriveConflictDialog(
    c: AppViewModel.DriveConflict,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("동기화 충돌", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "이 기기(${DriveSyncLogic.fmtTime(c.localSaved)})와 Drive(${DriveSyncLogic.fmtTime(c.remoteTime)})에 서로 다른 최근 저장이 있어요. 어느 쪽을 남길까요?",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(6.dp))
                Text("Drive로 맞추면 이 기기의 최근 체크·기록이 사라집니다.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onPull) { Text("Drive 백업으로 맞추기", color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("나중에", color = PokeColors.muted) }
                TextButton(onClick = onPush) { Text("이 기기 세이브로 덮어쓰기", color = PokeColors.blue) }
            }
        },
        containerColor = PokeColors.card,
    )
}

/* ── 상점에서 쓰는 짧은 안내(알 종 결정 대기) ───────── */
@Composable
fun PendingPendingDialog(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("잠시만요") },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("확인", color = PokeColors.yellowDeep) } },
        containerColor = PokeColors.card,
    )
}
