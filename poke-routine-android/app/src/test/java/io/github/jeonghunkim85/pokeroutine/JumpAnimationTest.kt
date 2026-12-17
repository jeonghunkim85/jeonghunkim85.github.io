package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.ui.jumpFrame
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 포켓몬 탭 점프 — 웹앱 css `@keyframes jump`(.55s) 와 같은 궤도인지 확인한다.
 * 0% (0, 1) → 32% (-26dp, 1.06) → 62% (0, 0.97) → 80% (-8dp) → 100% (0, 1)
 */
class JumpAnimationTest {

    private fun y(v: Float) = jumpFrame(v).first
    private fun s(v: Float) = jumpFrame(v).second

    @Test
    fun `점프 궤도 - 키프레임 지점의 높이와 배율이 웹앱과 같다`() {
        assertEquals(0f, y(0f), 0.01f)
        assertEquals(1f, s(0f), 0.001f)

        assertEquals(-26f, y(0.32f), 0.01f)
        assertEquals(1.06f, s(0.32f), 0.001f)

        assertEquals(0f, y(0.62f), 0.01f)
        assertEquals(0.97f, s(0.62f), 0.001f)

        assertEquals(-8f, y(0.80f), 0.01f)

        assertEquals(0f, y(1f), 0.01f)
        assertEquals(1f, s(1f), 0.001f)
    }

    @Test
    fun `점프 궤도 - 시작과 끝 사이는 단조롭게 이어진다`() {
        var prev = y(0f)
        var ascending = true
        var i = 0
        while (i <= 32) {
            val cur = y(i / 100f)
            if (cur > prev + 0.01f) ascending = false
            prev = cur
            i += 2
        }
        assertEquals(true, ascending) // 0~32% 는 계속 올라간다
    }

    @Test
    fun `점프 궤도 - 범위를 벗어난 값에도 값이 깨지지 않는다`() {
        assertEquals(0f, y(-1f), 0.01f)
        assertEquals(1f, s(-1f), 0.001f)
        assertEquals(0f, y(2f), 0.01f)
        assertEquals(1f, s(2f), 0.001f)
        assertFalseNaNs()
    }

    private fun assertFalseNaNs() {
        for (i in -5..15) {
            val f = i / 10f
            assertEquals(false, y(f).isNaN())
            assertEquals(false, s(f).isNaN())
        }
    }
}
