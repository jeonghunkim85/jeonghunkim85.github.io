package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 위젯에 넣을 포켓몬 그림을 백그라운드에서 내려받아 filesDir/widget_sprite.png 로 캐시한다.
 * RemoteViews 는 원격 URL 을 직접 그릴 수 없어서 파일로 받아 비트맵으로 넘긴다.
 */
object SpriteCache {
    private const val FILE_NAME = "widget_sprite.png"
    private const val MAX_PX = 320
    private val executor = Executors.newSingleThreadExecutor()

    fun file(context: Context): File = File(context.applicationContext.filesDir, FILE_NAME)

    fun bitmapOrNull(context: Context): Bitmap? {
        val f = file(context)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            decodeScaled(f, MAX_PX)
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeScaled(file: File, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    /** 상태에 담긴 그림 URL 이 바뀌었을 때만 내려받고, 받은 뒤 위젯을 다시 그린다. */
    fun refreshAsync(context: Context, state: WidgetState) {
        val appContext = context.applicationContext
        val url = state.spriteUrl
        if (url.isEmpty()) {
            // 알 단계 등 그림이 없는 상태 → 예전 그림이 남아 보이지 않게 지운다.
            if (file(appContext).exists()) {
                file(appContext).delete()
                WidgetStore.setCachedSpriteUrl(appContext, "")
                WidgetRenderer.updateAll(appContext)
            }
            return
        }
        if (url == WidgetStore.cachedSpriteUrl(appContext) && file(appContext).exists()) return

        executor.execute {
            var doneUrl: String? = null
            if (download(url, file(appContext))) {
                doneUrl = url
            } else if (state.spriteFallbackUrl.isNotEmpty() && download(state.spriteFallbackUrl, file(appContext))) {
                doneUrl = state.spriteFallbackUrl
            }
            if (doneUrl != null) {
                WidgetStore.setCachedSpriteUrl(appContext, doneUrl)
                WidgetRenderer.updateAll(appContext)
            }
        }
    }

    private fun download(url: String, dest: File): Boolean {
        var conn: HttpURLConnection? = null
        var tmp: File? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "PokeRoutineWidget/1.0")
            }
            if (conn.responseCode !in 200..299) return false
            tmp = File(dest.parentFile, "${dest.name}.tmp")
            conn.inputStream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (tmp.length() <= 0L) return false
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (e: Exception) {
            false
        } finally {
            tmp?.takeIf { it.exists() }?.delete()
            conn?.disconnect()
        }
    }
}
