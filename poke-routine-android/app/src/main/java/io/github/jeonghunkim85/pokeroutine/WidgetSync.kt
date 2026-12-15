package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import io.github.jeonghunkim85.pokeroutine.data.SaveState
import io.github.jeonghunkim85.pokeroutine.game.Game
import io.github.jeonghunkim85.pokeroutine.net.PokeApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 홈 화면 위젯 연결 — 네이티브 앱의 상태가 바뀔 때마다(부화·진화·체크·아이템 사용 등)
 * 위젯이 바로 따라오게 한다. 예전 WebView 앱의 AndroidBridge.updateWidget 자리를 대신한다.
 *
 * 위젯은 배경 투명 · 포켓몬 그림 하나(1×1 ~ 2×2+)이고, 움직이는 그림은
 * SpriteCache 가 GIF 에서 뽑은 8프레임을 ViewFlipper(180ms)로 넘겨 그린다.
 */
object WidgetSync {

    fun push(context: Context, state: SaveState) {
        val appContext = context.applicationContext
        try {
            val snap = Game.widgetSnapshot(state)
            val spriteUrl = if (snap.spriteId > 0) PokeApi.artwork(snap.spriteId, snap.isShiny) else ""
            val plainUrl = if (snap.spriteId > 0) PokeApi.plainSprite(snap.spriteId, snap.isShiny) else ""
            val animUrl = if (snap.spriteId > 0) PokeApi.showdownSprite(snap.spriteId, snap.isShiny) else ""
            val animFallbackUrl = if (snap.spriteId > 0) PokeApi.animatedSprite(snap.spriteId, snap.isShiny) else ""
            val payload: JsonObject = buildJsonObject {
                put("pokemonName", snap.pokemonName)
                put("stageLabel", snap.stageLabel)
                put("stageIndex", snap.stageIndex)
                put("isEgg", snap.isEgg)
                put("spriteId", snap.spriteId)
                put("isShiny", snap.isShiny)
                put("xp", snap.xp)
                put("xpTarget", snap.xpTarget)
                put("progressPct", snap.progressPct)
                put("todayDone", snap.todayDone)
                put("todayTotal", snap.todayTotal)
                put("coins", snap.coins)
                put("date", snap.date)
                put("spriteUrl", spriteUrl)
                put("spriteFallbackUrl", plainUrl)
                put("animatedSpriteUrl", animUrl)
                put("animatedSpriteFallbackUrl", animFallbackUrl)
            }
            val text = payload.toString()
            WidgetStore.save(appContext, text)
            val ws = WidgetState.fromJson(text)
            if (ws != null) {
                /* 그림 파일은 백그라운드에서 받고, 다 받으면 위젯을 다시 그린다 */
                SpriteCache.refreshAsync(appContext, ws)
            }
            WidgetRenderer.updateAll(appContext)
        } catch (e: Exception) {
            println("[포켓루틴] 위젯 갱신 실패: ${e.message}")
        }
    }
}
