package io.github.jeonghunkim85.pokeroutine.drive

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 동기화 '판단'만 모아 둔 순수 함수 모음 — 웹앱 `js/sync.js` 의 `planSync` / `hashOf` / `fmtTime` /
 * `syncStatusText` 를 그대로 옮겼다. Android API 를 쓰지 않으므로 JVM 단위 테스트로 규칙을 고정한다.
 */
object DriveSyncLogic {

    /* planSync 결과 */
    const val ACT_UPLOAD = "upload"     // Drive 에 파일이 아직 없음 → 새로 올린다
    const val ACT_PUSH = "push"         // 이 기기가 더 최신 → 올린다
    const val ACT_PULL = "pull"         // Drive 가 더 최신 → 내려받는다
    const val ACT_CONFLICT = "conflict" // 양쪽 다 마지막 동기화 뒤에 바뀜 → 물어본다
    const val ACT_SAME = "same"         // 바뀐 것이 없음

    /** 시각 비교에서 무시할 오차(ms) — 웹과 같은 1초 */
    const val TOLERANCE_MS = 1000L

    /**
     * remoteTime(Drive 파일 modifiedTime) / lastSyncAt(마지막 동기화) / localSaved(이 기기 마지막 저장)을 비교한다.
     * 웹 `planSync` 와 같은 규칙·같은 반환값을 쓴다.
     */
    fun planSync(remoteTime: String?, lastSyncAt: String?, localSaved: String?): String {
        val remote = parseIso(remoteTime)
        if (remote <= 0L) return ACT_UPLOAD
        val last = parseIso(lastSyncAt)
        val local = parseIso(localSaved)
        val remoteNewer = last <= 0L || remote > last + TOLERANCE_MS
        val localChanged = last <= 0L || local > last + TOLERANCE_MS
        if (remoteNewer && localChanged) return ACT_CONFLICT
        if (remoteNewer) return ACT_PULL
        if (localChanged) return ACT_PUSH
        return ACT_SAME
    }

    /** ISO-8601 문자열 → epoch millis. 못 읽으면 0(웹의 new Date(invalid) → NaN 대신 '없음'으로 다룬다). */
    fun parseIso(iso: String?): Long {
        val s = iso?.trim().orEmpty()
        if (s.isEmpty()) return 0L
        return try {
            Instant.parse(s).toEpochMilli()
        } catch (e: Exception) {
            try {
                ZonedDateTime.parse(s).toInstant().toEpochMilli()
            } catch (e2: Exception) {
                try {
                    // 오프셋이 없는 값(예: 2026-12-15T11:03:22.123)은 기기 시간대로 읽는다
                    java.time.LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } catch (e3: Exception) {
                    0L
                }
            }
        }
    }

    /** 웹 `hashOf`(djb2) 와 같은 값 — 내용이 그대로면 자동 백업을 건너뛰는 데 쓴다. */
    fun hashOf(text: String): String {
        var h = 5381L
        for (ch in text) {
            h = (h * 33) xor ch.code.toLong()
            h = h and 0xFFFFFFFFL
        }
        return h.toString()
    }

    private val DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

    /** "12/15 11:03" — 웹과 같이 기기 시간대로 보여 준다. 값이 없으면 "—". */
    fun fmtTime(iso: String?): String {
        val ms = parseIso(iso)
        if (ms <= 0L) return "—"
        return try {
            DISPLAY.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
        } catch (e: Exception) {
            "—"
        }
    }

    /** 설정 카드에 쓰는 한 줄 상태 — 웹 `syncStatusText` 와 같은 문구 규칙. */
    fun statusText(enabled: Boolean, connected: Boolean, lastSyncAt: String?, driveModifiedTime: String?, autoSync: Boolean): String {
        if (!enabled) return "Drive 동기화 꺼짐 · 이 기기에만 저장"
        if (!connected) return "마지막 백업 ${fmtTime(lastSyncAt)} · Google 연결 필요"
        if (parseIso(lastSyncAt) <= 0L) return "연결됨 · 아직 백업 전"
        return "마지막 백업 ${fmtTime(lastSyncAt)} · Drive ${fmtTime(driveModifiedTime)}${if (autoSync) " · 자동" else ""}"
    }
}
