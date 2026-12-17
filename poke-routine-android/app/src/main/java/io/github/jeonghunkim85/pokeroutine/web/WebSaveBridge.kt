package io.github.jeonghunkim85.pokeroutine.web

import io.github.jeonghunkim85.pokeroutine.data.SaveCodec
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.data.Util
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 웹뷰 모드 ↔ 네이티브 모드의 세이브 다리.
 *
 * 두 화면은 같은 세이브 JSON(스키마 1)을 쓰므로, 모드를 바꿀 때
 * · 네이티브 → 웹뷰: `SaveCodec.storageText(state)` 를 웹앱 localStorage(`pokeroutine.save.v1`)에 넣고 새로고침
 * · 웹뷰 → 네이티브: localStorage 값을 읽어 검증한 뒤 SaveStore 에 저장
 * 만 하면 코인·도감·오늘 루틴이 그대로 이어진다.
 *
 * 여기 있는 것은 Android 없이 돌아가는 순수 로직이라 단위 테스트로 지킨다
 * (WebView 를 부리지 않고도 주입 스크립트·읽기 결과 해석·덮어쓰기 판단을 확인할 수 있다).
 */
object WebSaveBridge {

    /** 웹앱(poke-routine/js/store.js)의 localStorage 키 */
    const val SAVE_KEY = "pokeroutine.save.v1"

    /** 웹뷰 모드가 여는 주소 — 웹앱(GitHub Pages) */
    const val APP_URL = "https://jeonghunkim85.github.io/poke-routine/"

    /**
     * localStorage 에 세이브를 넣고 페이지를 새로고침하는 스크립트.
     * 주입이 끝나면 항상 reload 하므로, 웹앱이 먼저 뜬 상태(기본 세이브)여도 곧 우리 세이브로 다시 그려진다.
     */
    fun injectScript(storageText: String): String =
        "(function(){try{localStorage.setItem(${jsString(SAVE_KEY)},${jsString(storageText)});}catch(e){}location.reload();})()"

    /** 현재 localStorage 값을 그대로 돌려주는 스크립트(없으면 빈 문자열) */
    fun readScript(): String =
        "(function(){try{return localStorage.getItem(${jsString(SAVE_KEY)})||'';}catch(e){return '';}})()"

    /**
     * WebView.evaluateJavascript 의 결과를 실제 문자열로 푼다.
     * 결과는 JSON 문자열 리터럴(`"{\"version\":1…}"`)이거나 `null`·`""` 이고,
     * 혹시 인용 없이 원문이 오면 그대로 쓴다.
     */
    fun decodeReadResult(raw: String?): String? {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty() || t == "null") return null
        if (t.startsWith("\"")) {
            val decoded = runCatching {
                (Json.parseToJsonElement(t) as? JsonPrimitive)?.takeIf { it.isString }?.content
            }.getOrNull() ?: return null
            return decoded.ifBlank { null }
        }
        return t.ifBlank { null }
    }

    /** 웹뷰에서 읽은 세이브를 네이티브에 넣을지 판단한 결과 */
    data class Decision(
        val apply: Boolean,
        val reason: String,
        val state: SaveState? = null,
    )

    /**
     * 웹뷰 세이브를 받아들일지 판단한다.
     * · 빈 값·JSON 아님·포켓루틴 형식 아님 → 넣지 않는다(웹앱이 아직 안 떴거나 깨진 경우)
     * · 기록·도감·코인이 전부 빈 '새 세이브' → 넣지 않는다(앱을 처음 켠 화면이 진짜 세이브를 덮어쓰는 사고 방지)
     * · 지금 네이티브 세이브와 내용이 같으면 → 넣지 않는다(쓸데없는 저장·위젯 갱신 방지)
     */
    fun decide(webText: String?, native: SaveState): Decision {
        if (webText.isNullOrBlank()) return Decision(false, "웹뷰 세이브가 비어 있음")
        if (webText.trim() == "null") return Decision(false, "웹뷰 세이브가 비어 있음")
        val raw = SaveCodec.parse(webText) ?: return Decision(false, "웹뷰 세이브가 JSON 이 아님")
        val v = SaveCodec.validateSave(raw)
        if (!v.ok) return Decision(false, "웹뷰 세이브 형식 오류: ${v.errors.joinToString(" / ")}")
        val normalized = v.normalized ?: return Decision(false, "웹뷰 세이브를 읽지 못함")
        if (looksEmpty(normalized)) return Decision(false, "웹뷰 세이브가 빈 상태(덮어쓰지 않음)")
        if (signature(normalized) == signature(native)) return Decision(false, "이미 같은 세이브")
        return Decision(true, "웹뷰 세이브 적용", normalized)
    }

    /**
     * 웹뷰 세이브를 이 기기에 넣을 때의 최종 상태.
     * 부모님 비밀번호(`security`)와 Drive 동기화 설정(`sync`)은 기기별 값이라 **네이티브 것을 그대로 지킨다**
     * (파일에서 불러오기 `applyImport` 와 같은 규칙). 오늘 날짜도 이 기기의 오늘로 맞춘다.
     */
    fun mergeForNative(web: SaveState, native: SaveState, todayKey: String = Util.dateKey()): SaveState {
        val keepSecurity = native.security
        val keepSync = native.sync
        web.security = keepSecurity
        web.sync = keepSync
        web.meta.activeDate = todayKey
        return web
    }

    /** 기록·도감·코인이 모두 비어 있는 '새 세이브'인지 */
    fun looksEmpty(s: SaveState): Boolean {
        val noItems = s.dailyLogs.values.all { it.items.isEmpty() }
        val noDex = s.pokemon.pokedex.isEmpty()
        val noCurrent = s.pokemon.current?.speciesId == null
        return noItems && noDex && noCurrent && s.coins <= 0
    }

    /**
     * 내용 비교용 지문 — 저장할 때마다 달라지는 값(`exportedAt`·`meta.savedAt`·`meta.lastOpenedAt`)은 빼고 본다.
     * 이 값들이 다르다고 세이브를 다시 저장하면 웹뷰를 열 때마다 쓸데없이 덮어쓰게 된다.
     */
    fun signature(s: SaveState): String = signatureOf(SaveCodec.storageJson(s))

    /** 위 지문과 같은 규칙을 JSON 트리에서 바로 계산한다(테스트에서도 쓴다). */
    fun signatureOf(root: JsonObject): String {
        val copy = root.toMutableMap()
        copy.remove("exportedAt")
        val meta = (copy["meta"] as? JsonObject)?.toMutableMap()?.apply {
            remove("savedAt")
            remove("lastOpenedAt")
        }
        if (meta != null) copy["meta"] = JsonObject(meta)
        return JsonObject(copy).toString()
    }

    /** JS 문자열 리터럴 — 따옴표·역슬래시·줄바꿈·U+2028/2029 까지 안전하게 */
    fun jsString(s: String): String {
        val sb = StringBuilder(s.length + 16)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                '<' -> sb.append("\\u003c") // 스크립트로 주입될 때 태그로 읽히지 않게
                else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
