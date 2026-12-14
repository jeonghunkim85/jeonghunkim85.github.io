package io.github.jeonghunkim85.pokeroutine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.PorterDuff
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 위젯에 넣을 포켓몬 그림을 백그라운드에서 내려받아 filesDir/widget_sprites/ 에 캐시한다.
 *
 * - sprite.png : 정지 그림(공식 일러스트). 투명 여백을 잘라 포켓몬이 크게 보이게 한다.
 * - sprite.gif : 움직이는 GIF 원본.
 * - 프레임      : GIF 에서 뽑은 8장의 Bitmap. RemoteViews 는 움직이는 그림을 그릴 수 없어,
 *                위젯(ViewFlipper)이 이 프레임들을 번갈아 그린다. 프레임은 메모리에만 둔다.
 */
object SpriteCache {
    private const val DIR_NAME = "widget_sprites"
    private const val STATIC_NAME = "sprite.png"
    private const val ANIM_NAME = "sprite.gif"
    private const val AUTHORITY_SUFFIX = ".widgetsprites"
    private const val MAX_PX = 384
    /** 이 값보다 진한 픽셀만 그림으로 본다(아주 옅은 그림자·테두리는 잘라 낸다) */
    private const val ALPHA_CUTOFF = 8

    /** 위젯이 번갈아 그릴 프레임 수 — 레이아웃의 widgetFrame0 ~ widgetFrame7 과 맞춰야 한다. */
    const val FRAME_COUNT = 8

    /** 프레임 한 장의 최대 변(px) 상한 — 원본이 커도 이보다 크게는 넘기지 않는다. */
    private const val FRAME_MAX_PX = 168

    /**
     * 프레임 8장 합계 바이트 예산(약 850KB).
     * RemoteViews 가 Bitmap 을 바인더로 넘길 때의 한도(약 1MB, TransactionTooLargeException) 아래로 잡는다.
     */
    private const val FRAME_BYTE_BUDGET = 850 * 1024

    /** Nearest-Neighbor 로 키울 때 쓰는 최대 정수 배율. (2배·3배까지) */
    private const val MAX_NEAREST_SCALE = 3

    /** ARGB_8888 = 픽셀당 4바이트 — 프레임 8장 합계 바이트를 계산할 때 쓴다. */
    private const val BYTES_PER_PIXEL = 4
    /** GIF 에 프레임 지연 정보가 없어 duration() 이 0 일 때 쓰는 방어값(ms) */
    private const val DEFAULT_FRAME_MS = 800

    private val executor = Executors.newSingleThreadExecutor()

    private val frameLock = Any()
    private var frameCache: List<Bitmap>? = null
    private var frameKey: String = ""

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

    /**
     * GIF 에서 뽑은 프레임 8장. 뽑지 못하면 null(위젯은 정지 그림으로 폴백한다).
     * 같은 파일이면 다시 뽑지 않고 메모리 캐시를 돌려준다.
     */
    fun framesOrNull(context: Context): List<Bitmap>? {
        val file = animatedFile(context)
        if (!file.exists() || file.length() < 16L) return null
        val key = frameKeyOf(file)
        synchronized(frameLock) {
            val cached = frameCache
            if (cached != null && frameKey == key && cached.size == FRAME_COUNT) return cached
        }
        val frames = try {
            extractFrames(file)
        } catch (e: Exception) {
            null
        } ?: return null
        synchronized(frameLock) {
            if (frameKey == key && frameCache != null) return frameCache
            frameCache = frames
            frameKey = key
            return frames
        }
    }

    /**
     * GIF 가 바뀌거나 지워지면 프레임 캐시를 버린다.
     * 비트맵은 recycle 하지 않는다 — 위젯을 그리는 사이(RemoteViews 를 바인더로 넘기는 사이) 다른 스레드가
     * 회수해 버리면 "recycled bitmap" 으로 그리기가 깨질 수 있어서, 참조만 놓아 GC 가 가져가게 둔다.
     * (프레임 8장 ≈ 512KB 라 잠깐 겹쳐도 부담이 없다.)
     */
    fun invalidateFrames() {
        synchronized(frameLock) {
            frameCache = null
            frameKey = ""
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

    private fun frameKeyOf(file: File): String = "${file.length()}:${file.lastModified()}"

    /**
     * GIF 를 8장의 프레임으로 나눈다.
     *
     * android.graphics.Movie 를 쓰는 이유: GIF89a 의 프레임 지연·disposal(이전 프레임을 지울지 남길지)을
     * 내부에서 처리해 주므로, 캔버스를 비우고 setTime(t) → draw 만 하면 된다.
     * 프레임은 시간축을 8등분해 고르게 뽑고, 8장 모두의 알파 합집합 바운딩 박스로 똑같이 잘라
     * 애니메이션 중 포켓몬이 튀지 않으면서 여백 없이 크게 보이게 한다.
     */
    private fun extractFrames(file: File): List<Bitmap>? {
        val movie = Movie.decodeFile(file.absolutePath) ?: return null
        val w = movie.width()
        val h = movie.height()
        if (w <= 0 || h <= 0) return null
        var duration = movie.duration()
        if (duration <= 0) duration = DEFAULT_FRAME_MS

        val raw = ArrayList<Bitmap>(FRAME_COUNT)
        val scratch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(scratch)
        try {
            for (i in 0 until FRAME_COUNT) {
                /* 이전 프레임의 잔상이 남지 않게 캔버스를 완전히 비운다(disposal 처리) */
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                movie.setTime(duration * i / FRAME_COUNT)
                movie.draw(canvas, 0f, 0f)
                raw += scratch.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            }
        } finally {
            scratch.recycle()
        }

        /* 8장 전체의 알파 합집합 바운딩 박스 — 모든 프레임을 같은 영역으로 자른다 */
        val pixels = IntArray(w * h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (frame in raw) {
            frame.getPixels(pixels, 0, w, 0, 0, w, h)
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
        }
        if (maxX < minX || maxY < minY) {
            /* 모든 프레임이 비어 있다(디코딩 실패) — 빈 그림을 넘기느니 정지 그림으로 폴백한다 */
            raw.forEach { runCatching { it.recycle() } }
            return null
        }
        var left = 0
        var top = 0
        var boxW = w
        var boxH = h
        if (maxX >= minX && maxY >= minY) {
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            /* 너무 작게 잘리면(깜빡임 한 점만 남는 경우) 원본 영역을 그대로 쓴다 */
            if (bw >= w / 4 && bh >= h / 4) {
                left = minX
                top = minY
                boxW = bw
                boxH = bh
            }
        }

        val out = ArrayList<Bitmap>(FRAME_COUNT)
        for (frame in raw) {
            val cropped = try {
                if (left == 0 && top == 0 && boxW == w && boxH == h) frame
                else Bitmap.createBitmap(frame, left, top, boxW, boxH)
            } catch (e: Exception) {
                frame
            }
            if (cropped !== frame) frame.recycle()
            out += upscaleNearest(cropped)
        }
        return out
    }

    /**
     * 픽셀 아트 프레임을 Nearest-Neighbor(보간 없음)로 정수 배 확대한다.
     *
     * Showdown GIF 원본은 60~80px(큰 개체는 130~140px)짜리 작은 도트 그림이다. 이걸 그대로 넘기면
     * ImageView 가 fitCenter 로 위젯 크기(2×2 ≈ 200px 안팎)에 맞춰 그리면서 bilinear 로 뭉개져
     * 도트가 흐리고 깨져 보인다. 미리 정수 배로 키워 두면 확대 지점이 픽셀 격자에 맞아 또렷하게 남는다.
     *
     * 배율은 3 → 2 → 1 중에서, 8장 합계가 FRAME_BYTE_BUDGET 을 넘지 않고 최대 변이 FRAME_MAX_PX 이하인
     * 가장 큰 값을 고른다(IPC 1MB 한도 방어). 예)
     * · 60×60  → 3배 180px 는 8장 1.2MB 라 한도 초과 → **2배 120px**(8장 460KB)
     * · 42×45  → 3배 126×135 (8장 545KB) 가능 → **3배**
     * · 133×140 → 1배 그대로(8장 596KB) — 이미 커서 키우지 않는다
     */
    private fun upscaleNearest(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        var scale = MAX_NEAREST_SCALE
        while (scale > 1) {
            val sw = w * scale
            val sh = h * scale
            val total = sw.toLong() * sh.toLong() * BYTES_PER_PIXEL * FRAME_COUNT
            if (max(sw, sh) <= FRAME_MAX_PX && total <= FRAME_BYTE_BUDGET) break
            scale--
        }
        if (scale <= 1) {
            /* 원본이 이미 커서 1배로도 예산을 넘는 경우에만 줄인다 */
            val total = w.toLong() * h.toLong() * BYTES_PER_PIXEL * FRAME_COUNT
            if (total > FRAME_BYTE_BUDGET || max(w, h) > FRAME_MAX_PX) return downscaleToFit(src)
            return src
        }
        val sw = w * scale
        val sh = h * scale
        return try {
            /* filter = false → Nearest-Neighbor. 픽셀 경계가 뭉개지지 않는다 */
            val scaled = Bitmap.createScaledBitmap(src, sw, sh, false)
            if (scaled !== src) src.recycle()
            scaled
        } catch (e: Exception) {
            src
        }
    }

    /** 원본이 예산보다 큰 드문 경우의 축소(비율 유지, 보간). */
    private fun downscaleToFit(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        val perFramePixels = (FRAME_BYTE_BUDGET / (BYTES_PER_PIXEL * FRAME_COUNT)).toDouble()
        val ratio = minOf(
            1.0,
            sqrt(perFramePixels / (w.toDouble() * h.toDouble())),
            FRAME_MAX_PX.toDouble() / max(w, h),
        )
        if (ratio >= 1.0) return src
        val tw = max(1, (w * ratio).roundToInt())
        val th = max(1, (h * ratio).roundToInt())
        return try {
            val scaled = Bitmap.createScaledBitmap(src, tw, th, true)
            if (scaled !== src) src.recycle()
            scaled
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
            invalidateFrames()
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
        /* 새 GIF 로 프레임을 미리 뽑아 두면, 그릴 때(UI 스레드) 바로 캐시를 쓴다 */
        invalidateFrames()
        framesOrNull(context)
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
