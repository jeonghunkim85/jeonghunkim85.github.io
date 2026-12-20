package io.github.jeonghunkim85.pokeroutine

import io.github.jeonghunkim85.pokeroutine.ui.showParentSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * v2.1.3 UI 점검.
 *
 * 1) 토스트(스낵바) 글자가 라이트·다크 모드 모두에서 읽히는지 — 테마의 surface/onSurface 반전에 기대지 않고
 *    명시적 고대비 색(#1E2430 배경 + #FFFFFF 글자)을 쓰는지 소스로 확인한다.
 * 2) 부모님 잠금을 풀기 전에는 부모님 전용 설정 카드(성장·배틀·고정 루틴·Drive·세이브)를 아예 그리지 않는지.
 * 3) 연습 모드가 꺼져 있으면 배틀 로비에 연습 카드·안내를 아예 그리지 않는지(존재 자체를 알 수 없게).
 */
class UiVisibilityTest {

    private fun source(name: String): String {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
        assumeTrue("UI 소스 폴더를 찾지 못해 점검을 건너뜁니다", root != null)
        val file = root!!.walkTopDown().firstOrNull { it.isFile && it.name == name }
        assumeTrue("$name 를 찾지 못해 점검을 건너뜁니다", file != null)
        return file!!.readText()
    }

    /* ── 1. 토스트 가독성 ─────────────────────────────── */

    @Test
    fun `토스트는 테마 색 반전에 기대지 않고 명시적 고대비 색으로 그린다`() {
        val components = source("Components.kt")
        val theme = source("Theme.kt")
        val main = source("MainActivity.kt")
        assertTrue("PokeSnackbarHost 가 있어야 한다", components.contains("fun PokeSnackbarHost("))
        /* v2.1.4 — 일반 토스트는 toastBg/toastText, 도감 마일스톤 축하는 milestoneBg/milestoneText 로 간다(둘 다 명시적 색) */
        assertTrue("배경은 명시적 toastBg", components.contains("PokeColors.toastBg"))
        assertTrue("글자는 명시적 toastText", components.contains("PokeColors.toastText"))
        assertTrue("어두운 캡슐 #1E2430", theme.contains("val toastBg = Color(0xFF1E2430)"))
        assertTrue("순백 글자 #FFFFFF", theme.contains("val toastText = Color(0xFFFFFFFF)"))
        assertTrue("옅은 테두리·그림자", components.contains("shadowElevation = 8.dp") && components.contains("toastBorder"))
        assertFalse(
            "기본 SnackbarHost 를 직접 쓰면 다시 글자가 묻힌다",
            Regex("(?<!Poke)SnackbarHost\\(").containsMatchIn(main),
        )
        assertEquals("폰 Scaffold·태블릿 셸 두 곳 모두 PokeSnackbarHost 를 쓴다", 2, Regex("PokeSnackbarHost\\(").findAll(main).count())
    }

    /* ── 2. 부모님 잠금 전 설정 숨김 ──────────────────── */

    @Test
    fun `부모님 잠금 전에는 부모님 전용 설정을 보여 주지 않는다`() {
        assertFalse(showParentSettings(false))
        assertTrue(showParentSettings(true))
    }

    @Test
    fun `설정 화면의 부모님 전용 카드는 잠금 해제 블록 안에서만 그린다`() {
        val src = source("SettingsScreen.kt")
        assertTrue("잠금 만료를 주기적으로 다시 판단한다", src.contains("LaunchedEffect(unlocked)"))
        val start = src.indexOf("if (wide)")
        val end = src.indexOf("Spacer(Modifier.height(8.dp))", start)
        assertTrue(start > 0 && end > start)
        val layout = src.substring(start, end)
        assertTrue("showParentSettings(unlocked) 블록이 있어야 한다", layout.contains("if (showParentSettings(unlocked))"))
        val outside = layout.replace(Regex("if \\(showParentSettings\\(unlocked\\)\\) \\{[^{}]*\\}"), "")
        for (card in listOf("growth()", "battle()", "routines()", "drive()", "save()")) {
            assertFalse("$card 는 부모님 잠금 해제 블록 안에서만 불러야 한다", outside.contains(card))
        }
        for (always in listOf("pin()", "mode()", "info()")) {
            assertTrue("$always 는 잠금 상태에서도 보여야 한다", outside.contains(always))
        }
    }

    /* ── 3. 연습 모드 OFF 시 완전히 숨김 ─────────────── */

    @Test
    fun `연습 모드가 꺼져 있으면 배틀 로비에 연습 카드와 안내를 그리지 않는다`() {
        val src = source("BattleScreen.kt")
        val lobby = src.substring(src.indexOf("private fun BattleLobby"), src.indexOf("private fun NoticeBox"))
        assertFalse("꺼진 연습 모드 안내 카드가 남아 있다", lobby.contains("연습 모드 — OFF"))
        assertFalse("부모님 설정 경로를 안내하면 연습 모드의 존재가 드러난다", lobby.contains("연습 모드 허용"))
        assertTrue(
            "연습 카드는 if (sb.practice) 안에서만 그린다",
            Regex("if \\(sb\\.practice\\) \\{[^}]*tier = \"practice\"", RegexOption.DOT_MATCHES_ALL).containsMatchIn(lobby),
        )
    }
}
