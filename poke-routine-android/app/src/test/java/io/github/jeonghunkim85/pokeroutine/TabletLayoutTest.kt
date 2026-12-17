package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.ui.TabletLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 태블릿 레이아웃 분기 테스트 — v2.0.8 목업(시안 A)의 경계값.
 *
 * 가장 중요한 규칙 하나: **폰(< 600dp)은 예전 화면 그대로**여야 한다.
 * 그래서 599dp 이하 어디에서도 태블릿 분기(레일·2단·필터 패널)가 켜지지 않는지 함께 확인한다.
 */
class TabletLayoutTest {

    @Test
    fun `폰 폭에서는 태블릿 분기가 절대 켜지지 않는다`() {
        for (w in 200..599) {
            assertFalse("${w}dp 에서 태블릿으로 갈라짐", TabletLayout.isTablet(w))
            assertFalse("${w}dp 에서 넓은 화면으로 갈라짐", TabletLayout.isWide(w))
            assertEquals("${w}dp 오늘 화면은 1단이어야 함", 1, TabletLayout.todayColumns(w))
            assertFalse("${w}dp 에서 도감 좌우 패널이 켜짐", TabletLayout.dexShowsSidePanels(w))
            assertFalse("${w}dp 이 세로 태블릿으로 판정됨", TabletLayout.isPortraitTablet(w))
        }
    }

    @Test
    fun `태블릿 경계는 600dp, 넓은 화면 경계는 900dp`() {
        assertFalse(TabletLayout.isTablet(599))
        assertTrue(TabletLayout.isTablet(600))
        assertFalse(TabletLayout.isWide(899))
        assertTrue(TabletLayout.isWide(900))
    }

    @Test
    fun `레일 폭 - 가로 태블릿 96dp, 세로 태블릿 88dp`() {
        assertEquals(88, TabletLayout.railWidthDp(600))
        assertEquals(88, TabletLayout.railWidthDp(800))
        assertEquals(96, TabletLayout.railWidthDp(900))
        assertEquals(96, TabletLayout.railWidthDp(1280))
    }

    @Test
    fun `오늘 화면 - 세로 태블릿은 1단, 가로 태블릿은 2단`() {
        assertEquals(1, TabletLayout.todayColumns(600))
        assertEquals(1, TabletLayout.todayColumns(899))
        assertEquals(2, TabletLayout.todayColumns(900))
        assertEquals(2, TabletLayout.todayColumns(1280))
        assertTrue(TabletLayout.isPortraitTablet(800))
        assertFalse(TabletLayout.isPortraitTablet(1000))
    }

    @Test
    fun `스테이지 열 - 목업 452dp 상한, 좁으면 본문의 42퍼센트`() {
        /* 1280 레일 96 → 본문 1184 : 상한 452 */
        assertEquals(452, TabletLayout.stagePaneWidthDp(1184))
        /* 1000 레일 96 → 본문 904 : 42% = 379 */
        assertEquals(379, TabletLayout.stagePaneWidthDp(904))
        /* 아주 좁으면 280 아래로 내려가지 않는다 */
        assertEquals(280, TabletLayout.stagePaneWidthDp(400))
        /* 남는 오른쪽(체크리스트)이 최소한 왼쪽보다 넓도록 상한이 본문의 절반을 넘지 않는다 */
        for (w in 600..1600 step 50) {
            val left = TabletLayout.stagePaneWidthDp(w)
            assertTrue("${w}dp 에서 왼쪽 열($left)이 절반을 넘음", left <= maxOf(280, w / 2))
        }
    }

    @Test
    fun `도감 그리드 - 넓을수록 6열까지`() {
        assertEquals(6, TabletLayout.dexColumns(700))
        assertEquals(5, TabletLayout.dexColumns(520))
        assertEquals(4, TabletLayout.dexColumns(400))
        assertEquals(3, TabletLayout.dexColumns(320))
        /* 폭이 커지면 열이 줄어드는 일은 없다 */
        var prev = 0
        for (w in 200..1400 step 10) {
            val c = TabletLayout.dexColumns(w)
            assertTrue("${w}dp 에서 열 수가 줄어듦", c >= prev)
            prev = c
        }
    }

    @Test
    fun `도감 좌우 패널은 넓은 태블릿에서만`() {
        assertFalse(TabletLayout.dexShowsSidePanels(600))
        assertFalse(TabletLayout.dexShowsSidePanels(899))
        assertTrue(TabletLayout.dexShowsSidePanels(900))
        assertEquals(158, TabletLayout.DEX_FILTER_DP)
        assertEquals(300, TabletLayout.DEX_DETAIL_DP)
    }

    @Test
    fun `폰을 가로로 돌려도 폰 화면을 유지한다`() {
        /* 폰(가장 좁은 폭 412dp)을 가로로 돌리면 지금 폭은 915dp 지만 폰 분기여야 한다 */
        assertEquals(412, TabletLayout.deviceWidthForBranch(915, 412))
        assertFalse(TabletLayout.isTablet(TabletLayout.deviceWidthForBranch(915, 412)))
        /* 태블릿(가장 좁은 폭 800dp)은 세로·가로 모두 태블릿 분기 */
        assertEquals(800, TabletLayout.deviceWidthForBranch(800, 800))
        assertTrue(TabletLayout.isTablet(TabletLayout.deviceWidthForBranch(800, 800)))
        assertEquals(800, TabletLayout.deviceWidthForBranch(1280, 800))
        assertTrue(TabletLayout.isTablet(TabletLayout.deviceWidthForBranch(1280, 800)))
        /* 600dp 태블릿도 양쪽 방향에서 태블릿 */
        assertTrue(TabletLayout.isTablet(TabletLayout.deviceWidthForBranch(960, 600)))
        assertTrue(TabletLayout.isTablet(TabletLayout.deviceWidthForBranch(600, 600)))
        /* 폭을 모르면(0) 지금 창 폭을 그대로 쓴다 */
        assertEquals(768, TabletLayout.deviceWidthForBranch(768, 0))
    }

    @Test
    fun `본문 최대 폭 - 넓은 화면에서 글줄이 길어지지 않게`() {
        assertEquals(800, TabletLayout.contentMaxWidthDp(800))
        assertEquals(TabletLayout.CONTENT_MAX_DP, TabletLayout.contentMaxWidthDp(1600))
        assertTrue(TabletLayout.SETTINGS_MAX_DP <= TabletLayout.CONTENT_MAX_DP)
        assertTrue(TabletLayout.HISTORY_MAX_DP <= TabletLayout.CONTENT_MAX_DP)
    }
}
