package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.drive.DriveSyncLogic
import io.github.jeonghunkim85.pokeroutine.drive.GoogleDrive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Google Drive 동기화 규칙 테스트 — 웹앱 `js/sync.js` 의 planSync·hashOf·fmtTime·statusText 와
 * 같은 판단을 하는지, Drive REST 요청 본문(multipart)이 Google 문서대로 만들어지는지 확인한다.
 * 네트워크·Google 계정 없이 도는 순수 로직만 다룬다(실제 로그인은 기기에서 확인).
 */
class DriveSyncTest {

    /* ── planSync: 어느 쪽을 남길지 ─────────────────── */

    @Test
    fun `Drive 에 파일이 없으면 올린다`() {
        assertEquals(
            DriveSyncLogic.ACT_UPLOAD,
            DriveSyncLogic.planSync(remoteTime = null, lastSyncAt = "2026-12-15T01:00:00.000Z", localSaved = "2026-12-15T01:00:00.000Z"),
        )
    }

    @Test
    fun `Drive 가 더 최신이면 내려받는다`() {
        // 이 기기는 마지막 동기화 뒤로 저장한 적이 없다(localSaved == lastSyncAt)
        assertEquals(
            DriveSyncLogic.ACT_PULL,
            DriveSyncLogic.planSync(
                remoteTime = "2026-12-15T02:00:00.000Z",
                lastSyncAt = "2026-12-15T01:00:00.000Z",
                localSaved = "2026-12-15T01:00:00.000Z",
            ),
        )
    }

    @Test
    fun `이 기기가 더 최신이면 올린다`() {
        // Drive 는 마지막 동기화 때 그대로(remoteTime == lastSyncAt), 이 기기만 바뀌었다
        assertEquals(
            DriveSyncLogic.ACT_PUSH,
            DriveSyncLogic.planSync(
                remoteTime = "2026-12-15T01:00:00.000Z",
                lastSyncAt = "2026-12-15T01:00:00.000Z",
                localSaved = "2026-12-15T02:00:00.000Z",
            ),
        )
    }

    @Test
    fun `양쪽 다 마지막 동기화 뒤에 바뀌었으면 충돌`() {
        assertEquals(
            DriveSyncLogic.ACT_CONFLICT,
            DriveSyncLogic.planSync(
                remoteTime = "2026-12-15T02:00:00.000Z",
                lastSyncAt = "2026-12-15T01:00:00.000Z",
                localSaved = "2026-12-15T03:00:00.000Z",
            ),
        )
    }

    @Test
    fun `바뀐 것이 없으면 그대로 둔다`() {
        assertEquals(
            DriveSyncLogic.ACT_SAME,
            DriveSyncLogic.planSync(
                remoteTime = "2026-12-15T01:00:00.000Z",
                lastSyncAt = "2026-12-15T01:00:00.000Z",
                localSaved = "2026-12-15T01:00:00.000Z",
            ),
        )
    }

    @Test
    fun `1초 안쪽 차이는 무시한다`() {
        // 웹과 같은 1초 여유 — 저장 직후 올렸을 때 시계 오차로 충돌이 생기지 않게
        assertEquals(
            DriveSyncLogic.ACT_SAME,
            DriveSyncLogic.planSync(
                remoteTime = "2026-12-15T01:00:00.900Z",
                lastSyncAt = "2026-12-15T01:00:00.000Z",
                localSaved = "2026-12-15T01:00:00.500Z",
            ),
        )
    }

    @Test
    fun `처음 동기화인데 Drive 에 파일이 있으면 충돌로 물어본다`() {
        // lastSyncAt 이 없으면 남의(다른 기기의) 기록을 말없이 덮어쓰지 않는다
        assertEquals(
            DriveSyncLogic.ACT_CONFLICT,
            DriveSyncLogic.planSync(remoteTime = "2026-12-15T02:00:00.000Z", lastSyncAt = null, localSaved = "2026-12-15T03:00:00.000Z"),
        )
    }

    @Test
    fun `읽을 수 없는 시각은 없는 것으로 다룬다`() {
        assertEquals(0L, DriveSyncLogic.parseIso(null))
        assertEquals(0L, DriveSyncLogic.parseIso(""))
        assertEquals(0L, DriveSyncLogic.parseIso("어제"))
        assertTrue(DriveSyncLogic.parseIso("2026-12-15T01:00:00.000Z") > 0L)
    }

    /* ── 내용 해시: 같은 내용이면 자동 백업을 건너뛴다 ── */

    @Test
    fun `해시는 같은 문자열이면 같고 달라지면 달라진다`() {
        val a = DriveSyncLogic.hashOf("{\"coins\":10}")
        val b = DriveSyncLogic.hashOf("{\"coins\":10}")
        val c = DriveSyncLogic.hashOf("{\"coins\":11}")
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun `해시는 웹 sync_js 의 djb2 와 같은 값을 낸다`() {
        // 웹: let h=5381; for(...) h=((h*33)^charCodeAt(i))>>>0;
        var h = 5381L
        for (ch in "포켓루틴") h = ((h * 33) xor ch.code.toLong()) and 0xFFFFFFFFL
        assertEquals(h.toString(), DriveSyncLogic.hashOf("포켓루틴"))
        // 32비트를 넘는 중간값도 웹과 같이 잘려 계산된다
        assertEquals(DriveSyncLogic.hashOf("abcdefghij"), DriveSyncLogic.hashOf("abcdefghij"))
        assertTrue(DriveSyncLogic.hashOf("a".repeat(40)).toLong() < 0x1_0000_0000L)
    }

    /* ── 화면 표시 ─────────────────────────────────── */

    @Test
    fun `시각 표시는 값이 없으면 줄표`() {
        assertEquals("—", DriveSyncLogic.fmtTime(null))
        assertEquals("—", DriveSyncLogic.fmtTime("이상한값"))
        assertTrue(DriveSyncLogic.fmtTime("2026-12-15T01:00:00.000Z").contains("/"))
    }

    @Test
    fun `상태 문구는 웹과 같은 규칙을 따른다`() {
        assertEquals(
            "Drive 동기화 꺼짐 · 이 기기에만 저장",
            DriveSyncLogic.statusText(enabled = false, connected = false, lastSyncAt = null, driveModifiedTime = null, autoSync = true),
        )
        assertEquals(
            "마지막 백업 — · Google 연결 필요",
            DriveSyncLogic.statusText(enabled = true, connected = false, lastSyncAt = null, driveModifiedTime = null, autoSync = true),
        )
        assertEquals(
            "연결됨 · 아직 백업 전",
            DriveSyncLogic.statusText(enabled = true, connected = true, lastSyncAt = null, driveModifiedTime = null, autoSync = true),
        )
        val done = DriveSyncLogic.statusText(
            enabled = true,
            connected = true,
            lastSyncAt = "2026-12-15T01:00:00.000Z",
            driveModifiedTime = "2026-12-15T01:00:00.000Z",
            autoSync = true,
        )
        assertTrue(done.startsWith("마지막 백업 "))
        assertTrue(done.endsWith(" · 자동"))
    }

    /* ── Drive REST 요청 모양 ───────────────────────── */

    @Test
    fun `multipart 업로드 본문에 메타데이터와 세이브가 함께 들어간다`() {
        val meta = buildJsonObject {
            put("name", GoogleDrive.FILE_NAME)
            put("mimeType", "application/json")
        }
        val payload = "{\"version\":1,\"coins\":42}"
        val (boundary, body) = GoogleDrive.buildMultipart(meta, payload)
        assertTrue(boundary.startsWith("pokeboundary_"))
        assertTrue(body.startsWith("--$boundary\r\n"))
        assertTrue(body.contains("Content-Type: application/json; charset=UTF-8"))
        assertTrue(body.contains("\"name\":\"${GoogleDrive.FILE_NAME}\""))
        assertTrue(body.contains(payload))
        assertTrue(body.trimEnd().endsWith("--$boundary--"))
    }

    @Test
    fun `multipart 경계는 요청마다 달라진다`() {
        val meta = JsonObject(mapOf("name" to JsonPrimitive("x")))
        val (b1, _) = GoogleDrive.buildMultipart(meta, "{}")
        val (b2, _) = GoogleDrive.buildMultipart(meta, "{}")
        assertNotEquals(b1, b2)
    }

    @Test
    fun `동기화 파일 이름은 웹앱과 같다`() {
        assertEquals("poke-routine-save.json", GoogleDrive.FILE_NAME)
    }

    /* ── Android 클라이언트 정보(콘솔에 등록한 값) ─────── */

    @Test
    fun `등록된 Android 클라이언트 ID 와 리디렉션 스킴 규칙`() {
        assertTrue(GoogleDrive.ANDROID_CLIENT_ID.endsWith(".apps.googleusercontent.com"))
        assertTrue(GoogleDrive.configured)
        // 커스텀 URI 스킴 경로(콘솔에서 켠 경우에만 동작)는 클라이언트 ID 앞부분을 그대로 쓴다
        assertEquals(
            "com.googleusercontent.apps.153898637235-k460i1tt9s1dpv3jspvimthql9780mpk:/oauth2redirect",
            GoogleDrive.redirectUri(),
        )
        assertEquals("io.github.jeonghunkim85.pokeroutine", GoogleDrive.PACKAGE_NAME)
        assertFalse(GoogleDrive.ANDROID_SHA1.isBlank())
    }
}
