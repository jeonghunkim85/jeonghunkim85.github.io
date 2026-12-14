package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import org.json.JSONObject

/**
 * 웹앱이 AndroidBridge.updateWidget(json)으로 보내 주는 위젯 표시 상태.
 * 값이 없거나 깨진 JSON이면 null 을 돌려 위젯이 안내 문구 상태로 남게 한다.
 *
 * spriteUrl            — 정지 그림(공식 일러스트 PNG)
 * animatedSpriteUrl    — 움직이는 GIF(Showdown). 위젯은 이 파일을 FileProvider 로 넘겨 애니메이션을 시험한다.
 */
data class WidgetState(
    val pokemonName: String = "",
    val stageLabel: String = "",
    val spriteUrl: String = "",
    val spriteFallbackUrl: String = "",
    val animatedSpriteUrl: String = "",
    val animatedSpriteFallbackUrl: String = "",
    val xp: Int = 0,
    val xpTarget: Int = 100,
    val progressPct: Int = 0,
    val todayDone: Int = 0,
    val todayTotal: Int = 0,
    val coins: Int = 0,
    val date: String = "",
) {
    companion object {
        fun fromJson(json: String): WidgetState? = try {
            val o = JSONObject(json)
            WidgetState(
                pokemonName = o.optString("pokemonName", ""),
                stageLabel = o.optString("stageLabel", ""),
                spriteUrl = o.optString("spriteUrl", ""),
                spriteFallbackUrl = o.optString("spriteFallbackUrl", ""),
                animatedSpriteUrl = o.optString("animatedSpriteUrl", ""),
                animatedSpriteFallbackUrl = o.optString("animatedSpriteFallbackUrl", ""),
                xp = o.optInt("xp", 0).coerceAtLeast(0),
                xpTarget = o.optInt("xpTarget", 100).coerceAtLeast(1),
                progressPct = o.optInt("progressPct", 0).coerceIn(0, 100),
                todayDone = o.optInt("todayDone", 0).coerceAtLeast(0),
                todayTotal = o.optInt("todayTotal", 0).coerceAtLeast(0),
                coins = o.optInt("coins", 0).coerceAtLeast(0),
                date = o.optString("date", ""),
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** 위젯 상태·스프라이트 캐시 위치를 SharedPreferences 한 곳에 모아 둔다. */
object WidgetStore {
    private const val PREFS = "poke_widget"
    private const val KEY_STATE = "state_json"
    private const val KEY_SPRITE_URL = "sprite_url"
    private const val KEY_ANIM_URL = "anim_url"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, rawJson: String) {
        prefs(context).edit().putString(KEY_STATE, rawJson).apply()
    }

    fun load(context: Context): WidgetState? {
        val raw = prefs(context).getString(KEY_STATE, null) ?: return null
        return WidgetState.fromJson(raw)
    }

    fun cachedSpriteUrl(context: Context): String? = prefs(context).getString(KEY_SPRITE_URL, "")

    fun setCachedSpriteUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_SPRITE_URL, url).apply()
    }

    fun cachedAnimUrl(context: Context): String? = prefs(context).getString(KEY_ANIM_URL, "")

    fun setCachedAnimUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_ANIM_URL, url).apply()
    }
}
