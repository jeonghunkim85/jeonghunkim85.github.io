package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.jeonghunkim85.pokeroutine.data.Routine
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.ui.AddItemDialog
import io.github.jeonghunkim85.pokeroutine.ui.AppViewModel
import io.github.jeonghunkim85.pokeroutine.ui.ConfirmDialog
import io.github.jeonghunkim85.pokeroutine.ui.DexScreen
import io.github.jeonghunkim85.pokeroutine.ui.DriveConflictDialog
import io.github.jeonghunkim85.pokeroutine.ui.EventDialog
import io.github.jeonghunkim85.pokeroutine.ui.HistoryScreen
import io.github.jeonghunkim85.pokeroutine.ui.ImportPreviewDialog
import io.github.jeonghunkim85.pokeroutine.ui.ItemMenuDialog
import io.github.jeonghunkim85.pokeroutine.ui.PinPadDialog
import io.github.jeonghunkim85.pokeroutine.ui.PokeColors
import io.github.jeonghunkim85.pokeroutine.ui.PokeTheme
import io.github.jeonghunkim85.pokeroutine.ui.RecordScreen
import io.github.jeonghunkim85.pokeroutine.ui.RoutineEditorDialog
import io.github.jeonghunkim85.pokeroutine.ui.SettingsScreen
import io.github.jeonghunkim85.pokeroutine.ui.ShopDialog
import io.github.jeonghunkim85.pokeroutine.ui.TodayScreen

/**
 * 포켓루틴 v2.0.1 — 순수 네이티브 안드로이드 앱(Compose).
 * 웹앱(poke-routine/)은 그대로 두고, 같은 세이브 JSON·같은 게임 규칙을 쓰는 네이티브 앱을 따로 둔다.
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

private enum class Tab(val label: String, val icon: String) {
    TODAY("오늘 할 일", "✅"),
    RECORD("월별 기록", "📅"),
    HISTORY("기록", "📜"),
    DEX("도감", "📖"),
    SETTINGS("설정", "⚙️"),
}

@Composable
private fun AppRoot(vm: AppViewModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(Tab.TODAY) }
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

    LaunchedEffect(vm.message) {
        val msg = vm.message
        if (msg != null) {
            snackbar.showSnackbar(msg)
            vm.consumeMessage()
        }
    }

    Scaffold(
        containerColor = PokeColors.cream,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = PokeColors.card, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Text(t.icon, fontSize = 17.sp) },
                        label = { Text(t.label, fontSize = 11.sp) },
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
        Box(modifier = Modifier.fillMaxSize().padding(padding).background(PokeColors.cream)) {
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
                Tab.TODAY -> TodayTab(
                    vm = vm,
                    onShop = { shopTab = "shop" },
                    onAddItem = { askParent("오늘 할 일을 추가하려면 부모님 비밀번호가 필요해요.") { addItemOpen = true } },
                    onItemMenu = { id -> askParent("항목을 수정하거나 삭제하려면 부모님 비밀번호가 필요해요.") { itemMenuId = id } },
                    onUnlock = { pinReason = "과거 기록을 고치려면 부모님 비밀번호가 필요해요." },
                    onHistory = { tab = Tab.HISTORY },
                )
                Tab.RECORD -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    Spacer(Modifier.height(8.dp))
                    RecordScreen(vm, onUnlock = { pinReason = "과거 기록을 고치려면 부모님 비밀번호가 필요해요." })
                    Spacer(Modifier.height(20.dp))
                }
                Tab.HISTORY -> Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                    Spacer(Modifier.height(8.dp))
                    HistoryScreen(vm)
                    Spacer(Modifier.height(20.dp))
                }
                Tab.DEX -> Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                    Spacer(Modifier.height(8.dp))
                    DexScreen(vm)
                }
                Tab.SETTINGS -> Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                ) {
                    Spacer(Modifier.height(8.dp))
                    SettingsScreen(
                        vm = vm,
                        requireParent = { reason, action -> askParent(reason, action) },
                        onUnlock = { pinReason = "루틴 설정·과거 기록 소급·세이브는 부모님만 바꿀 수 있어요." },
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

@Composable
private fun TodayTab(
    vm: AppViewModel,
    onShop: () -> Unit,
    onAddItem: () -> Unit,
    onItemMenu: (String) -> Unit,
    onUnlock: () -> Unit,
    onHistory: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 900.dp
        if (wide) {
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                Box(modifier = Modifier.weight(0.56f).fillMaxHeight()) {
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(8.dp))
                        TodayScreenContent(vm, onShop, onAddItem, onItemMenu, onHistory)
                        Spacer(Modifier.height(20.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(0.44f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(8.dp))
                    RecordScreen(vm, onUnlock)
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
                TodayScreenContent(vm, onShop, onAddItem, onItemMenu, onHistory)
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/**
 * TodayScreen 은 자체 LazyColumn 이라, 넓은 화면에서 다른 카드와 함께 스크롤할 때는
 * 이 래퍼가 항목을 그대로 펼쳐 준다(중첩 스크롤 방지).
 */
@Composable
private fun TodayScreenContent(
    vm: AppViewModel,
    onShop: () -> Unit,
    onAddItem: () -> Unit,
    onItemMenu: (String) -> Unit,
    onHistory: () -> Unit,
) {
    Column {
        TodayScreen(vm, onShop, onAddItem, onItemMenu, onHistory)
    }
}
