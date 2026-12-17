package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.data.LogItem
import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.web.WebSaveBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * 웹뷰 모드 ↔ 네이티브 모드 세이브 다리 테스트 (v2.0.8).
 *
 * 실제 WebView 를 띄우지 않고도 다음을 확인한다.
 * · 주입 스크립트가 앱 세이브를 **글자 그대로**(따옴표·역슬래시·줄바꿈·한글) 옮기는지
 * · evaluateJavascript 결과(JSON 문자열)를 제대로 푸는지
 * · 웹뷰가 준 세이브를 받아들일지 판단(빈 값·깨진 값·빈 새 세이브는 덮어쓰지 않음)
 * · 네이티브 → 웹뷰 → 네이티브 왕복에서 코인·도감·오늘 루틴이 그대로인지, PIN·동기화 설정은 기기 것이 지켜지는지
 */
class WebSaveBridgeTest {

    private val today = "2026-12-17"

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    private fun native(): SaveState {
        val st = SaveCodec.createDefaultState(now = "2026-12-01T00:00:00.000Z", today = today)
        st.meta.activeDate = today
        st.security.pin = "2468"
        st.security.pinChanged = true
        st.sync.enabled = true
        st.sync.autoSync = false
        st.coins = 1234
        Game.ensureTodayLog(st, today)
        val log = st.dailyLogs[today]!!
        log.items[0].status = LogItem.STATUS_DONE
        log.items[0].completedAt = "07:20"
        log.items[1].status = LogItem.STATUS_LATE
        log.items[1].completedAt = "19:12"
        st.bag.set("candy", 3)
        return st
    }

    @Before
    fun setUp() {
        Game.random = Random(5)
    }

    /* ── 스크립트 ─────────────────────────────────── */

    @Test
    fun `세이브를 넣는 스크립트 - 키와 세이브를 그대로 옮기고 새로고침한다`() {
        val save = "{\"version\":1,\"meta\":{\"savedAt\":\"2026-12-17T10:00:00.000Z\"}}"
        val js = WebSaveBridge.injectScript(save)
        assertTrue(js.contains("localStorage.setItem"))
        assertTrue(js.contains(WebSaveBridge.SAVE_KEY))
        assertTrue(js.contains("location.reload"))
        /* 저장 문자열이 스크립트 안에서 깨지지 않는다 — 인용부호로 감싼 값이 원문 그대로 복원된다 */
        val quoted = js.substringAfter("setItem(").substringBefore(',').trim()
        assertEquals(WebSaveBridge.SAVE_KEY, unquote(quoted))
        val value = js.substringAfter(quoted + ",").substringBefore(");").trim()
        assertEquals(save, unquote(value))
    }

    @Test
    fun `읽기 스크립트 - localStorage 의 세이브 키를 읽는다`() {
        val js = WebSaveBridge.readScript()
        assertTrue(js.contains("localStorage.getItem"))
        assertTrue(js.contains(WebSaveBridge.SAVE_KEY))
    }

    @Test
    fun `JS 문자열 - 따옴표·역슬래시·줄바꿈·한글·스크립트 태그가 안전하다`() {
        val samples = listOf(
            "{\"title\":\"아침 \\\"양치\\\"\"}",
            "줄바꿈\n포함\t탭",
            "back\\slash",
            "<script>alert(1)</script>",
            "이모지 🍬🪙 · 원화 ₩",
        )
        for (s in samples) {
            val quoted = WebSaveBridge.jsString(s)
            assertEquals(s, unquote(quoted))
            /* 닫는 태그가 그대로 들어가 스크립트로 읽히는 일이 없다 */
            assertFalse(quoted.contains("</"))
        }
    }

    /* ── evaluateJavascript 결과 해석 ────────────────── */

    @Test
    fun `WebView 결과 해석 - JSON 문자열·null·빈 값을 구분한다`() {
        val save = "{\"version\":1,\"coins\":7}"
        /* Android 의 evaluateJavascript 는 문자열을 JSON 문자열 리터럴로 돌려준다 */
        val asWebViewReturns = JsonPrimitive(save).toString()
        assertEquals(save, WebSaveBridge.decodeReadResult(asWebViewReturns))

        assertNull(WebSaveBridge.decodeReadResult(null))
        assertNull(WebSaveBridge.decodeReadResult(""))
        assertNull(WebSaveBridge.decodeReadResult("null"))
        assertNull(WebSaveBridge.decodeReadResult("\"\""))
        assertNull(WebSaveBridge.decodeReadResult("  "))
        /* 인용 없이 원문이 오는 경우도 그대로 받는다 */
        assertEquals(save, WebSaveBridge.decodeReadResult(save))
    }

    @Test
    fun `WebView 결과 해석 - 한글·줄바꿈이 든 세이브도 왕복한다`() {
        val save = "{\"title\":\"수학 1 페이지\",\"note\":\"줄1\\n줄2\"}"
        val returned = JsonPrimitive(save).toString()
        assertEquals(save, WebSaveBridge.decodeReadResult(returned))
    }

    /* ── 받아들일지 판단 ───────────────────────────── */

    @Test
    fun `빈 값·깨진 값은 네이티브 세이브를 덮어쓰지 않는다`() {
        val st = native()
        for (bad in listOf(null, "", "   ", "null", "{깨진", "[1,2,3]", "{\"version\":1}")) {
            val d = WebSaveBridge.decide(bad, st)
            assertFalse("[$bad] 를 받아들임", d.apply)
            assertNull(d.state)
        }
    }

    @Test
    fun `앱을 처음 켠 빈 새 세이브는 진짜 세이브를 덮어쓰지 않는다`() {
        val st = native()
        /* 웹앱 기본 세이브(웹앱이 export 한 것) — 기록·도감·코인이 모두 비어 있다 */
        val defaultWeb = fixture("web-save-default.json")
        val d = WebSaveBridge.decide(defaultWeb, st)
        assertFalse(d.apply)
        assertTrue(d.reason.contains("빈 상태"))
        assertTrue(WebSaveBridge.looksEmpty(SaveCodec.validateSave(SaveCodec.parse(defaultWeb)).normalized!!))
        /* 지금 네이티브 상태는 그대로다 */
        assertEquals(1234, st.coins)
        assertEquals("2468", st.security.pin)
    }

    @Test
    fun `내용이 같으면 다시 저장하지 않는다 - 저장 시각만 다른 경우`() {
        val st = native()
        val same = SaveCodec.validateSave(SaveCodec.parse(SaveCodec.storageText(st))).normalized!!
        same.meta.savedAt = "2030-01-01T00:00:00.000Z"
        same.meta.lastOpenedAt = "2030-01-01T00:00:00.000Z"
        val d = WebSaveBridge.decide(SaveCodec.storageText(same), st)
        assertFalse(d.apply)
        assertTrue(d.reason.contains("같은 세이브"))
    }

    @Test
    fun `웹앱이 내보낸 실제 세이브를 웹뷰에서 받아들인다`() {
        val st = native()
        val web = fixture("web-save-sample.json")
        val d = WebSaveBridge.decide(web, st)
        assertTrue(d.reason, d.apply)
        val got = d.state!!
        assertEquals(275, got.coins)          /* fixtures 의 웹앱 세이브 값 */
        assertEquals(3, got.dailyLogs.size)
        assertEquals(2, got.bag.candy)
    }

    /* ── 네이티브에 합치기 ─────────────────────────── */

    @Test
    fun `합칠 때 PIN 과 Drive 설정은 이 기기 것을 지킨다`() {
        val st = native()
        val web = SaveCodec.validateSave(SaveCodec.parse(fixture("web-save-sample.json"))).normalized!!
        /* 웹 세이브에는 다른 PIN·동기화 설정이 들어 있을 수 있다 */
        web.security.pin = "0000"
        web.sync.enabled = false
        val merged = WebSaveBridge.mergeForNative(web, st, todayKey = today)
        assertEquals("2468", merged.security.pin)
        assertTrue(merged.sync.enabled)
        assertFalse(merged.sync.autoSync)
        assertEquals(today, merged.meta.activeDate)
        assertEquals(275, merged.coins)
        /* 네이티브 상태 자체는 건드리지 않는다 */
        assertEquals(1234, st.coins)
    }

    /* ── 왕복 ─────────────────────────────────────── */

    @Test
    fun `네이티브 - 웹뷰 - 네이티브 왕복에서 코인·도감·오늘 루틴이 그대로다`() {
        val st = native()
        /* 도감에 한 마리 등록해 둔다 */
        st.pokemon.pokedex.add(
            io.github.jeonghunkim85.pokeroutine.data.DexEntry().apply {
                key = "1:0"; id = "dx1"; speciesId = 147; dexNo = 147; name = "미뇽"; finalId = 149
                stage = 1; stageCount = 3; nature = "명랑"; generation = 1
            },
        )
        val before = SaveCodec.storageText(st)

        /* 1) 네이티브 → 웹뷰 : 앱이 넣은 그 문자열을 웹앱 localStorage 가 돌려준다고 하자 */
        val d = WebSaveBridge.decide(before, st)
        assertFalse("이미 같은 세이브라 저장은 건너뛴다", d.apply)

        /* 웹뷰에서 체크 한 개를 더 했다고 가정 — 웹앱이 저장한 새 문자열 */
        val webState = SaveCodec.validateSave(SaveCodec.parse(before)).normalized!!
        webState.dailyLogs[today]!!.items[2].status = LogItem.STATUS_DONE
        webState.dailyLogs[today]!!.items[2].completedAt = "20:00"
        webState.coins = 1300
        val fromWeb = SaveCodec.storageText(webState)

        /* 2) 웹뷰 → 네이티브 */
        val d2 = WebSaveBridge.decide(fromWeb, st)
        assertTrue(d2.reason, d2.apply)
        val merged = WebSaveBridge.mergeForNative(d2.state!!, st, todayKey = today)

        assertEquals(1300, merged.coins)
        assertEquals(1, merged.pokemon.pokedex.size)
        assertEquals("미뇽", merged.pokemon.pokedex[0].name)
        assertEquals(3, merged.dailyLogs[today]!!.items.count { it.isChecked })
        assertEquals(3, merged.bag.candy)
        /* 이 기기 설정은 그대로 */
        assertEquals("2468", merged.security.pin)
        assertEquals(5, merged.routines.size)
        /* 오늘 화면 체크리스트 제목도 그대로 */
        assertEquals(
            st.dailyLogs[today]!!.items.map { it.title },
            merged.dailyLogs[today]!!.items.map { it.title },
        )
    }

    @Test
    fun `왕복한 세이브는 다시 써도 같은 내용으로 읽힌다`() {
        val st = native()
        val text = SaveCodec.storageText(st)
        val parsed = SaveCodec.validateSave(SaveCodec.parse(text)).normalized!!
        val merged = WebSaveBridge.mergeForNative(parsed, st, todayKey = today)
        assertEquals(WebSaveBridge.signature(st), WebSaveBridge.signature(merged))
        assertNotNull(SaveCodec.storageText(merged))
    }

    /* ── 도우미 ───────────────────────────────────── */

    /** JS 문자열 리터럴을 실제 문자열로 (테스트에서만 쓰는 최소 해석) */
    private fun unquote(quoted: String): String {
        val el = Json.parseToJsonElement(quoted)
        return (el as JsonPrimitive).content
    }
}
