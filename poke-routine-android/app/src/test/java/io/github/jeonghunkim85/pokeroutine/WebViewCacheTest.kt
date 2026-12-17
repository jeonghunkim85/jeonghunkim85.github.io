package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.web.WebSaveBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 웹뷰 모드 캐시 점검 — v2.0.10 / v2.0.11.
 *
 * 웹앱(CSS)을 고쳐 올려도 태블릿 웹뷰가 **캐시에 남은 예전 CSS** 로 화면을 그려서
 * 설정·부모님 잠금 팝업이 계속 납작하게 찌그러져 보였다(2026-12-17).
 * v2.0.10 에서 HTTP 캐시를 비웠는데도(`clearCache(true)`·`LOAD_NO_CACHE`) 증상이 그대로였고,
 * 원인은 **PWA Service Worker** 가 `CacheStorage` 에 물고 있던 예전 `index.html`·`css/app.css` 였다.
 * `clearCache` 는 HTTP 캐시만 다루므로 워커와 캐시 저장소를 페이지 안에서 직접 지워야 한다.
 * 이 점검이 깨지면 고친 웹앱이 태블릿에 영영 반영되지 않으므로 소스·스크립트로 지킨다.
 */
class WebViewCacheTest {

    private val roots = listOf(File("src/main/java"), File("app/src/main/java"))

    private fun screen(): String {
        val root = roots.firstOrNull { it.isDirectory }
        assumeTrue("UI 소스 폴더를 찾지 못해 점검을 건너뜁니다", root != null)
        val file = root!!.walkTopDown().firstOrNull { it.isFile && it.name == "WebModeScreen.kt" }
        assumeTrue("WebModeScreen.kt 를 찾지 못해 점검을 건너뜁니다", file != null)
        return file!!.readText()
    }

    private fun unquote(quoted: String): String {
        val el = Json.parseToJsonElement(quoted)
        return (el as JsonPrimitive).content
    }

    /* ── HTTP 캐시 (v2.0.10) ─────────────────────────── */

    @Test
    fun `웹뷰 모드에 들어갈 때 캐시를 비운다`() {
        val src = screen()
        assertTrue("clearCache(true) 가 있어야 한다", src.contains("clearCache(true)"))
    }

    @Test
    fun `캐시를 비운 뒤 캐시를 쓰지 않고 새로 받는다`() {
        val src = screen()
        assertTrue("cacheMode 는 LOAD_NO_CACHE 여야 한다", src.contains("WebSettings.LOAD_NO_CACHE"))
        assertTrue("LOAD_DEFAULT 로 되돌아가면 예전 CSS 가 다시 나온다", !src.contains("LOAD_DEFAULT"))
    }

    @Test
    fun `캐시를 비우는 일이 loadUrl 보다 먼저 일어난다`() {
        val src = screen()
        val clear = src.indexOf("clearCache(true)")
        val load = src.indexOf("loadUrl(WebSaveBridge.cacheBustedUrl())")
        assertTrue("clearCache(true) 를 찾지 못함", clear > -1)
        assertTrue("loadUrl(cacheBustedUrl) 을 찾지 못함", load > -1)
        assertTrue("캐시를 비운 다음에 페이지를 열어야 한다", clear < load)
    }

    /* ── v2.0.12: 웹뷰 크기·주소·빈 페이지 ──────────────────── */

    @Test
    fun `웹뷰 크기를 MATCH_PARENT 로 명시한다`() {
        val src = screen()
        assertTrue(
            "layoutParams 를 MATCH_PARENT 로 두지 않으면 첫 레이아웃 높이가 0 에 가깝게 측정되어 vh·% 높이가 굳는다",
            Regex("layoutParams\\s*=\\s*ViewGroup\\.LayoutParams\\(\\s*\\s*ViewGroup\\.LayoutParams\\.MATCH_PARENT,\\s*ViewGroup\\.LayoutParams\\.MATCH_PARENT,?\\s*\\)")
                .containsMatchIn(src),
        )
    }

    @Test
    fun `첫 로드부터 시각을 붙인 주소로 연다`() {
        val src = screen()
        assertTrue("첫 로드에 cacheBustedUrl() 을 써야 한다", src.contains("loadUrl(WebSaveBridge.cacheBustedUrl())"))
        assertTrue("맨 주소로 열면 웹뷰 캐시의 예전 응답이 다시 나올 수 있다", !src.contains("loadUrl(WebSaveBridge.APP_URL)"))
        val a = WebSaveBridge.cacheBustedUrl(1700000000000)
        assertTrue("앱 주소로 시작해야 한다", a.startsWith(WebSaveBridge.APP_URL))
        assertTrue("t= 시각이 붙어야 한다", a.endsWith("?t=1700000000000"))
        assertTrue("매번 다른 주소", WebSaveBridge.cacheBustedUrl(1700000000001) != a)
    }

    @Test
    fun `about - blank 는 페이지가 그려진 것으로 세지 않는다`() {
        val src = screen()
        val fn = src.substringAfter("override fun onPageFinished")
        assertTrue("about:blank 를 걸러야 한다", fn.contains("\"about:blank\""))
        assertTrue("빈 주소도 걸러야 한다", fn.contains("if (pageUrl.isBlank()"))
        assertTrue("걸러낼 때는 화면 만든 표시(ready)를 켜지 않고 빠져나와야 한다", fn.indexOf("return") < fn.indexOf("ready = true"))
    }

    /* ── 서비스 워커·CacheStorage (v2.0.11) ─────────────── */

    @Test
    fun `웹뷰 모드가 서비스 워커·캐시 저장소를 지우는 스크립트를 주입한다`() {
        val src = screen()
        assertTrue(
            "onPageFinished 에서 resetCacheScript 를 주입해야 한다(예전 워커가 캐시를 계속 내준다)",
            src.contains("WebSaveBridge.resetCacheScript("),
        )
        assertTrue(
            "세이브만 넣고 새로고침하는 예전 주입으로 돌아가면 워커가 그대로 남는다",
            !src.contains("WebSaveBridge.injectScript("),
        )
    }

    @Test
    fun `서비스 워커가 받아 오는 요청도 캐시를 쓰지 않는다`() {
        val src = screen()
        assertTrue("ServiceWorkerController 로 워커 캐시 모드도 잡아야 한다", src.contains("ServiceWorkerController.getInstance()"))
        assertTrue("serviceWorkerWebSettings.cacheMode 를 LOAD_NO_CACHE 로 둔다", src.contains("serviceWorkerWebSettings.cacheMode"))
    }

    @Test
    fun `캐시 초기화 스크립트 - 워커를 해제하고 모든 캐시 저장소를 지운다`() {
        val js = WebSaveBridge.resetCacheScript("{\"version\":1}")
        assertTrue("워커 목록을 가져와야 한다", js.contains("navigator.serviceWorker.getRegistrations()"))
        assertTrue("등록된 워커를 모두 해제해야 한다", js.contains("unregister()"))
        assertTrue("캐시 이름 목록을 가져와야 한다", js.contains("caches.keys()"))
        assertTrue("캐시 저장소를 모두 지워야 한다", js.contains("caches.delete("))
    }

    @Test
    fun `캐시 초기화 스크립트 - 삭제를 await 한 뒤에 새로고침한다`() {
        val js = WebSaveBridge.resetCacheScript("{\"version\":1}")
        val awaited = js.indexOf("await Promise.race")
        val call = js.lastIndexOf("reopen();")
        assertTrue("await 하는 지점을 찾지 못함", awaited > -1)
        assertTrue("새로고침(reopen) 호출을 찾지 못함", call > -1)
        assertTrue(
            "삭제(비동기)를 await 한 뒤에 다시 열어야 한다 — 동기 reload 를 먼저 부르면 삭제 전에 다시 떠 예전 워커에 걸린다",
            awaited < call,
        )
        /* 새로고침은 reopen() 한 곳에서만 한다 — 다른 곳에서 먼저 새로고침하면 삭제가 끝나기 전에 페이지가 다시 뜬다 */
        val fnStart = js.indexOf("function reopen()")
        val fnEnd = js.indexOf("var purge =")
        assertTrue("reopen 함수를 찾지 못함", fnStart > -1 && fnEnd > fnStart)
        assertTrue("location.replace 는 reopen() 안에 있어야 한다", js.indexOf("location.replace") in fnStart until fnEnd)
        assertTrue("location.reload 폴백도 reopen() 안에 있어야 한다", js.lastIndexOf("location.reload") in fnStart until fnEnd)
    }

    @Test
    fun `캐시 초기화 스크립트 - 세이브를 글자 그대로 옮긴다`() {
        val save = "{\"version\":1,\"title\":\"수학 \\\"1\\\" 페이지\",\"note\":\"줄1\\n줄2\",\"emoji\":\"🍬\"}"
        val js = WebSaveBridge.resetCacheScript(save)
        val key = js.substringAfter("var key = ").substringBefore(", save = ").trim()
        assertEquals(WebSaveBridge.SAVE_KEY, unquote(key))
        val value = js.substringAfter(", save = ").substringBefore(", reopened = false").trim()
        assertEquals(save, unquote(value))
    }

    @Test
    fun `캐시 초기화 스크립트 - 캐시를 비운 주소로 다시 연다`() {
        val js = WebSaveBridge.resetCacheScript("{}")
        assertTrue("주소에 시각을 붙여 다시 열어야 한다", js.contains("location.replace(location.pathname + '?v=' + Date.now())"))
        assertTrue("세이브는 새로고침 전에 넣어 둔다", js.indexOf("localStorage.setItem") < js.lastIndexOf("reopen();"))
        assertFalse("닫는 태그가 스크립트 안에 그대로 들어가면 안 된다", js.contains("</"))
    }
}
