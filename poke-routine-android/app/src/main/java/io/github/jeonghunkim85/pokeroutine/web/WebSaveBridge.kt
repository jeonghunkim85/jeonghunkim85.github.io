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
 * 두 화면은 같은 세이브 JSON(스키마 2 — ⚔️ 배틀 블록 포함)을 쓰므로, 모드를 바꿀 때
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
     * 첫 로드 주소 — 매번 시각(`t=`)을 붙인다(v2.0.12).
     * 웹뷰가 HTTP 캐시·서비스 워커와 별개로 들고 있는 예전 응답과 아예 다른 주소가 되어,
     * 첫 화면부터 지금 올라가 있는 웹앱을 받아 온다.
     */
    fun cacheBustedUrl(now: Long = System.currentTimeMillis()): String {
        val sep = if (APP_URL.contains('?')) '&' else '?'
        return APP_URL + sep + "t=" + now
    }

    /**
     * localStorage 에 세이브를 넣고 페이지를 새로고침하는 스크립트.
     * 주입이 끝나면 항상 reload 하므로, 웹앱이 먼저 뜬 상태(기본 세이브)여도 곧 우리 세이브로 다시 그려진다.
     */
    fun injectScript(storageText: String): String =
        "(function(){try{localStorage.setItem(${jsString(SAVE_KEY)},${jsString(storageText)});}catch(e){}location.reload();})()"

    /**
     * 구버전 PWA Service Worker·CacheStorage 를 지우고, 세이브를 넣은 뒤, 캐시를 비운 주소로 다시 연다(v2.0.11).
     *
     * `WebView.clearCache(true)` 와 `LOAD_NO_CACHE` 는 **HTTP 캐시**만 다룬다. 이미 등록된 서비스 워커(`sw.js`)가
     * `CacheStorage` 에 물고 있는 예전 `index.html`·`css/app.css` 는 그대로 남아, 웹앱을 고쳐 올려도 태블릿 웹뷰가
     * 계속 예전 화면(CSS)을 그렸다. 웹뷰 모드에는 오프라인 캐시가 필요 없으므로(네이티브 세이브가 있다)
     * 웹뷰 모드에 들어올 때마다 워커를 해제하고 저장소를 비운다.
     *
     * `unregister()`·`caches.delete()` 는 **Promise** 라서, 반드시 `await` 가 끝난 뒤에 새로고침해야 한다.
     * 동기 `location.reload()` 를 먼저 부르면 삭제가 끝나기 전에 페이지가 다시 떠 또 구버전 워커에 걸린다.
     * (아무 일도 없을 때를 대비해 4초 안전장치를 두어, 삭제가 응답하지 않아도 화면이 멈춰 있지 않게 한다.)
     *
     * 캐시를 비운 표시로 주소에 `?v=<시각>` 을 붙인다. 웹앱 서비스 워커가 `ignoreSearch` 로 캐시를 찾으므로
     * 쿼리만으로는 부족하지만(그래서 워커를 지운다), 주소가 매번 달라지면 웹뷰의 남은 캐시 항목과도 겹치지 않는다.
     */
    fun resetCacheScript(storageText: String): String {
        val key = jsString(SAVE_KEY)
        val save = jsString(storageText)
        return """
            (async function(){
              var key = $key, save = $save, reopened = false;
              function reopen(){
                if (reopened) return;
                reopened = true;
                try { localStorage.setItem(key, save); } catch(e) {}
                try { location.replace(location.pathname + '?v=' + Date.now()); }
                catch(e) { try { location.reload(); } catch(e2) {} }
              }
              var purge = (async function(){
                try {
                  if ('serviceWorker' in navigator) {
                    var regs = await navigator.serviceWorker.getRegistrations();
                    await Promise.all(regs.map(function(r){ return r.unregister(); }));
                  }
                } catch(e) {}
                try {
                  if (typeof caches !== 'undefined' && caches.keys) {
                    var names = await caches.keys();
                    await Promise.all(names.map(function(n){ return caches.delete(n); }));
                  }
                } catch(e) {}
              })();
              try { await Promise.race([purge, new Promise(function(done){ setTimeout(done, 4000); })]); } catch(e) {}
              reopen();
            })();
        """.trimIndent()
    }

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
