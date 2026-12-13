package io.github.jeonghunkim85.pokeroutine

import android.webkit.JavascriptInterface
import android.widget.Toast

/**
 * 웹앱(window.AndroidBridge)에 노출되는 다리.
 * 웹앱은 이 객체가 있을 때만 위젯 상태를 밀어 주고, 세이브 파일 저장을 네이티브에 맡긴다.
 */
class AndroidBridge(private val activity: MainActivity) {

    @JavascriptInterface
    fun updateWidget(json: String) {
        val state = WidgetState.fromJson(json) ?: return
        WidgetStore.save(activity, json)
        activity.runOnUiThread {
            WidgetRenderer.updateAll(activity)
            SpriteCache.refreshAsync(activity, state)
        }
    }

    /** blob: 다운로드가 막힌 WebView 대신, 세이브 JSON 같은 텍스트를 다운로드 폴더에 저장한다. */
    @JavascriptInterface
    fun saveTextFile(name: String, text: String) {
        activity.runOnUiThread { activity.saveTextFile(name, text) }
    }

    @JavascriptInterface
    fun toast(message: String) {
        activity.runOnUiThread { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show() }
    }

    @JavascriptInterface
    fun appVersion(): String = BuildConfig.VERSION_NAME
}
