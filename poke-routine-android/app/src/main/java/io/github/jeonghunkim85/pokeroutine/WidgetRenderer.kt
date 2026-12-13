package io.github.jeonghunkim85.pokeroutine

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** 위젯 화면(RemoteViews)을 만드는 곳. 앱에서 상태를 받을 때마다 모든 위젯을 다시 그린다. */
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
        if (state == null || state.pokemonName.isEmpty()) {
            return emptyState(context, views)
        }

        views.setTextViewText(
            R.id.widgetTitle,
            context.getString(R.string.widget_title_format, state.pokemonName, state.stageLabel),
        )
        views.setTextViewText(
            R.id.widgetXp,
            context.getString(R.string.widget_xp_format, state.xp, state.xpTarget, state.progressPct),
        )
        views.setTextViewText(
            R.id.widgetFooter,
            if (isStale(state)) {
                context.getString(R.string.widget_footer_stale)
            } else {
                context.getString(
                    R.string.widget_footer_format,
                    state.todayDone,
                    state.todayTotal,
                    state.coins,
                )
            },
        )
        views.setViewVisibility(R.id.widgetProgress, View.VISIBLE)
        views.setProgressBar(R.id.widgetProgress, 100, state.progressPct, false)

        val sprite = SpriteCache.bitmapOrNull(context)
        if (sprite != null) {
            views.setImageViewBitmap(R.id.widgetSprite, sprite)
        } else {
            views.setImageViewResource(R.id.widgetSprite, R.mipmap.ic_launcher)
        }
        return views
    }

    /** 앱을 열지 않아 상태가 어제에 머물렀는지 — 어제 숫자를 오늘처럼 보여 주지 않는다. */
    private fun isStale(state: WidgetState): Boolean {
        if (state.date.isEmpty()) return false
        val today = java.time.LocalDate.now(java.time.ZoneId.systemDefault()).toString()
        return state.date != today
    }

    /** 앱에서 아직 상태를 받지 못했을 때 — 열어서 시작하라는 안내만 깔끔히 보여 준다. */
    private fun emptyState(context: Context, views: RemoteViews): RemoteViews {
        views.setTextViewText(R.id.widgetTitle, context.getString(R.string.widget_empty_title))
        views.setTextViewText(R.id.widgetXp, context.getString(R.string.widget_empty_hint))
        views.setTextViewText(R.id.widgetFooter, "")
        views.setViewVisibility(R.id.widgetProgress, View.GONE)
        views.setImageViewResource(R.id.widgetSprite, R.mipmap.ic_launcher)
        return views
    }
}
