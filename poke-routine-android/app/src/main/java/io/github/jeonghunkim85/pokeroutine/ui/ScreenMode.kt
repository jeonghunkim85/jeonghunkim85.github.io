package io.github.jeonghunkim85.pokeroutine.ui

import android.content.Context

/**
 * 화면 모드 — 서은이가 좋아하는 웹앱 화면(웹뷰)과 네이티브 화면 중에서 고른다.
 * 기기(앱) 설정이라 SharedPreferences 에 남기고, 세이브 JSON 에는 넣지 않는다.
 */
enum class ScreenMode(val key: String, val label: String, val shortLabel: String) {
    NATIVE("native", "네이티브 모드", "네이티브"),
    WEB("web", "웹뷰 모드", "웹뷰"),
    ;

    companion object {
        fun fromKey(key: String?): ScreenMode = entries.firstOrNull { it.key == key } ?: NATIVE
    }
}

object ScreenModeStore {
    private const val PREFS = "poke_screen_mode"
    private const val KEY = "mode"

    fun read(ctx: Context): ScreenMode =
        ScreenMode.fromKey(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun write(ctx: Context, mode: ScreenMode) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.key).apply()
    }
}
