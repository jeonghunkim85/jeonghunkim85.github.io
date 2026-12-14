package io.github.jeonghunkim85.pokeroutine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews

/**
 * 위젯 화면(RemoteViews)을 만드는 곳.
 * 위젯은 배경이 투명한 포켓몬 그림 하나뿐이다 — 이름·XP 같은 글자는 그리지 않는다.
 * 그림은 정지 비트맵을 먼저 넣고, 움직이는 GIF 파일이 있으면 content:// 주소로 덮어 애니메이션을 시험한다.
 */
object WidgetRenderer {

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
        views.setOnClickPendingIntent(R.id.widgetSprite, pending)

        val state = WidgetStore.load(context)
        if (state == null || state.pokemonName.isEmpty() || state.spriteUrl.isEmpty()) {
            /* 아직 상태를 받지 못했거나 알 단계 — 기본(알) 아이콘만 보여 준다 */
            views.setImageViewResource(R.id.widgetSprite, R.mipmap.ic_launcher)
            return views
        }
        applySprite(context, views)
        return views
    }

    /**
     * 정지 그림을 먼저 넣고, 움직이는 GIF 가 있으면 그 파일의 content:// 주소로 덮어쓴다.
     * Android 9(API 28)+ 의 ImageView 는 ImageDecoder 로 GIF 를 읽어 AnimatedImageDrawable 로 그린다.
     * 런처가 RemoteViews 안에서 그 애니메이션을 재생하는지는 기기·런처에 달려 있어, 재생하지 않으면
     * 먼저 넣어 둔 정지 그림이 그대로 보인다.
     */
    private fun applySprite(context: Context, views: RemoteViews) {
        val bitmap = SpriteCache.bitmapOrNull(context)
        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widgetSprite, bitmap)
        } else {
            views.setImageViewResource(R.id.widgetSprite, R.mipmap.ic_launcher)
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val gif = SpriteCache.animatedFileOrNull(context) ?: return
        val uri = SpriteCache.contentUri(context, gif) ?: return
        WidgetUriGrant.grantToLaunchers(context, uri)
        views.setImageViewUri(R.id.widgetSprite, uri)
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
