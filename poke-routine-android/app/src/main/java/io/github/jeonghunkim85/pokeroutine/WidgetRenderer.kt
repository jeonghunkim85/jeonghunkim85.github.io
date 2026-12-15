package io.github.jeonghunkim85.pokeroutine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.RemoteViews

/**
 * 위젯 화면(RemoteViews)을 만드는 곳.
 * 위젯은 배경이 투명한 포켓몬 그림 하나뿐이다 — 이름·XP 같은 글자는 그리지 않는다.
 *
 * 움직이는 그림은 두 단계로 시도한다.
 * 1) GIF 에서 뽑은 프레임 8장을 ViewFlipper(widgetFrame0~7)에 넣고 180ms 마다 바꾼다.
 *    — RemoteViews 는 정지 Bitmap 만 그릴 수 있어 이렇게 프레임을 직접 넘긴다.
 * 2) 프레임을 못 뽑았으면 고해상도 정지 일러스트를, 그것도 없으면 알 아이콘을 그린다.
 */
object WidgetRenderer {

    /** 레이아웃의 widgetFrame0 ~ widgetFrame7 과 순서대로 맞춘다. */
    private val FRAME_IDS = intArrayOf(
        R.id.widgetFrame0,
        R.id.widgetFrame1,
        R.id.widgetFrame2,
        R.id.widgetFrame3,
        R.id.widgetFrame4,
        R.id.widgetFrame5,
        R.id.widgetFrame6,
        R.id.widgetFrame7,
    )

    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appContext, PokeWidgetProvider::class.java))
        if (ids == null || ids.isEmpty()) return
        manager.updateAppWidget(ids, build(appContext))
    }

    fun build(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_poke_routine)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widgetRoot, pending)
        views.setOnClickPendingIntent(R.id.widgetFlipper, pending)
        views.setOnClickPendingIntent(R.id.widgetStaticSprite, pending)

        val state = WidgetStore.load(context)
        if (state == null || state.pokemonName.isEmpty() || state.spriteUrl.isEmpty()) {
            /* 아직 상태를 받지 못했거나 알 단계 — 기본(알) 아이콘만 보여 준다 */
            showStatic(views)
            views.setImageViewResource(R.id.widgetStaticSprite, R.drawable.widget_egg)
            return views
        }
        applySprite(context, views)
        return views
    }

    /**
     * 프레임이 있으면 ViewFlipper 로 움직이고, 없으면 정지 그림을 보여 준다.
     * 정지 그림 자리에서는 GIF 원본을 content:// 주소로 한 번 더 시도한다(재생 여부는 런처에 달림).
     */
    private fun applySprite(context: Context, views: RemoteViews) {
        val frames = SpriteCache.framesOrNull(context)
        if (frames != null && frames.size == FRAME_IDS.size) {
            for (i in FRAME_IDS.indices) {
                views.setImageViewBitmap(FRAME_IDS[i], frames[i])
            }
            views.setViewVisibility(R.id.widgetFlipper, View.VISIBLE)
            views.setViewVisibility(R.id.widgetStaticSprite, View.GONE)
            return
        }

        showStatic(views)
        val bitmap = SpriteCache.bitmapOrNull(context)
        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widgetStaticSprite, bitmap)
        } else {
            views.setImageViewResource(R.id.widgetStaticSprite, R.drawable.widget_egg)
        }

        /* 마지막 수단 — v1.0.1 처럼 GIF 를 content:// 로 넘겨 본다(AnimatedImageDrawable 을 그리는 런처에서만 움직임) */
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val gif = SpriteCache.animatedFileOrNull(context) ?: return
        val uri = SpriteCache.contentUri(context, gif) ?: return
        WidgetUriGrant.grantToLaunchers(context, uri)
        views.setImageViewUri(R.id.widgetStaticSprite, uri)
    }

    private fun showStatic(views: RemoteViews) {
        views.setViewVisibility(R.id.widgetFlipper, View.GONE)
        views.setViewVisibility(R.id.widgetStaticSprite, View.VISIBLE)
    }
}

/** 위젯 GIF 의 content:// URI 를 홈 화면(런처)들이 읽을 수 있게 읽기 권한만 잠깐 빌려 준다. */
object WidgetUriGrant {

    /** 런처 밖에서 위젯을 그리는 시스템 패키지도 함께 허용한다(없으면 예외는 무시). */
    private val EXTRA_PACKAGES = listOf("android")

    fun grantToLaunchers(context: Context, uri: Uri) {
        val appContext = context.applicationContext
        val manager = appContext.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val packages = mutableSetOf<String>()
        try {
            for (info in manager.queryIntentActivities(home, 0)) {
                packages += info.activityInfo.packageName
            }
        } catch (e: Exception) {
            // 패키지 조회가 막힌 기기 — 아래 기본 런처 확인으로 넘어간다
        }
        try {
            manager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
                ?.let { packages += it }
        } catch (e: Exception) {
            // 무시
        }
        packages += EXTRA_PACKAGES
        packages += appContext.packageName
        for (pkg in packages) {
            try {
                appContext.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // 설치되지 않았거나 권한을 줄 수 없는 패키지는 건너뛴다
            }
        }
    }
}
