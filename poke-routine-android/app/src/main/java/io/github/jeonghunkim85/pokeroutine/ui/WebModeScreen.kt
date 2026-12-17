package io.github.jeonghunkim85.pokeroutine.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import io.github.jeonghunkim85.pokeroutine.web.WebSaveBridge
import kotlinx.coroutines.delay

/**
 * 웹뷰 모드 — 서은이가 좋아하는 웹앱 화면(`WebSaveBridge.APP_URL`)을 전체 화면으로 띄운다.
 *
 * 세이브는 양방향으로 이어진다.
 * · 들어올 때: 네이티브 세이브(`SaveCodec.storageText`)를 localStorage 에 넣고 새로고침 → 코인·도감·오늘 루틴 그대로
 * · 쓰는 동안/나갈 때: localStorage 를 읽어 검증한 뒤 네이티브에 저장 + 홈 위젯 갱신
 * 오른쪽 위 `⇄ 네이티브` 칩이나 뒤로 가기를 누르면 네이티브 화면으로 돌아간다(그 전에 세이브를 먼저 맞춘다).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebModeScreen(vm: AppViewModel, onBackToNative: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var ready by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var injected by remember { mutableStateOf(false) }
    val startSave = remember { vm.saveStorageText() }

    val webView = remember {
        WebView(ctx).apply {
            setBackgroundColor(AndroidColor.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!injected) {
                        /* 네이티브 세이브를 웹앱 localStorage 에 넣고 한 번 새로고침 — 웹앱이 그 세이브로 다시 뜬다 */
                        injected = true
                        loadFailed = false
                        view?.evaluateJavascript(WebSaveBridge.injectScript(startSave), null)
                    } else {
                        ready = true
                    }
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame == true && !ready) loadFailed = true
                }
            }
            loadUrl(WebSaveBridge.APP_URL)
        }
    }

    /** 웹뷰 세이브를 읽어 네이티브에 반영한다(빈 값·깨진 값이면 그대로 둔다) */
    fun readBack(announce: Boolean = false) {
        webView.evaluateJavascript(WebSaveBridge.readScript()) { raw ->
            runCatching { vm.applyWebSave(WebSaveBridge.decodeReadResult(raw), announce = announce) }
                .onFailure { println("[포켓루틴] 웹뷰 세이브 반영 실패: ${it.message}") }
        }
    }

    fun exitToNative() {
        webView.evaluateJavascript(WebSaveBridge.readScript()) { raw ->
            runCatching { vm.applyWebSave(WebSaveBridge.decodeReadResult(raw), announce = false) }
                .onFailure { println("[포켓루틴] 웹뷰 세이브 반영 실패: ${it.message}") }
            onBackToNative()
        }
    }

    androidx.activity.compose.BackHandler { exitToNative() }

    /* 앱이 화면에서 내려갈 때도 세이브를 남긴다(홈으로 나가거나 다른 앱으로 갈 때) */
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) readBack()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    /* 웹뷰를 쓰는 동안에도 주기적으로 맞춰 둔다 — 네이티브·홈 위젯이 뒤처지지 않게 */
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            delay(20_000)
            readBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { webView.destroy() } }
    }

    Box(modifier = Modifier.fillMaxSize().background(PokeColors.cream)) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
        )

        if (!ready) {
            Box(modifier = Modifier.fillMaxSize().background(PokeColors.cream), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = PokeColors.yellow)
                    Spacer(Modifier.height(10.dp))
                    Text(if (loadFailed) "웹 화면을 열지 못했어요" else "웹 화면을 준비하는 중…", style = MaterialTheme.typography.bodySmall)
                    if (loadFailed) {
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("다시 시도", onClick = {
                                loadFailed = false
                                injected = true // 주입은 이미 끝났으니 새로고침만
                                webView.reload()
                            }, primary = true)
                            SmallButton("네이티브로", onClick = { exitToNative() })
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("인터넷이 필요해요. 잠시 뒤 다시 시도해 보세요.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        /* 네이티브로 돌아가는 작은 칩 — 오른쪽 위(부모님·아이 모두 찾기 쉬운 자리) */
        Surface(
            color = Color.White.copy(alpha = 0.95f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, PokeColors.line),
            shadowElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(10.dp)
                .clickable { exitToNative() },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            ) {
                Text("⇄", fontSize = 13.sp, color = PokeColors.yellowDeep, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(4.dp))
                Text("네이티브로", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = PokeColors.ink)
            }
        }
    }
}
