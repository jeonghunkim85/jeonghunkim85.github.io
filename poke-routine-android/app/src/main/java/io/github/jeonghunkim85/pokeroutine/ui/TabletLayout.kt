package io.github.jeonghunkim85.pokeroutine.ui

/**
 * 태블릿 레이아웃 분기 규칙 — 한 곳에 모아 두고 단위 테스트로 지킨다.
 *
 * · 폰(`screenWidthDp < 600`): 기존 하단 `NavigationBar` 레이아웃을 **그대로** 쓴다.
 * · 태블릿(`>= 600`): 좌측 `NavigationRail` + 넓은 본문. 가로/세로 모두 레일을 유지한다.
 * · 넓은 태블릿(`>= 900`, 가로 태블릿·DeX): 오늘 화면 2단(스테이지·이번 주 | 체크리스트),
 *   도감 3단(필터 | 그리드 | 상세).
 *
 * 목업 `_work/tablet-mockup/`(시안 A) 의 치수를 그대로 옮겼다 — 레일 96dp(가로)·88dp(세로),
 * 스테이지 열 452dp 상한, 도감 필터 158dp · 상세 300dp · 그리드 5~6열.
 */
object TabletLayout {

    /** 이 폭부터 태블릿(레일) 레이아웃 — 폰은 이 값 미만이라 예전 화면 그대로다. */
    const val TABLET_MIN_DP = 600

    /** 이 폭부터 2단·3단(넓은 태블릿·가로·DeX) */
    const val WIDE_MIN_DP = 900

    const val RAIL_WIDTH_DP = 96
    const val RAIL_WIDTH_COMPACT_DP = 88

    /** 스테이지 카드(왼쪽 열) 폭 상한 — 목업 452dp */
    const val STAGE_PANE_MAX_DP = 452

    /** 본문이 지나치게 넓어지지 않게 하는 최대 폭(가운데 정렬) */
    const val CONTENT_MAX_DP = 1120
    const val SETTINGS_MAX_DP = 1024
    const val HISTORY_MAX_DP = 980

    const val DEX_FILTER_DP = 158
    const val DEX_DETAIL_DP = 300

    fun isTablet(widthDp: Int): Boolean = widthDp >= TABLET_MIN_DP

    /**
     * 분기에 쓰는 '기기 폭' — 지금 화면 폭과 기기의 가장 좁은 폭 중 작은 쪽.
     * 폰을 가로로 돌려 900dp 를 넘겨도 폰 화면(하단바)을 그대로 유지하기 위해서다.
     * 태블릿(가장 좁은 폭 ≥ 600dp)은 세로·가로 모두 태블릿 레이아웃을 쓴다.
     */
    fun deviceWidthForBranch(widthDp: Int, smallestWidthDp: Int): Int =
        if (smallestWidthDp > 0) minOf(widthDp, smallestWidthDp) else widthDp

    /** 레일 폭 — 넓은 화면 96dp(아이콘+라벨), 좁은 태블릿 88dp */
    fun railWidthDp(widthDp: Int): Int = if (isWide(widthDp)) RAIL_WIDTH_DP else RAIL_WIDTH_COMPACT_DP

    /** 오늘 화면 단 수 — 폰 1단, 세로 태블릿 1단, 넓은 태블릿 2단 */
    fun todayColumns(widthDp: Int): Int = if (isWide(widthDp)) 2 else 1

    /**
     * 2단일 때 왼쪽(스테이지·이번 주) 열 폭.
     * 목업처럼 452dp 를 상한으로 두되, 화면이 좁으면 본문의 42% 까지 줄인다.
     */
    fun stagePaneWidthDp(contentWidthDp: Int): Int {
        if (contentWidthDp <= 0) return STAGE_PANE_MAX_DP
        val share = (contentWidthDp * 0.42f).toInt()
        return maxOf(280, minOf(STAGE_PANE_MAX_DP, share))
    }

    /** 도감 그리드 열 수 — 목업 6열, 좁아지면 5·4열 */
    fun dexColumns(gridWidthDp: Int): Int = when {
        gridWidthDp >= 620 -> 6
        gridWidthDp >= 500 -> 5
        gridWidthDp >= 380 -> 4
        else -> 3
    }

    /** 도감 좌우 패널(필터·상세)을 같은 화면에 두는지 */
    fun dexShowsSidePanels(widthDp: Int): Boolean = isWide(widthDp)

    /** 본문 최대 폭 — 넓은 태블릿에서 글줄이 너무 길어지지 않게 */
    fun contentMaxWidthDp(widthDp: Int): Int = minOf(widthDp, CONTENT_MAX_DP)

    fun isWide(widthDp: Int): Boolean = widthDp >= WIDE_MIN_DP

    fun isPortraitTablet(widthDp: Int): Boolean = isTablet(widthDp) && !isWide(widthDp)
}
