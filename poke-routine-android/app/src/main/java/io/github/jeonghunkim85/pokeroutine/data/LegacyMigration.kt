package io.github.jeonghunkim85.pokeroutine.data

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.io.File

/**
 * v1.0.x(WebView 껍데기 앱)에서 쓰던 세이브를 네이티브 앱으로 한 번 가져온다.
 *
 * 예전 앱은 웹앱(https://jeonghunkim85.github.io/poke-routine/)을 WebView로 띄워
 * localStorage 의 `pokeroutine.save.v1` 에 세이브를 두었다. 그 데이터는 앱을 덮어써도
 * 기기(app_webview 폴더)에 남아 있으므로, 같은 출처의 페이지를 WebView로 한 번 열어
 * localStorage 값을 읽어 온다. 저장 파일이 이미 있으면 아무 것도 하지 않는다.
 *
 * 네트워크가 없거나 웹 저장소가 이미 비어 있으면 null 을 돌려주고, 그때는 새 세이브로 시작한다.
 */
object LegacyMigration {
    const val KEY = "pokeroutine.save.v1"
    private const val URL = "https://jeonghunkim85.github.io/poke-routine/"

    private fun dataDir(context: Context): File = context.applicationContext.dataDir

    fun hasLegacyData(context: Context): Boolean {
        val dir = dataDir(context)
        return listOf(
            "app_webview/Default/Local Storage/leveldb",
            "app_webview/Local Storage/leveldb",
            "app_webview/Default/Local Storage",
        ).any { File(dir, it).exists() }
    }

    suspend fun read(context: Context): String? = withContext(Dispatchers.Main) {
        if (!hasLegacyData(context)) return@withContext null
        val done = CompletableDeferred<String?>()
        var web: WebView? = null
        try {
            val w = WebView(context.applicationContext)
            web = w
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.evaluateJavascript(
                        "(function(){try{return localStorage.getItem('" + KEY + "');}catch(e){return null;}})()",
                    ) { value ->
                        val text = try {
                            if (value == null || value == "null") null else JSONTokener(value).nextValue() as? String
                        } catch (e: Exception) {
                            null
                        }
                        if (!done.isCompleted) done.complete(text)
                    }
                }
            }
            w.loadUrl(URL)
            withTimeoutOrNull(9_000) { done.await() }
        } catch (e: Exception) {
            println("[포켓루틴] 예전 세이브를 읽지 못했습니다: ${e.message}")
            null
        } finally {
            runCatching { web?.destroy() }
        }
    }
}
