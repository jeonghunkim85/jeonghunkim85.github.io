package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 위젯에 넣을 포켓몬 그림을 백그라운드에서 내려받아 filesDir/widget_sprites/ 에 캐시한다.
 *
 * - sprite.png : 위젯 배경용 정지 그림(공식 일러스트). 투명 여백을 잘라 포켓몬이 크게 보이게 한다.
 * - sprite.gif : 움직이는 GIF 원본. RemoteViews 는 원격 파일을 그릴 수 없어 FileProvider 의
 *                content:// URI 로 런처에 넘긴다(setImageViewUri) — 원본은 손대지 않는다.
 */
object SpriteCache {
    private const val DIR_NAME = "widget_sprites"
    private const val STATIC_NAME = "sprite.png"
    private const val ANIM_NAME = "sprite.gif"
    private const val AUTHORITY_SUFFIX = ".widgetsprites"
    private const val MAX_PX = 384
    /** 이 값보다 진한 픽셀만 그림으로 본다(아주 옅은 그림자·테두리는 잘라 낸다) */
    private const val ALPHA_CUTOFF = 8
    private val executor = Executors.newSingleThreadExecutor()

    private fun dir(context: Context): File {
        val d = File(context.applicationContext.filesDir, DIR_NAME)
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun staticFile(context: Context): File = File(dir(context), STATIC_NAME)

    fun animatedFile(context: Context): File = File(dir(context), ANIM_NAME)

    /** 위젯에 그릴 정지 그림 — 투명 여백을 잘라 낸 비트맵. */
    fun bitmapOrNull(context: Context): Bitmap? {
        val f = staticFile(context)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            decodeScaled(f, MAX_PX)?.let { trimTransparent(it) }
        } catch (e: Exception) {
            null
        }
    }

    /** 애니메이션 테스트용 GIF 파일 — 실제 GIF 헤더일 때만 넘긴다. */
    fun animatedFileOrNull(context: Context): File? {
        val f = animatedFile(context)
        if (!f.exists() || f.length() < 16L) return null
        return try {
            if (isGif(f)) f else null
        } catch (e: Exception) {
            null
        }
    }

    /** 런처가 읽을 수 있는 content:// 주소 — 실패하면 null(정지 그림 폴백). */
    fun contentUri(context: Context, file: File): Uri? = try {
        val authority = context.applicationContext.packageName + AUTHORITY_SUFFIX
        FileProvider.getUriForFile(context.applicationContext, authority, file)
    } catch (e: Exception) {
        null
    }

    private fun isGif(file: File): Boolean = file.inputStream().use { input ->
        val head = ByteArray(4)
        input.read(head) == 4 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte()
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

    /**
     * 그림 둘레의 투명 픽셀을 잘라 낸다. 공식 일러스트 PNG 는 여백이 커서
     * 그대로 두면 2×2 위젯에서 포켓몬이 작게 보인다.
     */
    private fun trimTransparent(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 4 || h < 4) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((pixels[row + x] ushr 24) > ALPHA_CUTOFF) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0 || maxY < 0) return src
        if (minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1) return src
        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        /* 잘라 낸 그림이 너무 작아지면(장식 한 점만 남는 경우) 원본을 그대로 쓴다 */
        if (bw < w / 4 || bh < h / 4) return src
        return try {
            Bitmap.createBitmap(src, minX, minY, bw, bh)
        } catch (e: Exception) {
            src
        }
    }

    /** 상태에 담긴 그림 URL 이 바뀌었을 때만 내려받고, 받은 뒤 위젯을 다시 그린다. */
    fun refreshAsync(context: Context, state: WidgetState) {
        val appContext = context.applicationContext
        executor.execute {
            /* 1.0.0 이 filesDir 루트에 두었던 예전 그림은 더 쓰지 않는다 */
            val legacy = File(appContext.filesDir, "widget_sprite.png")
            if (legacy.exists()) legacy.delete()
            var changed = false
            changed = refreshStatic(appContext, state) || changed
            changed = refreshAnimated(appContext, state) || changed
            if (changed) WidgetRenderer.updateAll(appContext)
        }
    }

    private fun refreshStatic(context: Context, state: WidgetState): Boolean {
        val file = staticFile(context)
        val url = state.spriteUrl
        if (url.isEmpty()) {
            // 알 단계 등 그림이 없는 상태 → 예전 그림이 남아 보이지 않게 지운다.
            if (file.exists()) file.delete()
            if (WidgetStore.cachedSpriteUrl(context) != "") WidgetStore.setCachedSpriteUrl(context, "")
            return true
        }
        if (url == WidgetStore.cachedSpriteUrl(context) && file.exists() && file.length() > 0L) return false
        val done = when {
            download(url, file) -> url
            state.spriteFallbackUrl.isNotEmpty() && download(state.spriteFallbackUrl, file) -> state.spriteFallbackUrl
            else -> null
        } ?: return false
        WidgetStore.setCachedSpriteUrl(context, done)
        return true
    }

    private fun refreshAnimated(context: Context, state: WidgetState): Boolean {
        val file = animatedFile(context)
        val url = state.animatedSpriteUrl
        if (url.isEmpty()) {
            if (!file.exists() && WidgetStore.cachedAnimUrl(context) == "") return false
            if (file.exists()) file.delete()
            WidgetStore.setCachedAnimUrl(context, "")
            return true
        }
        if (url == WidgetStore.cachedAnimUrl(context) && file.exists() && file.length() > 0L) return false
        val done = when {
            download(url, file) -> url
            state.animatedSpriteFallbackUrl.isNotEmpty() && download(state.animatedSpriteFallbackUrl, file) ->
                state.animatedSpriteFallbackUrl
            else -> null
        } ?: return false
        WidgetStore.setCachedAnimUrl(context, done)
        return true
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
            dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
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
