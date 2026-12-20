package io.github.jeonghunkim85.pokeroutine

import androidx.compose.material3.SnackbarDuration
import io.github.jeonghunkim85.pokeroutine.ui.PokeToast
import io.github.jeonghunkim85.pokeroutine.ui.PokeToastVisuals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * v2.1.4 — 도감 마일스톤 코인 지급 알림이 다른 알림·연출에 덮여 사라지지 않게 한 점검.
 *
 * 이전(v2.1.3)에는 AppViewModel.message 상태 하나만 있어서
 *  · refresh() 가 “도감 등록 → 목표 달성 → 도감 마일스톤”을 연달아 say 하면 마지막 하나만 남았고,
 *  · 이상한 사탕·과거 소급처럼 refresh() 뒤에 자기 메시지를 say 하면 마일스톤 메시지가 통째로 덮였으며,
 *  · 같은 refresh() 가 띄운 부화·진화·졸업 EventDialog(별도 창)가 스낵바를 가려 4초 뒤 사라졌다.
 * 이 테스트는 그 셋이 다시 생기지 않았는지 소스와 순수 함수로 확인한다.
 */
class MilestoneNoticeTest {

    private fun source(name: String): String {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
        assumeTrue("UI 소스 폴더를 찾지 못해 점검을 건너뜁니다", root != null)
        val file = root!!.walkTopDown().firstOrNull { it.isFile && it.name == name }
        assumeTrue("$name 를 찾지 못해 점검을 건너뜁니다", file != null)
        return file!!.readText()
    }

    @Test
    fun `마일스톤 알림은 금색·긴 표시 시간(LONG)이고 일반 알림은 SHORT 다`() {
        assertEquals(SnackbarDuration.Long, PokeToastVisuals.durationFor(PokeToast.KIND_MILESTONE))
        assertEquals(SnackbarDuration.Short, PokeToastVisuals.durationFor(PokeToast.KIND_INFO))
        val v = PokeToastVisuals.of(PokeToast(7, "🎉 도감 10마리 달성! +200 🪙", PokeToast.KIND_MILESTONE))
        assertEquals("🎉 도감 10마리 달성! +200 🪙", v.message)
        assertEquals(SnackbarDuration.Long, v.duration)
        val components = source("Components.kt")
        val theme = source("Theme.kt")
        assertTrue("마일스톤 종류를 금색으로 가른다", components.contains("PokeColors.milestoneBg"))
        assertTrue("금색 배경 #FBBF24", theme.contains("val milestoneBg = Color(0xFFFBBF24)"))
        assertTrue("진한 갈색 글자 #3F1D00", theme.contains("val milestoneText = Color(0xFF3F1D00)"))
    }

    @Test
    fun `AppViewModel 은 알림을 단일 상태가 아니라 큐에 쌓는다`() {
        val vm = source("AppViewModel.kt")
        assertTrue("toasts 큐 상태", vm.contains("var toasts: List<PokeToast> by mutableStateOf(emptyList())"))
        assertTrue("큐에 넣는다", vm.contains("ToastQueue.enqueue(toasts, PokeToast(toastSeq, msg, kind))"))
        assertTrue("꺼낸다", vm.contains("ToastQueue.consume(toasts, id)"))
        assertFalse("옛 단일 message 대입이 남아 있으면 덮인다", vm.contains("message = text"))
        assertFalse("옛 message = null 이 남아 있으면 큐 전체가 지워진다", vm.contains("message = null"))
    }

    @Test
    fun `refresh 는 announce 여부와 상관없이 도감 마일스톤 알림을 큐에 넣는다`() {
        val vm = source("AppViewModel.kt")
        val start = vm.indexOf("fun refresh(announce: Boolean = true)")
        val end = vm.indexOf("fun say(text: String", start)
        assertTrue(start > 0 && end > start)
        val body = vm.substring(start, end)
        val announceAt = body.indexOf("if (announce) {")
        val milestoneAt = body.indexOf("sayMilestones(dexBonus)")
        assertTrue("refresh 가 sayMilestones(dexBonus) 를 부른다", milestoneAt > 0)
        assertTrue("마일스톤 알림은 if (announce) 블록 밖에서 항상 불린다", milestoneAt < announceAt)
        assertFalse("예전처럼 마지막 마일스톤 하나만 .last() 로 띄우지 않는다", body.contains("milestones.last()"))
        // 사탕·과거 소급은 refresh() 뒤에 자기 메시지를 say 해도 큐라서 둘 다 보인다
        assertTrue(vm.contains("refresh()\n                say(\"🍬 이상한 사탕 사용!"))
        assertTrue(vm.contains("refresh()\n        if (granted > 0) say(\"소급 반영"))
        // 시작·구버전 이전 경로에서도 마일스톤 알림을 빠뜨리지 않는다
        assertTrue("init", vm.contains("sayMilestones(dexBonus)\n            loading = false"))
        assertTrue("retryLegacyIfNeeded", vm.contains("val legacyDexBonus = Shop.reconcileDexMilestone(state)"))
        assertTrue("retryLegacyIfNeeded", vm.contains("sayMilestones(legacyDexBonus)"))
    }

    @Test
    fun `MainActivity 는 알림을 하나씩 보여 주고 이벤트 창이 닫힌 뒤에 띄운다`() {
        val main = source("MainActivity.kt")
        assertTrue(main.contains("val headToast = vm.toasts.firstOrNull()"))
        assertTrue(main.contains("LaunchedEffect(headToast?.id)"))
        assertTrue("부화·진화·졸업 창이 떠 있으면 기다린다", main.contains("while (vm.eventQueue.isNotEmpty()) delay(120)"))
        assertTrue(main.contains("snackbar.showSnackbar(PokeToastVisuals.of(item))"))
        assertTrue(main.contains("vm.consumeMessage(item.id)"))
        assertFalse("옛 단일 message 효과가 남아 있다", main.contains("LaunchedEffect(vm.message)"))
    }
}
