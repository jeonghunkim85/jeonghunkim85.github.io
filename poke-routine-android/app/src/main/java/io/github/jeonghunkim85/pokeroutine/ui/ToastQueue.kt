package io.github.jeonghunkim85.pokeroutine.ui

/**
 * 화면 아래 토스트(스낵바)로 차례대로 띄우는 알림 한 줄 — v2.1.4.
 *
 * 예전(v2.1.3 이하)에는 AppViewModel.message 상태 하나만 있어서:
 *  · 한 번의 갱신(refresh)에서 "🎓 도감 등록" → "🎉 오늘 목표 달성" → "🎉 도감 10마리 달성" 처럼
 *    say() 가 연달아 불리면 Compose 가 다시 그리기 전에 마지막 것만 남아 앞의 알림이 사라졌고,
 *  · 이상한 사탕 사용(useItem) · 과거 소급(finishRetro)은 refresh() 직후 자기 메시지를 say 해서
 *    refresh() 가 띄우려던 도감 마일스톤 알림을 통째로 덮어썼다.
 * 이제 모든 알림을 도착 순서대로 큐에 쌓고 화면(MainActivity)이 하나씩 꺼내 보여 준다.
 */
data class PokeToast(
    val id: Long,
    val text: String,
    val kind: String = KIND_INFO,
) {
    companion object {
        const val KIND_INFO = "info"
        /** 도감 마일스톤 코인 지급 축하 — 금색 · 긴 표시 시간 */
        const val KIND_MILESTONE = "milestone"
    }
}

/** 알림 큐의 순수 규칙(Android 의존 없음) — 단위 테스트로 검증한다 */
object ToastQueue {
    /** 너무 많이 쌓이지 않게 — 넘치면 오래된 것부터 버린다 */
    const val MAX = 12

    fun enqueue(list: List<PokeToast>, item: PokeToast): List<PokeToast> {
        if (item.text.isBlank()) return list
        val next = list + item
        return if (next.size > MAX) next.takeLast(MAX) else next
    }

    /** 맨 앞 알림을 꺼낸다. id 를 주면 그 알림이 아직 맨 앞일 때만 꺼낸다(이미 지난 알림을 잘못 지우지 않게) */
    fun consume(list: List<PokeToast>, id: Long? = null): List<PokeToast> {
        if (list.isEmpty()) return list
        if (id == null) return list.drop(1)
        return if (list.first().id == id) list.drop(1) else list.filterNot { it.id == id }
    }
}
