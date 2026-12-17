package io.github.jeonghunkim85.pokeroutine.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.jeonghunkim85.pokeroutine.web.ScreenBridge
import io.github.jeonghunkim85.pokeroutine.web.WebSaveBridge
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicReference

/**
 * 웹뷰 모드 — 서은이가 좋아하는 웹앱 화면(`WebSaveBridge.APP_URL`)을 전체 화면으로 띄운다.
 *
 * 세이브는 양방향으로 이어진다.
 * · 들어올 때: 네이티브 세이브(`SaveCodec.storageText`)를 localStorage 에 넣고 새로고침 → 코인·도감·오늘 루틴 그대로
 * · 쓰는 동안/나갈 때: localStorage 를 읽어 검증한 뒤 네이티브에 저장 + 홈 위젯 갱신
 *
 * v2.0.9:
 * · 화면을 가리던 우측 상단 `⇄ 네이티브로` 플로팅 칩을 없앴다. 대신 `AndroidScreenBridge` 를 붙여
 *   웹앱 설정 안의 「📱 네이티브 모드로 전환」 버튼으로 돌아온다(일반 브라우저에는 그 버튼이 안 보인다).
 * · 태블릿에서 화면이 깨지던 문제: `useWideViewPort`/`loadWithOverviewMode`/`textZoom` 을 명시하고,
 *   시스템 글자 크기 배율이 웹 화면 레이아웃을 흔들지 않게 고정했다. 뒤로 가기는 그대로 네이티브 복귀.
 * · 상태바·내비게이션 바는 액티비티가 시스템 바를 비켜 쓰므로(edge-to-edge 아님) 웹뷰가 가리지 않는다.
 *
 * v2.0.10:
 * · 웹뷰를 열 때마다 HTTP 캐시를 비운다(`clearCache(true)`) + 캐시를 쓰지 않고 매번 새로 받는다.
 *   웹앱 v1.5.8 전에는 CSS 가 동적 뷰포트 단위를 써서 설정·부모님 잠금 팝업이 납작하게 찌그러졌는데,
 *   고친 CSS 를 올려도 웹뷰 캐시에 남아 있던 예전 응답이 계속 나와 증상이 그대로였다.
 *   index.html 의 `?v=` 쿼리·서비스 워커 버전을 올리는 것만으로는 예전 응답이 먼저 나올 수 있어,
 *   웹뷰 쪽에서도 캐시를 확실히 비운다.
 *
 * v2.0.11:
 * · v2.0.10 으로도 화면이 그대로였던 진짜 원인은 **PWA Service Worker** 였다. `clearCache`·`LOAD_NO_CACHE` 는
 *   HTTP 캐시만 비우고, 이미 등록된 `sw.js` 가 `CacheStorage` 에 물고 있는 예전 `index.html`·`css/app.css` 는
 *   지우지 못한다. 그래서 웹뷰가 열 때마다 구버전 워커가 예전 CSS 를 계속 내줬다.
 * · 첫 화면이 뜨 뒤(=`onPageFinished`) `WebSaveBridge.resetCacheScript` 를 주입해 워커 등록과 캐시 저장소를
 *   **await 로 실제로 지운 다음** 세이브를 넣고 주소를 바꿔 다시 연다. 다시 뜬 화면이 진짜 새 웹앱이다.
 * · 서비스 워커 쪽 캐시 모드도 `LOAD_NO_CACHE` 로 둔다(`ServiceWorkerController`).
 *
 * v2.0.12 — 웹뷰 렌더링·레이아웃 근본 수정(원인을 하나씩 지우는 대신 한 번에 다 없앤다):
 * · **WebView 크기를 명시**한다: `layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)`.
 *   Compose `AndroidView` 안에서 WebView 의 기본 layoutParams 가 WRAP_CONTENT 이면, 첫 레이아웃 때
 *   WebView 높이가 0 에 가깡게 측정되고, 그 상태로 계산된 `vh`·`%` 높이가 그대로 굳어 버린다
 *   (내용은 그려지는데 높이만 0 → 오늘 체크리스트가 비고 팝업이 45px 띠가 되던 증상).
 * · **첫 로드부터 URL 캐시를 벗어난다**: `loadUrl(APP_URL + "?t=" + System.currentTimeMillis())`.
 *   `sw.js` 의 `ignoreSearch` 와는 별개로, 웹뷰가 들고 있는 예전 응답 항목과 아예 다른 주소가 된다.
 * · `onPageFinished` 는 `about:blank` 를 세지 않는다(빈 화면으로 `ready` 가 켜져 흰 화면에 갇히던 위험 제거).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebModeScreen(vm: AppViewModel, onBackToNative: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var ready by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    /* 첫 화면은 구버전 service worker 가 캐시에서 내준 것일 수 있다 — 한 번만 캐시 초기화를 건다 */
    var cacheReset by remember { mutableStateOf(false) }
    val startSave = remember { vm.saveStorageText() }

    /* 웹앱의 「네이티브 모드로 전환」 버튼 → 이 함수로 들어온다(구성 중에 계속 최신 것으로 바꿔 둔다) */
    val exitRef = remember { AtomicReference<() -> Unit>({}) }

    val webView = remember {
        WebView(ctx).apply {
            /* v2.0.12 — WebView 크기를 명시한다. Compose AndroidView 안에서 기본 layoutParams 가
               WRAP_CONTENT 로 남으면 첫 레이아웃 높이가 0 에 가깝게 측정되고, 그때 계산된 vh·% 높이가
               그대로 굳어 체크리스트가 비고 팝업이 납작한 띠가 된다. */
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(AndroidColor.WHITE)
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                /* 태블릿 — 뷰포트 메타를 그대로 쓰고(폭=device-width) 화면 폭에 맞춰 그린다.
                   이걸 빼면 웹뷰가 글자를 자동 확대(text autosizing)해 레이아웃이 흐트러졌다. */
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = 100      // 기기 글자 크기 배율을 따라가지 않는다(레이아웃 고정)
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                /* v2.0.10 — 예전 웹앱의 CSS/JS 가 캐시에 남아 팝업이 납작하게 찌그러진 화면이 계속 보이던 문제.
                   clearCache 를 부르고 나서도 캐시를 쓰면 남은 응답이 나올 수 있어 LOAD_NO_CACHE 로 둔다
                   (웹뷰 모드에 들어올 때만 쓰는 화면이라 매번 새로 받는 비용은 감당할 만하다). */
                cacheMode = WebSettings.LOAD_NO_CACHE
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            /* alert/confirm·콘솔 — 웹앱 오류를 logcat 에서 볼 수 있게 남긴다 */
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                    msg?.let { Log.i("포켓루틴웹뷰", "${it.message()} (${it.sourceId()}:${it.lineNumber()})") }
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    /* v2.0.12 — about:blank 같은 빈 화면은 세지 않는다(빈 화면으로 ready 가 켜지면 흰 화면에 갇힌다) */
                    val pageUrl = url.orEmpty()
                    if (pageUrl.isBlank() || pageUrl == "about:blank") return
                    if (!cacheReset) {
                        /* v2.0.11 — 예전 서비스 워커·캐시 저장소를 지우고(비동기 삭제가 끝난 뒤) 세이브를 넣어
                           새 주소로 다시 연다. 다시 뜬 화면이 곧 새 웹앱이다. */
                        cacheReset = true
                        loadFailed = false
                        view?.evaluateJavascript(WebSaveBridge.resetCacheScript(startSave), null)
                    } else {
                        ready = true
                    }
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame == true && !ready) loadFailed = true
                }
            }
            /* 웹앱 설정 안의 「📱 네이티브 모드로 전환」 버튼이 부르는 다리 */
            addJavascriptInterface(
                ScreenBridge(
                    post = { block -> post(block) },
                    readSave = { onResult ->
                        evaluateJavascript(WebSaveBridge.readScript()) { raw -> onResult(raw) }
                    },
                    onSwitch = { exitRef.get()() },
                ),
                ScreenBridge.JS_NAME,
            )
            /* 웹뷰를 열 때마다 캐시를 비운다 — 이전 버전 웹앱 화면이 남지 않게 */
            clearCache(true)
            /* 서비스 워커가 대신 받아 오는 요청도 캐시를 쓰지 않게 한다(API 24+, minSdk 26 이라 늘 있다).
               워커의 CacheStorage 자체는 페이지 안에서 지운다(`resetCacheScript`). */
            runCatching {
                ServiceWorkerController.getInstance().serviceWorkerWebSettings.cacheMode =
                    WebSettings.LOAD_NO_CACHE
            }.onFailure { Log.w("포켓루틴웹뷰", "서비스 워커 캐시 모드 설정 실패: ${it.message}") }
            loadUrl(WebSaveBridge.cacheBustedUrl())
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

    /* 웹앱 버튼이 언제 눌러도 지금의 복귀 동작을 쓰도록 매 구성마다 갈아 끼운다 */
    SideEffect { exitRef.set { exitToNative() } }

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
                                cacheReset = true // 주입은 이미 끝났으니 새로고침만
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
    }
}
