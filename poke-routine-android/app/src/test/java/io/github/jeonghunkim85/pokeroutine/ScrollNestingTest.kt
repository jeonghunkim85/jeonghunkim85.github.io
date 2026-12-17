package io.github.jeonghunkim85.pokeroutine

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Compose 스크롤 중첩 정적 점검.
 *
 * v2.0.7 크래시(고정 루틴 수정/추가 버튼 → 앱 종료)의 원인은
 * `Column(Modifier.verticalScroll(...))` 안에 `Row(Modifier.verticalScroll(...))` 를 겹쳐 둔 것이었다.
 * 세로 스크롤은 자식을 maxHeight = Infinity 로 측정하므로, 그 안의 또 다른 같은 방향 스크롤은
 * `IllegalStateException: Vertically scrollable component was measured with an infinity maximum
 * height constraints, which is disallowed.` 로 화면이 그려지는 순간 앱을 죽인다.
 *
 * 같은 실수가 다시 들어오지 않도록 UI 소스를 훑어 같은 방향 스크롤 중첩을 찾는다.
 */
class ScrollNestingTest {

    private val roots = listOf(File("src/main/java"), File("app/src/main/java"))

    @Test
    fun `UI 소스에 같은 방향 스크롤 중첩이 없다`() {
        val root = roots.firstOrNull { it.isDirectory }
        assumeTrue("UI 소스 폴더를 찾지 못해 점검을 건너뜁니다", root != null)
        val problems = root!!.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .flatMap { findings(it) }
            .toList()
        assertTrue(
            "같은 방향 스크롤이 중첩되어 있습니다(화면을 그리는 순간 IllegalStateException 으로 앱이 죽습니다):\n" +
                problems.joinToString("\n"),
            problems.isEmpty(),
        )
    }

    /** 한 파일에서 같은 방향 스크롤 안에 또 같은 방향 스크롤이 나오는 줄을 찾는다. */
    private fun findings(file: File): List<String> {
        val problems = mutableListOf<String>()
        var depth = 0
        val scrollScopes = mutableListOf<Pair<Int, String>>() // (블록이 열린 뒤의 깊이, 방향)
        file.readLines().forEachIndexed { index, raw ->
            val line = raw.substringBefore("//")
            if (line.isBlank()) return@forEachIndexed
            val opens = line.count { it == '{' }
            val closes = line.count { it == '}' }
            scrollScopes.removeAll { it.first > depth }
            val orientation = when {
                line.contains("verticalScroll(") -> "vertical"
                line.contains("horizontalScroll(") -> "horizontal"
                else -> null
            }
            if (orientation != null) {
                if (scrollScopes.any { it.second == orientation }) {
                    problems += "${file.name}:${index + 1} — ${orientation}Scroll 안에 ${orientation}Scroll"
                }
                if (opens > closes) scrollScopes += (depth + opens - closes) to orientation
            }
            depth += opens - closes
        }
        return problems
    }
}
