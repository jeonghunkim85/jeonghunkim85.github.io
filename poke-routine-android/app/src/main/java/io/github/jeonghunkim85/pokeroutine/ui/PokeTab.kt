package io.github.jeonghunkim85.pokeroutine.ui

/**
 * 하단바(폰)와 좌측 레일(태블릿)이 함께 쓰는 탭.
 * `label` 은 폰 하단바 문구 그대로이고, `shortLabel` 은 목업(시안 A) 레일의 짧은 이름이다.
 */
enum class PokeTab(val label: String, val shortLabel: String, val icon: String) {
    TODAY("오늘 할 일", "오늘", "✅"),
    RECORD("월별 기록", "월별", "📅"),
    HISTORY("기록", "기록", "📜"),
    DEX("도감", "도감", "📖"),
    BATTLE("배틀", "배틀", "⚔️"),
    SETTINGS("설정", "설정", "⚙️"),
}
