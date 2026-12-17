package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.web.ScreenBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 웹뷰 → 네이티브 복귀 다리 테스트 — v2.0.9.
 *
 * 웹앱(`js/main.js`)은 `window.AndroidScreenBridge` 가 **있고 `switchToNative` 가 함수일 때만**
 * 설정 안의 「📱 네이티브 모드로 전환」 버튼을 보여 준다. 그래서 이름과 메서드 이름이 어긋나면
 * 버튼이 영영 안 나타나고, 화면을 가리던 플로팅 칩도 없앤 뒤라 돌아올 길이 사라진다.
 * 여기서 그 약속(이름·메서드·세이브 먼저 읽고 복귀)을 지킨다.
 */
class ScreenBridgeTest {

    @Test
    fun `JS 가 찾는 이름과 메서드 이름이 웹앱과 같다`() {
        assertEquals("AndroidScreenBridge", ScreenBridge.JS_NAME)
        assertEquals("switchToNative", ScreenBridge.METHOD)
    }

    @Test
    fun `버튼을 누르면 UI 스레드로 넘긴 뒤 세이브를 읽고 네이티브로 돌아간다`() {
        val steps = mutableListOf<String>()
        var readAsked = false
        val bridge = ScreenBridge(
            post = { block ->
                steps += "post"
                block()            // 실제로는 WebView.post — 테스트에서는 바로 실행
            },
            readSave = { onResult ->
                steps += "readSave"
                readAsked = true
                onResult("\"{\\\"version\\\":1}\"")
            },
            onSwitch = { steps += "switch" },
        )

        bridge.switchToNative()

        assertTrue("세이브를 읽지 않았다", readAsked)
        assertEquals(listOf("post", "readSave", "switch"), steps)
    }

    @Test
    fun `세이브를 읽지 못해도 복귀는 막히지 않는다`() {
        // 웹앱이 아직 안 떠 localStorage 가 비어 있어도(결과 null) 화면은 돌아와야 한다.
        var switched = false
        val bridge = ScreenBridge(
            post = { it() },
            readSave = { onResult -> onResult(null) },
            onSwitch = { switched = true },
        )

        bridge.switchToNative()

        assertTrue(switched)
    }
}
