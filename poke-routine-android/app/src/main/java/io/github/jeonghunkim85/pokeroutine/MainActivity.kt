package io.github.jeonghunkim85.pokeroutine

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.ui.AddItemDialog
import io.github.jeonghunkim85.pokeroutine.ui.AppViewModel
import io.github.jeonghunkim85.pokeroutine.ui.BattleScreen
import io.github.jeonghunkim85.pokeroutine.ui.ChecklistCard
import io.github.jeonghunkim85.pokeroutine.ui.ConfirmDialog
import io.github.jeonghunkim85.pokeroutine.ui.DexScreen
import io.github.jeonghunkim85.pokeroutine.ui.DriveConflictDialog
import io.github.jeonghunkim85.pokeroutine.ui.EventDialog
import io.github.jeonghunkim85.pokeroutine.ui.HistoryScreen
import io.github.jeonghunkim85.pokeroutine.ui.ImportPreviewDialog
import io.github.jeonghunkim85.pokeroutine.ui.ItemMenuDialog
import io.github.jeonghunkim85.pokeroutine.ui.PinPadDialog
import io.github.jeonghunkim85.pokeroutine.ui.PokeColors
import io.github.jeonghunkim85.pokeroutine.ui.PokeNavigationRail
import io.github.jeonghunkim85.pokeroutine.ui.PokeSnackbarHost
import io.github.jeonghunkim85.pokeroutine.ui.PokeTab
import io.github.jeonghunkim85.pokeroutine.ui.PokeToastVisuals
import io.github.jeonghunkim85.pokeroutine.ui.PokeTheme
import io.github.jeonghunkim85.pokeroutine.ui.RecordScreen
import io.github.jeonghunkim85.pokeroutine.ui.RoutineEditorDialog
import io.github.jeonghunkim85.pokeroutine.ui.ScreenMode
import io.github.jeonghunkim85.pokeroutine.ui.ScreenModeStore
import io.github.jeonghunkim85.pokeroutine.ui.SettingsScreen
import io.github.jeonghunkim85.pokeroutine.ui.ShopDialog
import io.github.jeonghunkim85.pokeroutine.ui.StageCard
import io.github.jeonghunkim85.pokeroutine.ui.TabletLayout
import io.github.jeonghunkim85.pokeroutine.ui.TabletTodayHeader
import io.github.jeonghunkim85.pokeroutine.ui.TodayScreen
import io.github.jeonghunkim85.pokeroutine.ui.WebModeScreen
import io.github.jeonghunkim85.pokeroutine.ui.WeekAchievementCard
import kotlinx.coroutines.delay

/**
 * 포켓루틴 v2.0.9 — 순수 네이티브 안드로이드 앱(Compose).
 * 웹앱(poke-routine/)은 그대로 두고, 같은 세이브 JSON·같은 게임 규칙을 쓰는 네이티브 앱을 따로 둔다.
 *
 * v2.0.9:
 * · 웹뷰 모드에서 상단 버튼을 가리던 `⇄ 네이티브로` 플로팅 칩을 없애고, 웹앱 설정 안의
 *   「📱 네이티브 모드로 전환」 버튼(`AndroidScreenBridge`)으로 돌아온다.
 * · 태블릿 웹뷰의 뷰포트·글자 배율(useWideViewPort·loadWithOverviewMode·textZoom)을 명시해
 *   화면이 흐트러지지 않게 했다. 웹앱 쪽 등장 애니메이션도 투명도로 시작하지 않게 고쳐(v1.5.7)
 *   체크리스트·팝업이 비어 보이던 문제를 없앴다.
 * · v2.0.8: 태블릿(≥ 600dp) 레일 + 2·3단 레이아웃, 네이티브 ↔ 웹뷰 화면 모드와 양방향 세이브 동기화.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PokeTheme {
                val vm: AppViewModel = viewModel()
                AppRoot(vm)
            }
        }
    }
}

/** 화면에서 쓰는 동작 묶음 — 폰·태블릿 셸이 같은 내용을 그리도록 한 곳에 모은다. */
private class ScreenActions(
    val onRecord: () -> Unit,
    val onHistory: () -> Unit,
    val onShop: () -> Unit,
    val onBag: () -> Unit,
    val onAddItem: () -> Unit,
    val onItemMenu: (String) -> Unit,
    val onUnlock: () -> Unit,
    val onLock: () -> Unit,
    val requireParent: (String, () -> Unit) -> Unit,
    val onAddRoutine: () -> Unit,
    val onEditRoutine: (Routine) -> Unit,
    val onExport: () -> Unit,
    val onImport: () -> Unit,
    val onReset: () -> Unit,
    val onDriveConnect: () -> Unit,
    val onDriveDisconnect: () -> Unit,
    val onDriveBackup: () -> Unit,
    val onDriveRestore: () -> Unit,
    val onDriveAutoSync: (Boolean) -> Unit,
    val screenMode: ScreenMode,
    val onScreenMode: (ScreenMode) -> Unit,
)

@Composable
private fun AppRoot(vm: AppViewModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(PokeTab.TODAY) }
    var screenMode by remember { mutableStateOf(ScreenModeStore.read(ctx)) }
    val snackbar = remember { SnackbarHostState() }

    var pinReason by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var routineEditor by remember { mutableStateOf<Routine?>(null) }
    var routineEditorOpen by remember { mutableStateOf(false) }
    var addItemOpen by remember { mutableStateOf(false) }
    var itemMenuId by remember { mutableStateOf<String?>(null) }
    var shopTab by remember { mutableStateOf<String?>(null) }
    var importValidation by remember { mutableStateOf<SaveCodec.Validation?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    fun askParent(reason: String, action: () -> Unit) {
        if (vm.isUnlocked()) {
            vm.touchParent()
            action()
        } else {
            pendingAction = action
            pinReason = reason
        }
    }

    /** 탭 이동 — ⚔️ 배틀은 기능이 켜져 있고 도감에 포켓몬이 있을 때만 연다(웹앱 ui.js 와 같은 규칙) */
    fun selectTab(t: PokeTab) {
        if (t == PokeTab.BATTLE) {
            if (!vm.battleEnabled()) return
            if (vm.state.pokemon.pokedex.isEmpty()) {
                vm.say("알이 부화하면 배틀할 수 있어요")
                return
            }
        }
        tab = t
    }

    /* 배틀 기능이 꺼지면 배틀 탭에 머무르지 않는다 */
    LaunchedEffect(vm.revision, tab) {
        if (tab == PokeTab.BATTLE && !vm.battleEnabled()) tab = PokeTab.TODAY
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(vm.exportText().toByteArray(Charsets.UTF_8)) }
                vm.say("세이브 파일을 저장했어요 (${vm.exportFileName()})")
            }.onFailure { vm.say("파일 저장에 실패했어요.") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                importValidation = vm.validateImport(text)
            }.onFailure { vm.say("파일을 읽지 못했어요.") }
        }
    }

    /* Google 계정 승인 화면 — 설정의 'Google 계정 연결'에서 처음 한 번만 뜹니다 */
    val driveApprovalLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onDriveApprovalResult(res.data)
    }
    LaunchedEffect(vm.driveApproval) {
        val pi = vm.driveApproval ?: return@LaunchedEffect
        vm.consumeDriveApproval()
        runCatching {
            driveApprovalLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        }.onFailure {
            vm.say("Google 승인 화면을 열지 못했어요. 다시 시도해 주세요.")
        }
    }

    /* 알림 큐(v2.1.4) — 한 번에 여러 알림이 겹쳐도 앞의 것부터 하나씩 차례로 띄운다.
       예전에는 message 하나만 있어서 refresh() 가 "🎓 도감 등록"·"🎉 목표 달성"·"🎉 도감 마일스톤"을
       연달아 say 하면 마지막 것만 남았고, 이상한 사탕·과거 소급처럼 refresh() 뒤에 자기 메시지를
       say 하는 경로에서는 도감 마일스톤 알림이 통째로 덮여 사라졌다.
       부화·진화·졸업 창(EventDialog — 별도 창이라 스낵바를 가림)이 떠 있는 동안은 보류했다가,
       창을 닫으면 이어서 보여 준다. */
    val headToast = vm.toasts.firstOrNull()
    LaunchedEffect(headToast?.id) {
        val item = headToast ?: return@LaunchedEffect
        while (vm.eventQueue.isNotEmpty()) delay(120)
        snackbar.showSnackbar(PokeToastVisuals.of(item))
        vm.consumeMessage(item.id)
    }

    val actions = ScreenActions(
        onRecord = { tab = PokeTab.RECORD },
        onHistory = { tab = PokeTab.HISTORY },
        onShop = { shopTab = "shop" },
        onBag = { shopTab = "bag" },
        onAddItem = { askParent("오늘 할 일을 추가하려면 부모님 비밀번호가 필요해요.") { addItemOpen = true } },
        onItemMenu = { id -> askParent("항목을 수정하거나 삭제하려면 부모님 비밀번호가 필요해요.") { itemMenuId = id } },
        onUnlock = { pinReason = "과거 기록을 고치려면 부모님 비밀번호가 필요해요." },
        onLock = { pinReason = "부모님 잠금을 풀려면 비밀번호가 필요해요." },
        requireParent = { reason, action -> askParent(reason, action) },
        onAddRoutine = {
            routineEditor = null
            routineEditorOpen = true
        },
        onEditRoutine = { r ->
            routineEditor = r
            routineEditorOpen = true
        },
        onExport = { exportLauncher.launch(vm.exportFileName()) },
        onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
        onReset = { confirmReset = true },
        onDriveConnect = { vm.driveConnect() },
        onDriveDisconnect = { vm.driveDisconnect() },
        onDriveBackup = { vm.driveBackup() },
        onDriveRestore = { vm.driveRestore() },
        onDriveAutoSync = { vm.setDriveAutoSync(it) },
        screenMode = screenMode,
        onScreenMode = { mode ->
            ScreenModeStore.write(ctx, mode)
            screenMode = mode
        },
    )

    /* ── 웹뷰 모드 — 웹앱 화면을 전체로 띄우고, 세이브는 양방향으로 맞춘다 ── */
    if (screenMode == ScreenMode.WEB && !vm.loading) {
        WebModeScreen(
            vm = vm,
            onBackToNative = {
                ScreenModeStore.write(ctx, ScreenMode.NATIVE)
                screenMode = ScreenMode.NATIVE
            },
        )
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(PokeColors.cream)) {
            val widthDp = maxWidth.value.toInt()
            /* 폰을 가로로 돌려 폭이 900dp 를 넘겨도 폰 화면(하단바)을 유지한다 — 가장 좁은 폭으로 분기 */
            val deviceWidthDp = TabletLayout.deviceWidthForBranch(widthDp, LocalConfiguration.current.smallestScreenWidthDp)
            val tablet = TabletLayout.isTablet(deviceWidthDp)
            val wide = TabletLayout.isWide(widthDp)
            if (tablet) {
                TabletShell(
                    vm = vm,
                    tab = tab,
                    onTab = { selectTab(it) },
                    actions = actions,
                    widthDp = widthDp,
                    wide = wide,
                    snackbar = snackbar,
                )
            } else {
                Scaffold(
                    containerColor = PokeColors.cream,
                    snackbarHost = { PokeSnackbarHost(snackbar) },
                    bottomBar = {
                        /* 폰(< 600dp) 하단바 — ⚔️ 배틀 탭은 배틀 기능이 켜져 있을 때만 보인다 */
                        NavigationBar(containerColor = PokeColors.card, tonalElevation = 0.dp) {
                            PokeTab.entries.filter { it != PokeTab.BATTLE || vm.battleEnabled() }.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { selectTab(t) },
                                    icon = { Text(t.icon, fontSize = 17.sp) },
                                    label = { Text(t.label, fontSize = if (vm.battleEnabled()) 10.sp else 11.sp) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = PokeColors.yellowDeep,
                                        selectedTextColor = PokeColors.yellowDeep,
                                        indicatorColor = PokeColors.yellowSoft,
                                        unselectedIconColor = PokeColors.muted,
                                        unselectedTextColor = PokeColors.muted,
                                    ),
                                )
                            }
                        }
                    },
                ) { padding ->
                    TabContent(
                        vm = vm,
                        tab = tab,
                        a = actions,
                        tablet = false,
                        wide = false,
                        onTab = { selectTab(it) },
                        modifier = Modifier.fillMaxSize().padding(padding).background(PokeColors.cream),
                    )
                }
            }
        }
    }

    /* ── 다이얼로그 ── */
    pinReason?.let { reason ->
        PinPadDialog(
            reason = reason,
            vm = vm,
            onSuccess = {
                val action = pendingAction
                pendingAction = null
                action?.invoke()
            },
            onDismiss = {
                pinReason = null
                pendingAction = null
            },
        )
    }
    if (routineEditorOpen) {
        RoutineEditorDialog(vm, routineEditor, onDismiss = { routineEditorOpen = false })
    }
    if (addItemOpen) {
        AddItemDialog(vm, onDismiss = { addItemOpen = false })
    }
    itemMenuId?.let { id ->
        val item = vm.itemById(id)
        if (item == null) {
            itemMenuId = null
        } else {
            ItemMenuDialog(
                vm = vm,
                item = item,
                onEditRoutine = { r ->
                    routineEditor = r
                    routineEditorOpen = true
                },
                onDismiss = { itemMenuId = null },
            )
        }
    }
    shopTab?.let { tabName ->
        ShopDialog(vm, tabName, onDismiss = { shopTab = null })
    }
    importValidation?.let { v ->
        ImportPreviewDialog(v, vm, onDismiss = { importValidation = null })
    }
    /* Drive 백업을 불러오기 전 확인 — 적용하면 Drive 기억도 함께 갱신된다 */
    vm.driveRestoreValidation?.let { v ->
        ImportPreviewDialog(
            validation = v,
            vm = vm,
            title = "Drive 백업을 이 기기에 불러올까요?",
            confirmText = "불러오기",
            onDismiss = { vm.consumeDriveRestore() },
            onConfirm = { normalized -> vm.applyDriveRestore(normalized) },
        )
    }
    /* 이 기기와 Drive 가 서로 다른 최근 저장을 가지고 있을 때 — 창을 닫으면 아무것도 바꾸지 않는다 */
    vm.driveConflict?.let { c ->
        DriveConflictDialog(
            c = c,
            onPull = { vm.resolveDriveConflict(pull = true) },
            onPush = { vm.resolveDriveConflict(pull = false) },
            onDismiss = { vm.dismissDriveConflict() },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "모든 데이터를 초기화할까요?",
            message = "루틴·기록·도감과 부모님 비밀번호·동기화 설정이 모두 사라지고 처음 상태(비밀번호 0000)로 돌아갑니다. 되돌릴 수 없으니 먼저 파일로 내보내기를 권해요.",
            confirmText = "초기화",
            danger = true,
            onConfirm = { vm.resetAll() },
            onDismiss = { confirmReset = false },
        )
    }
    vm.eventQueue.firstOrNull()?.let { ev ->
        EventDialog(ev) { vm.consumeEvent() }
    }
}

/**
 * 태블릿 셸 — 목업(시안 A)처럼 좌측 레일 + 넓은 본문. 가로·세로 모두 레일을 유지한다.
 */
@Composable
private fun TabletShell(
    vm: AppViewModel,
    tab: PokeTab,
    onTab: (PokeTab) -> Unit,
    actions: ScreenActions,
    widthDp: Int,
    wide: Boolean,
    snackbar: SnackbarHostState,
) {
    Box(modifier = Modifier.fillMaxSize().background(PokeColors.cream)) {
        Row(modifier = Modifier.fillMaxSize()) {
            PokeNavigationRail(
                vm = vm,
                current = tab,
                onSelect = onTab,
                railWidthDp = TabletLayout.railWidthDp(widthDp),
                onLock = actions.onLock,
            )
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(PokeColors.line))
            TabContent(
                vm = vm,
                tab = tab,
                a = actions,
                tablet = true,
                wide = wide,
                onTab = onTab,
                modifier = Modifier.weight(1f).fillMaxHeight().background(PokeColors.cream),
            )
        }
        PokeSnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 16.dp),
        )
    }
}

@Composable
private fun TabContent(
    vm: AppViewModel,
    tab: PokeTab,
    a: ScreenActions,
    tablet: Boolean,
    wide: Boolean,
    onTab: (PokeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (vm.loading) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = PokeColors.yellow)
                Spacer(Modifier.height(10.dp))
                Text("포켓루틴을 준비하는 중…", style = MaterialTheme.typography.bodySmall)
            }
            return@Box
        }
        when (tab) {
            PokeTab.TODAY -> TodayTab(vm, a, tablet, wide, onBattle = { onTab(PokeTab.BATTLE) })
            PokeTab.RECORD -> ScrollPage(tablet, TabletLayout.CONTENT_MAX_DP) {
                RecordScreen(vm, a.onUnlock, wide = wide)
            }
            PokeTab.HISTORY -> ScrollPage(tablet, TabletLayout.HISTORY_MAX_DP) {
                HistoryScreen(vm)
            }
            PokeTab.DEX -> DexTab(vm, tablet, wide)
            PokeTab.BATTLE -> BattleScreen(vm, onToday = { onTab(PokeTab.TODAY) })
            PokeTab.SETTINGS -> ScrollPage(tablet, TabletLayout.SETTINGS_MAX_DP) {
                SettingsScreen(
                    vm = vm,
                    requireParent = a.requireParent,
                    onUnlock = a.onUnlock,
                    onAddRoutine = a.onAddRoutine,
                    onEditRoutine = a.onEditRoutine,
                    onExport = a.onExport,
                    onImport = a.onImport,
                    onReset = a.onReset,
                    onDriveConnect = a.onDriveConnect,
                    onDriveDisconnect = a.onDriveDisconnect,
                    onDriveBackup = a.onDriveBackup,
                    onDriveRestore = a.onDriveRestore,
                    onDriveAutoSync = a.onDriveAutoSync,
                    screenMode = a.screenMode,
                    onScreenMode = a.onScreenMode,
                    wide = wide,
                )
            }
        }
    }
}

/** 스크롤 한 장 — 폰은 좌우 14dp, 태블릿은 20dp + 가운데 정렬(최대 폭) */
@Composable
private fun ScrollPage(tablet: Boolean, maxWidthDp: Int, content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = maxWidthDp.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (tablet) 20.dp else 14.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            content()
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun DexTab(vm: AppViewModel, tablet: Boolean, wide: Boolean) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = if (tablet) 20.dp else 14.dp)) {
        Spacer(Modifier.height(8.dp))
        DexScreen(vm, tablet = tablet, wide = wide)
    }
}

/**
 * 오늘 화면.
 * · 폰: v2.0.7 그대로(한 줄 스크롤).
 * · 세로 태블릿: 레일 + 1단 흐름 — 스테이지 → 이번 주 달성률 → 체크리스트.
 * · 가로 태블릿(≥ 900dp): 2단 — 왼쪽 스테이지 + 이번 주, 오른쪽 체크리스트(높이 채우고 목록만 스크롤).
 */
@Composable
private fun TodayTab(vm: AppViewModel, a: ScreenActions, tablet: Boolean, wide: Boolean, onBattle: () -> Unit) {
    if (!tablet) {
        /* 폰 — v2.0.7 그대로 */
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val bigPhone = maxWidth >= 900.dp
            if (bigPhone) {
                Row(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    Box(modifier = Modifier.weight(0.56f).fillMaxHeight()) {
                        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Spacer(Modifier.height(8.dp))
                            TodayScreen(vm, a.onShop, a.onAddItem, a.onItemMenu, a.onHistory, onBattle = onBattle)
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(0.44f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(8.dp))
                        RecordScreen(vm, a.onUnlock)
                        Spacer(Modifier.height(20.dp))
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp),
                ) {
                    Spacer(Modifier.height(8.dp))
                    TodayScreen(vm, a.onShop, a.onAddItem, a.onItemMenu, a.onHistory, onBattle = onBattle)
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        return
    }

    if (wide) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            val contentWidth = maxWidth.value.toInt()
            Column(modifier = Modifier.fillMaxSize()) {
                TabletTodayHeader(vm, a.onHistory, onLock = a.onLock, onBattle = onBattle)
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(TabletLayout.stagePaneWidthDp(contentWidth - 16).dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        StageCard(vm, a.onShop, onBag = a.onBag)
                        Spacer(Modifier.height(14.dp))
                        WeekAchievementCard(vm, onOpenMonthly = a.onRecord)
                        Spacer(Modifier.height(20.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    ChecklistCard(
                        vm = vm,
                        onAddItem = a.onAddItem,
                        onItemMenu = a.onItemMenu,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        fill = true,
                        goalBanner = true,
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            TabletTodayHeader(vm, a.onHistory, onLock = a.onLock, onBattle = onBattle)
            Spacer(Modifier.height(12.dp))
            StageCard(vm, a.onShop, onBag = a.onBag)
            Spacer(Modifier.height(12.dp))
            WeekAchievementCard(vm, onOpenMonthly = a.onRecord)
            Spacer(Modifier.height(12.dp))
            ChecklistCard(
                vm = vm,
                onAddItem = a.onAddItem,
                onItemMenu = a.onItemMenu,
                goalBanner = true,
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}
