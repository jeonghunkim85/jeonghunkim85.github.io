package io.github.jeonghunkim85.pokeroutine

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import io.github.jeonghunkim85.pokeroutine.game.BattleData
import io.github.jeonghunkim85.pokeroutine.net.PokeApi

/**
 * 앱 시작 준비 — PokéAPI 캐시를 읽고, Coil 이 GIF(5세대 애니메이션 스프라이트)를 재생하도록 맞춘다.
 */
class PokeApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        PokeApi.init(this)
        /* ⚔️ 배틀 번들(기술 938종·상성표·관장 4인·챔피언·연습 상대) — assets/battle-data.json */
        BattleData.init(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(ImageDecoderDecoder.Factory())
            else add(GifDecoder.Factory())
        }
        .crossfade(true)
        .build()
}
