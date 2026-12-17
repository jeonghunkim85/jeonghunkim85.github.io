package io.github.jeonghunkim85.pokeroutine

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 웹뷰 모드 캐시 점검 — v2.0.10.
 *
 * 웹앱(CSS)을 고쳐 올려도 태블릿 웹뷰가 **캐시에 남은 예전 CSS** 로 화면을 그려서
 * 설정·부모님 잠금 팝업이 계속 납작하게 찌그러져 보였다(2026-12-17).
 * 그래서 웹뷰 모드에 들어갈 때마다 캐시를 비우고(`clearCache(true)`), 캐시를 쓰지 않고 새로 받는다.
 * 이 두 줄이 빠지면 고친 웹앱이 태블릿에 영영 반영되지 않으므로 소스로 지킨다.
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
        val load = src.indexOf("loadUrl(WebSaveBridge.APP_URL)")
        assertTrue("clearCache(true) 를 찾지 못함", clear > -1)
        assertTrue("loadUrl 을 찾지 못함", load > -1)
        assertTrue("캐시를 비운 다음에 페이지를 열어야 한다", clear < load)
    }
}
