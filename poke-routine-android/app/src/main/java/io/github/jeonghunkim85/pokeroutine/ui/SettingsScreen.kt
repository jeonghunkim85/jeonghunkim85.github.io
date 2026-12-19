package io.github.jeonghunkim85.pokeroutine.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeonghunkim85.pokeroutine.BuildConfig
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.Settings
import io.github.jeonghunkim85.pokeroutine.data.Util
import io.github.jeonghunkim85.pokeroutine.drive.GoogleDrive
import io.github.jeonghunkim85.pokeroutine.game.Battle
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.game.Shop
import kotlinx.coroutines.delay

/**
 * 부모님 전용 설정 카드(성장·배틀·고정 루틴·Drive 동기화·세이브)를 보여 줄지 — v2.1.3.
 * 웹앱의 `.view-settings.is-locked .parent-only { display:none }` 과 같은 규칙으로, 잠금이 풀렸을 때만 보인다.
 * 잠금 상태에서는 부모님 잠금 카드·화면 모드 전환·정보만 보인다.
 */
internal fun showParentSettings(unlocked: Boolean): Boolean = unlocked

/**
 * 설정 — 화면 모드(네이티브/웹뷰)·성장 속도·목표, 고정 루틴, 부모님 잠금, 세이브, Drive 동기화 상태.
 * 부모님 영역은 잠금이 풀려 있을 때만 보이고 바꿀 수 있다(v2.1.3).
 *
 * 태블릿 넓은 화면(`wide = true`)에서는 카드를 두 열로 나눠 폭을 살린다.
 */
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    requireParent: (String, () -> Unit) -> Unit,
    onUnlock: () -> Unit,
    onAddRoutine: () -> Unit,
    onEditRoutine: (Routine) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onReset: () -> Unit,
    onDriveConnect: () -> Unit,
    onDriveDisconnect: () -> Unit,
    onDriveBackup: () -> Unit,
    onDriveRestore: () -> Unit,
    onDriveAutoSync: (Boolean) -> Unit,
    screenMode: ScreenMode = ScreenMode.NATIVE,
    onScreenMode: (ScreenMode) -> Unit = {},
    wide: Boolean = false,
) {
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.revision
    val st = vm.state
    val ctx = LocalContext.current
    /* 잠금은 10분 뒤 저절로 풀린다 — 화면을 켜 둔 채로도 시간이 지나면 부모님 설정이 사라지도록 주기적으로 다시 판단한다 */
    var clock by remember { mutableIntStateOf(0) }
    val unlocked = remember(rev, clock) { vm.isUnlocked() }
    LaunchedEffect(unlocked) {
        while (unlocked) {
            delay(5_000)
            clock++
        }
    }
    var showPinChange by remember { mutableStateOf(false) }
    var showDriveHelp by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text("설정", style = MaterialTheme.typography.titleLarge)
        Text("화면 모드 · 성장 속도 · 루틴 · 세이브 관리", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))

        val pin: @Composable () -> Unit = {
            PinCard(
                vm = vm,
                unlocked = unlocked,
                onUnlock = onUnlock,
                requireParent = requireParent,
                onChangePin = { showPinChange = true },
            )
        }
        val mode: @Composable () -> Unit = {
            ScreenModeCard(mode = screenMode, onMode = onScreenMode)
        }
        val growth: @Composable () -> Unit = {
            GrowthCard(vm, requireParent)
        }
        val battle: @Composable () -> Unit = {
            BattleCard(vm, requireParent)
        }
        val routines: @Composable () -> Unit = {
            RoutineCard(vm, unlocked, requireParent, onAddRoutine, onEditRoutine)
        }
        val drive: @Composable () -> Unit = {
            DriveCard(
                vm = vm,
                requireParent = requireParent,
                onDriveConnect = onDriveConnect,
                onDriveDisconnect = onDriveDisconnect,
                onDriveBackup = onDriveBackup,
                onDriveRestore = onDriveRestore,
                onDriveAutoSync = onDriveAutoSync,
                showHelp = { showDriveHelp = true },
            )
        }
        val save: @Composable () -> Unit = {
            SaveCard(requireParent, onExport, onImport, onReset)
        }
        val info: @Composable () -> Unit = {
            InfoCard(vm, ctx)
        }

        /* v2.1.3 — 부모님 잠금을 해제했을 때만 부모님 전용 카드를 그린다(웹앱 .parent-only 와 같은 규칙).
           잠금 상태: 부모님 잠금 카드 + 화면 모드(웹뷰 전환) + 정보(버전·릴리스 링크)만. */
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    pin(); mode()
                    if (showParentSettings(unlocked)) { growth(); battle(); save() }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (showParentSettings(unlocked)) { routines(); drive() }
                    info()
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                pin(); mode()
                if (showParentSettings(unlocked)) { growth(); battle(); routines(); drive(); save() }
                info()
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showPinChange) {
        PinChangeDialog(vm) { showPinChange = false }
    }
    if (showDriveHelp) {
        DriveHelpDialog { showDriveHelp = false }
    }
}

/** 화면 모드 — 네이티브 화면과 웹앱 화면(웹뷰) 중에서 고른다. 부모님 잠금 없이 바꿀 수 있는 표시 설정. */
@Composable
private fun ScreenModeCard(mode: ScreenMode, onMode: (ScreenMode) -> Unit) {
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("화면 모드", modifier = Modifier.weight(1f))
            Pill(
                mode.label,
                bg = if (mode == ScreenMode.WEB) PokeColors.blueSoft else PokeColors.yellowSoft,
                fg = if (mode == ScreenMode.WEB) PokeColors.blue else PokeColors.yellowDeep,
            )
        }
        Text(
            "네이티브 화면과 웹앱 화면(웹뷰) 중에서 고를 수 있어요. 어느 쪽을 골라도 코인·도감·오늘 루틴은 " +
                "같은 세이브로 그대로 이어집니다.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("📱 네이티브 모드", onClick = { onMode(ScreenMode.NATIVE) }, primary = mode == ScreenMode.NATIVE)
            SmallButton("🌐 웹뷰 모드", onClick = { onMode(ScreenMode.WEB) }, primary = mode == ScreenMode.WEB)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "웹뷰 모드에서는 웹 화면의 **⚙️ 설정 → 「📱 네이티브 모드로 전환」** 버튼이나 휴대폰 뒤로 가기로 돌아옵니다. " +
                "화면을 바꿀 때 세이브를 서로 주고받아 기록이 끊기지 않아요.",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/**
 * ⚔️ 배틀 설정 (부모님 전용) — 웹앱 settings.js renderBattleBlock 과 같은 항목·기본값.
 * 기능 ON/OFF · 도전권 지급 방식(목표 달성 시/체크 1개당) · 하루 최대 도전권 1~5 · 코인 상한 0~100(10단위) · 연습 모드(기본 OFF).
 */
@Composable
private fun BattleCard(vm: AppViewModel, requireParent: (String, () -> Unit) -> Unit) {
    val st = vm.state
    val sb = st.settings.battle
    val ti = Battle.ticketInfo(st)
    val msg = "배틀 설정은 부모님만 바꿀 수 있어요."
    val switchColors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow)
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("⚔️ 배틀 설정", modifier = Modifier.weight(1f))
            Pill(
                if (sb.enabled) "켜짐" else "꺼짐",
                bg = if (sb.enabled) PokeColors.greenSoft else Color(0xFFF3F1EC),
                fg = if (sb.enabled) PokeColors.green else PokeColors.muted,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("배틀 기능", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "끄면 탭·버튼·기록 표시가 모두 사라지고 진행 중인 배틀은 종료돼요. 이미 얻은 배지·전적은 그대로 보존됩니다.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = sb.enabled,
                onCheckedChange = { on -> requireParent(msg) { vm.setBattleEnabled(on) } },
                colors = switchColors,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text("도전권 지급 방식", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("목표 달성 시", onClick = {
                requireParent(msg) { vm.setBattleTicketMode("goal") }
            }, primary = sb.ticketMode != "check")
            SmallButton("체크 1개당", onClick = {
                requireParent(msg) { vm.setBattleTicketMode("check") }
            }, primary = sb.ticketMode == "check")
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (sb.ticketMode == "check") "오늘 체크한 항목 1개마다 도전권 1장 (하루 최대 ${sb.maxTickets}장) · 지금 체크 ${ti.checked}개"
            else "오늘 목표를 달성하면 도전권 ${sb.maxTickets}장이 열리고, 체크를 해제해 미달성이 되면 회수해요(이미 쓴 장은 제외).",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(10.dp))

        /* 하루 최대 도전권 1~5 */
        Text("하루 최대 도전권", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("−", onClick = { requireParent(msg) { vm.setBattleMaxTickets(sb.maxTickets - 1) } }, enabled = sb.maxTickets > 1)
            Text("${sb.maxTickets}장", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(48.dp))
            SmallButton("＋", onClick = { requireParent(msg) { vm.setBattleMaxTickets(sb.maxTickets + 1) } }, enabled = sb.maxTickets < 5)
            Text("1 ~ 5장 · 기본 2장(한 판 2~4분)", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))

        /* 하루 배틀 코인 상한 0~100 (10단위) */
        Text("하루 배틀 코인 상한", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("−", onClick = { requireParent(msg) { vm.setBattleDailyCoinCap(sb.dailyCoinCap - 10) } }, enabled = sb.dailyCoinCap > 0)
            Text("${sb.dailyCoinCap}🪙", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(60.dp))
            SmallButton("＋", onClick = { requireParent(msg) { vm.setBattleDailyCoinCap(sb.dailyCoinCap + 10) } }, enabled = sb.dailyCoinCap < 100)
            Text("0 ~ 100🪙 (10 단위) · 0이면 보상 없는 재미 모드", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))

        /* 연습 모드 허용 — 기본 OFF */
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("연습 모드 허용", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(5.dp))
                    Pill("기본 OFF", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                }
                Text(
                    "켜면 로비에 “🎈 연습 3:3 · 도전권 0 · 보상 0 · 기술 예고”가 나타나요. 필요할 때만 부모님이 켜요.",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = sb.practice,
                onCheckedChange = { on -> requireParent(msg) { vm.setBattlePractice(on) } },
                colors = switchColors,
            )
        }
        Spacer(Modifier.height(8.dp))

        /* 오늘 상태 한 줄 */
        val b = st.battle
        val badges = b.badges.mapNotNull { Battle.BADGE_ICON[it] }.joinToString("").ifEmpty { "없음" }
        Text(
            if (!sb.enabled) "배틀 기능이 꺼져 있어요 · 배지·전적은 보존됩니다"
            else "오늘 상태: 🎟 ${ti.remaining} / ${ti.cap} 남음 · 배틀 코인 ${b.coinsToday} / ${sb.dailyCoinCap}🪙 · 승리 ${b.winsToday} · 패배 ${b.lossesToday} · 배지 $badges${if (b.trophy) " + 👑 트로피" else ""} · 파티 ${b.party.size} / 6",
            style = MaterialTheme.typography.labelSmall,
            color = PokeColors.ink,
        )
    }
}

@Composable
private fun PinCard(
    vm: AppViewModel,
    unlocked: Boolean,
    onUnlock: () -> Unit,
    requireParent: (String, () -> Unit) -> Unit,
    onChangePin: () -> Unit,
) {
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (unlocked) "🔓 부모님 모드" + (vm.remainingMinutes().let { if (it > 0) " · ${it}분 남음" else "" }) else "🔒 부모님 잠금",
                style = MaterialTheme.typography.titleMedium,
                color = if (unlocked) PokeColors.green else PokeColors.ink,
            )
            Spacer(Modifier.weight(1f))
            if (vm.isDefaultPin()) Pill("초기 비밀번호 0000", bg = PokeColors.orangeSoft, fg = PokeColors.orange)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "루틴·성장 설정·세이브는 부모님만 바꿀 수 있어요. 아이는 오늘 체크리스트를 잠금 없이 자유롭게 체크할 수 있습니다.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (unlocked) "🔒 지금 잠그기" else "🔓 잠금 해제", onClick = {
                if (unlocked) vm.lockNow() else onUnlock()
            }, primary = !unlocked)
            SmallButton("🔑 비밀번호 변경", onClick = {
                if (unlocked) onChangePin()
                else requireParent("비밀번호를 바꾸려면 먼저 잠금을 풀어 주세요.") { onChangePin() }
            })
        }
    }
}

@Composable
private fun GrowthCard(vm: AppViewModel, requireParent: (String, () -> Unit) -> Unit) {
    val st = vm.state
    PokeCard {
        SectionTitle("성장 설정")
        GoalField(vm, requireParent)
        Spacer(Modifier.height(10.dp))
        Text("성장 속도", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((mode, label) in listOf("relaxed" to "여유롭게", "evolve" to "하루 1마리", "fast" to "빠르게")) {
                SmallButton(label, onClick = {
                    requireParent("성장 설정은 부모님만 바꿀 수 있어요.") { vm.setGrowth(mode) }
                }, primary = st.settings.growthMode == mode)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(AppViewModel.GROWTH_HINT[st.settings.growthMode] ?: "", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(4.dp))
        DexMilestoneField(vm, requireParent)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("효과음", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = st.settings.soundEnabled,
                onCheckedChange = { vm.setSound(it) },
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
            )
        }
    }
}

@Composable
private fun DexMilestoneField(vm: AppViewModel, requireParent: (String, () -> Unit) -> Unit) {
    val st = vm.state
    val cfg = Shop.dexMilestoneConfig(st)
    val msg = "도감 마일스톤 보너스 설정은 부모님만 바꿀 수 있어요."
    var unitText by remember(st.settings.dexMilestoneUnit) { mutableStateOf(st.settings.dexMilestoneUnit.toString()) }
    var coinsText by remember(st.settings.dexMilestoneCoins) { mutableStateOf(st.settings.dexMilestoneCoins.toString()) }
    Column {
        Text("도감 마일스톤 보너스", style = MaterialTheme.typography.bodyMedium)
        Text("도감이 이 마리 수만큼 늘 때마다(10·20·30…) 보너스 코인을 줘요. 코인 0이면 꺼져요.", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = unitText,
                onValueChange = { v ->
                    val digits = v.filter { it.isDigit() }.take(3)
                    unitText = digits
                    val n = digits.toIntOrNull()
                    if (n != null && n in Settings.DEX_MILESTONE_UNIT_MIN..Settings.DEX_MILESTONE_UNIT_MAX && n != st.settings.dexMilestoneUnit) {
                        requireParent(msg) { vm.setDexMilestone(n, st.settings.dexMilestoneCoins) }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(74.dp),
            )
            Text("마리마다", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(2.dp))
            OutlinedTextField(
                value = coinsText,
                onValueChange = { v ->
                    val digits = v.filter { it.isDigit() }.take(5)
                    coinsText = digits
                    val n = digits.toIntOrNull()
                    if (n != null && n in 0..Settings.DEX_MILESTONE_COINS_MAX && n != st.settings.dexMilestoneCoins) {
                        requireParent(msg) { vm.setDexMilestone(st.settings.dexMilestoneUnit, n) }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(86.dp),
            )
            Text("🪙", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            for (u in listOf(5, 10, 15, 20)) {
                SmallButton("${u}마리", onClick = {
                    requireParent(msg) { vm.setDexMilestone(u, st.settings.dexMilestoneCoins) }
                }, primary = cfg.unit == u)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            for (c in listOf(0, 50, 100, 200, 300)) {
                SmallButton(if (c == 0) "끄기" else "$c", onClick = {
                    requireParent(msg) { vm.setDexMilestone(st.settings.dexMilestoneUnit, c) }
                }, primary = cfg.coins == c)
            }
        }
        Spacer(Modifier.height(4.dp))
        val count = Shop.dexCount(st)
        Text(
            if (cfg.coins <= 0) "지금은 꺼져 있어요. 코인을 1 이상으로 정하면 ${cfg.unit}마리마다 보너스를 드려요. (지금 도감 ${count}마리)"
            else "지금 도감 ${count}마리 · 다음 보너스는 ${Shop.nextDexMilestone(count, cfg.unit)}마리 달성 때 +${cfg.coins} 🪙",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun RoutineCard(
    vm: AppViewModel,
    unlocked: Boolean,
    requireParent: (String, () -> Unit) -> Unit,
    onAddRoutine: () -> Unit,
    onEditRoutine: (Routine) -> Unit,
) {
    val st = vm.state
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("고정 루틴", modifier = Modifier.weight(1f))
            SmallButton("기본 5개 적용", onClick = {
                requireParent("기본 체크리스트를 적용하려면 부모님 비밀번호가 필요해요.") { vm.applyDefaultRoutines() }
            })
            Spacer(Modifier.width(6.dp))
            SmallButton("＋ 루틴 추가", onClick = {
                requireParent("고정 루틴을 바꾸려면 부모님 비밀번호가 필요해요.") { onAddRoutine() }
            }, primary = true)
        }
        Text("매일 자정에 오늘의 체크리스트로 자동 생성됩니다. 요일을 지정해 평일만·주말만으로도 쓸 수 있어요.", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(8.dp))
        if (st.routines.isEmpty()) {
            EmptyBox("고정 루틴이 없어요", "＋ 루틴 추가로 만들어 보세요.")
        }
        for (r in st.routines) {
            RoutineRow(
                r = r,
                unlocked = unlocked,
                onEdit = { requireParent("고정 루틴을 바꾸려면 부모님 비밀번호가 필요해요.") { onEditRoutine(r) } },
                onToggle = { requireParent("고정 루틴을 바꾸려면 부모님 비밀번호가 필요해요.") { vm.toggleRoutine(r.id) } },
            )
        }
    }
}

@Composable
private fun DriveCard(
    vm: AppViewModel,
    requireParent: (String, () -> Unit) -> Unit,
    onDriveConnect: () -> Unit,
    onDriveDisconnect: () -> Unit,
    onDriveBackup: () -> Unit,
    onDriveRestore: () -> Unit,
    onDriveAutoSync: (Boolean) -> Unit,
    showHelp: () -> Unit,
) {
    val st = vm.state
    PokeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Google Drive 동기화", modifier = Modifier.weight(1f))
            Pill(
                when {
                    vm.driveBusy -> "동기화 중…"
                    vm.driveConnected -> "연결됨"
                    st.sync.enabled -> "연결 필요"
                    else -> "꺼짐"
                },
                bg = if (vm.driveConnected) PokeColors.greenSoft else PokeColors.orangeSoft,
                fg = if (vm.driveConnected) PokeColors.green else PokeColors.orange,
            )
        }
        Text(
            "웹앱과 같은 Drive 앱 전용 숨김 공간(appDataFolder)의 poke-routine-save.json 을 주고받아요. 태블릿·폰·브라우저가 같은 기록을 쓰게 됩니다. PIN·동기화 설정은 기기별로 남습니다.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(vm.driveStatusText(), style = MaterialTheme.typography.bodySmall, color = PokeColors.ink)
        val syncUser = st.sync.user
        if (syncUser != null && syncUser.email.isNotBlank()) {
            LabeledRow("계정", syncUser.email)
        }
        vm.driveError()?.let { err ->
            Spacer(Modifier.height(4.dp))
            Text("최근 오류: $err", style = MaterialTheme.typography.labelSmall, color = PokeColors.red)
        }
        Spacer(Modifier.height(10.dp))
        if (!vm.driveConnected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Google 계정 연결", onClick = {
                    requireParent("Google 계정 연결은 부모님만 할 수 있어요.") { onDriveConnect() }
                }, primary = true)
                SmallButton("설명 보기", onClick = showHelp)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("☁️ 지금 백업", onClick = {
                    requireParent("Drive 백업은 부모님만 할 수 있어요.") { onDriveBackup() }
                }, primary = true)
                SmallButton("⬇ Drive에서 불러오기", onClick = {
                    requireParent("Drive 백업을 불러오려면 부모님 비밀번호가 필요해요.") { onDriveRestore() }
                })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("자동 동기화", style = MaterialTheme.typography.bodyMedium)
                    Text("체크·소급·설정이 바뀌면 2.5초 뒤 조용히 Drive에 올려요.", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = st.sync.autoSync,
                    onCheckedChange = { v ->
                        requireParent("동기화 설정은 부모님만 바꿀 수 있어요.") { onDriveAutoSync(v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PokeColors.yellow),
                )
            }
            Spacer(Modifier.height(6.dp))
            SmallButton("연결 해제", onClick = {
                requireParent("Google 연결을 해제하려면 부모님 비밀번호가 필요해요.") { onDriveDisconnect() }
            })
        }
    }
}

@Composable
private fun SaveCard(
    requireParent: (String, () -> Unit) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onReset: () -> Unit,
) {
    PokeCard {
        SectionTitle("세이브")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("⬇ 파일로 내보내기", onClick = {
                requireParent("세이브를 내보내려면 부모님 비밀번호가 필요해요.") { onExport() }
            })
            SmallButton("⬆ 파일에서 불러오기", onClick = {
                requireParent("세이브를 불러오려면 부모님 비밀번호가 필요해요.") { onImport() }
            })
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "내보낸 poke-routine-save-YYYY-MM-DD.json 은 웹앱의 ‘파일에서 불러오기’와 Drive 백업 파일에 그대로 쓸 수 있어요.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(10.dp))
        SmallButton("모든 데이터 초기화", onClick = {
            requireParent("모든 데이터를 초기화하려면 부모님 비밀번호가 필요해요.") { onReset() }
        })
    }
}

@Composable
private fun InfoCard(vm: AppViewModel, ctx: android.content.Context) {
    val st = vm.state
    PokeCard {
        SectionTitle("정보")
        val days = Game.totalRecordedDays(st)
        val dex = st.pokemon.pokedex.size
        val shiny = st.pokemon.pokedex.count { it.isShiny }
        Text(
            "포켓루틴(PokéRoutine) v${BuildConfig.VERSION_NAME} · 네이티브 안드로이드 · MIT License",
            style = MaterialTheme.typography.bodySmall,
        )

        /* 업데이트는 GitHub Releases 에서 APK 를 받아 덮어 설치한다 — 링크를 앱 안에 둔다 */
        Spacer(Modifier.height(8.dp))
        SmallButton("⬆️ 업데이트 확인 (GitHub Releases)", onClick = {
            openInBrowser(ctx, RELEASES_URL) { vm.say("브라우저를 열지 못했어요. 주소를 직접 열어 주세요: $RELEASES_URL") }
        }, primary = true)
        Spacer(Modifier.height(4.dp))
        Text(RELEASES_URL, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "포켓몬 데이터와 스프라이트는 PokéAPI · PokeAPI/sprites 에서 실행 중에 불러옵니다. 저장소에는 포켓몬 이미지나 도감 데이터를 포함하지 않습니다.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "비공식 팬 프로젝트이며 Pokémon © Nintendo / Creatures Inc. / GAME FREAK inc.와 무관합니다.",
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "기록 ${days}일 · 도감 ${dex}종(✨${shiny}) · 연속 ${vm.streak()}일 · 현재 ${Math.round(vm.currentXp())} XP",
            style = MaterialTheme.typography.bodySmall,
            color = PokeColors.ink,
        )
        Text("세이브 파일: ${vm.exportFileName()} 형식 · 마지막 저장 ${fmtSaved(st.meta.savedAt)}", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun GoalField(vm: AppViewModel, requireParent: (String, () -> Unit) -> Unit) {
    val st = vm.state
    var text by remember(st.settings.dailyGoalCount) { mutableStateOf(st.settings.dailyGoalCount.toString()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text("오늘의 목표 개수", style = MaterialTheme.typography.bodyMedium)
            Text("0이면 오늘 체크리스트 개수 전체가 목표예요. 목표를 줄이면 체크 1개의 XP가 커집니다.", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { v ->
                val digits = v.filter { it.isDigit() }.take(2)
                text = digits
                val n = digits.toIntOrNull() ?: 0
                if (n != st.settings.dailyGoalCount) {
                    requireParent("오늘의 목표 개수는 부모님만 바꿀 수 있어요.") { vm.setGoal(n) }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(86.dp),
        )
    }
}

@Composable
private fun RoutineRow(r: Routine, unlocked: Boolean, onEdit: () -> Unit, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = unlocked, onClick = onEdit)
            .padding(vertical = 7.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(r.emoji, fontSize = 17.sp)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${if (r.deadline != null) "마감 ${r.deadline}" else "마감 23:59"} · ${Util.daysLabel(r.days)}",
                    style = MaterialTheme.typography.labelSmall,
                )
                if (r.doubleXp) {
                    Spacer(Modifier.width(5.dp))
                    Pill("⭐ 2배", bg = PokeColors.blueSoft, fg = PokeColors.blue)
                }
                if (!r.active) {
                    Spacer(Modifier.width(5.dp))
                    Pill("꺼짐", bg = Color(0xFFF3F1EC), fg = PokeColors.muted)
                }
            }
        }
        SmallButton(if (r.active) "⏸" else "▶", onClick = onToggle)
        Spacer(Modifier.width(5.dp))
        SmallButton("✏️", onClick = onEdit)
    }
}

@Composable
private fun PinChangeDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🔑 부모님 비밀번호 변경") },
        text = {
            Column {
                Text("새 비밀번호 (숫자 4자리)", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(
                    value = a,
                    onValueChange = { a = it.filter { c -> c.isDigit() }.take(4) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Spacer(Modifier.height(8.dp))
                Text("한 번 더 입력", style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(
                    value = b,
                    onValueChange = { b = it.filter { c -> c.isDigit() }.take(4) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = PokeColors.red)
                }
                Spacer(Modifier.height(6.dp))
                Text("아이가 추측하기 어려운 네 자리로 정해 주세요. 이 기기에만 저장됩니다.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = vm.changePin(a, b)
                if (err != null) error = err else {
                    vm.say(if (a == "0000") "다시 초기 비밀번호(0000)로 바꿨어요." else "부모님 비밀번호를 바꿨어요.")
                    onDismiss()
                }
            }) { Text("변경", color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

@Composable
private fun DriveHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Google Drive 동기화 방식") },
        text = {
            Column {
                Text("1. 설정 → Google 계정 연결을 누르면 Google 계정 승인 화면이 한 번 뜹니다.", style = MaterialTheme.typography.bodySmall)
                Text("2. 승인하면 Drive 앱 전용 숨김 공간(appDataFolder)의 poke-routine-save.json 을 읽고 씁니다. 웹앱이 쓰는 것과 같은 파일입니다.", style = MaterialTheme.typography.bodySmall)
                Text("3. 그 다음부터는 앱을 켜면 조용히 최신 상태를 맞추고, 체크할 때마다 자동으로 올립니다.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text("필요한 것", style = MaterialTheme.typography.labelSmall)
                Text("· 이 기기에 Google Play 서비스와 로그인된 Google 계정", style = MaterialTheme.typography.bodySmall)
                Text("· Cloud Console 에 등록된 Android OAuth 클라이언트(패키지 ${GoogleDrive.PACKAGE_NAME})", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Text("토큰은 기기 파일에 저장하지 않고 앱 메모리에만 둡니다. 연결을 해제하면 Google 쪽 권한도 함께 거둡니다(Drive 백업 파일은 지우지 않아요).", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(8.dp))
                Text("Drive를 쓸 수 없는 기기에서는 설정 → 세이브의 파일로 내보내기 / 파일에서 불러오기로 옮길 수 있습니다. 웹앱이 Drive 에 올린 백업 파일도 그대로 불러올 수 있어요.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = PokeColors.muted) } },
        containerColor = PokeColors.card,
    )
}

/** 업데이트용 — 새 APK 는 이 릴리스 페이지에서 받아 덮어 설치한다. */
private const val RELEASES_URL = "https://github.com/jeonghunkim85/jeonghunkim85.github.io/releases"

/** 브라우저(또는 기본 앱)로 링크를 연다. 브라우저가 없거나 막혀도 앱이 죽지 않도록 감싼다. */
private fun openInBrowser(ctx: android.content.Context, url: String, onFail: () -> Unit) {
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }.onFailure { onFail() }
}

private fun fmtSaved(iso: String): String {
    return try {
        val t = java.time.LocalDateTime.parse(iso.substringBefore('.').ifEmpty { iso })
        "${t.monthValue}/${t.dayOfMonth} ${Util.pad2(t.hour)}:${Util.pad2(t.minute)}"
    } catch (e: Exception) {
        "—"
    }
}
