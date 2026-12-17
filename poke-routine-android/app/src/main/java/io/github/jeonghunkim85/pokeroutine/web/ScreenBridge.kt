package io.github.jeonghunkim85.pokeroutine.web

import android.webkit.JavascriptInterface

/**
 * 웹뷰 모드 → 네이티브 화면으로 돌아가는 다리.
 *
 * 웹앱(설정 → 「📱 네이티브 모드로 전환」)은 `window.AndroidScreenBridge` 가 있을 때만 그 버튼을 보여 준다.
 * 그래서 일반 브라우저에서는 버튼이 숨겨져 있고, 안드로이드 앱의 웹뷰 모드에서만 보인다.
 *
 * `WebView` 를 직접 잡지 않고 세 가지 함수만 받는다 — 그래야 Android 없이 단위 테스트로 확인할 수 있다.
 *  · [post]     : WebView 는 자기 스레드에서만 만질 수 있으므로 UI 스레드로 넘긴다
 *  · [readSave] : 웹앱 localStorage 의 세이브를 읽어 온다(`WebSaveBridge.readScript()` 결과)
 *  · [onSwitch] : 세이브를 네이티브에 반영한 뒤 네이티브 화면으로 바꾼다
 */
class ScreenBridge(
    private val post: (() -> Unit) -> Unit,
    private val readSave: (onResult: (String?) -> Unit) -> Unit,
    private val onSwitch: () -> Unit,
) {

    /** JS 에서는 `AndroidScreenBridge.switchToNative()` 로 부른다. */
    @JavascriptInterface
    fun switchToNative() {
        post {
            readSave { onSwitch() }
        }
    }

    companion object {
        /** `addJavascriptInterface(bridge, JS_NAME)` — 웹앱(`js/main.js`)이 찾는 이름과 같아야 한다. */
        const val JS_NAME = "AndroidScreenBridge"

        /** 웹앱이 부르는 메서드 이름 */
        const val METHOD = "switchToNative"
    }
}
