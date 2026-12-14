package io.github.jeonghunkim85.pokeroutine

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * 홈 화면 위젯 제공자.
 * - 앱(AndroidBridge)이 상태를 보낼 때마다 WidgetRenderer.updateAll 로 즉시 갱신된다.
 * - 크기를 바꿔도 그림이 위젯에 맞춰 늘어나므로 레이아웃을 다시 고르지 않는다.
 * - 시스템이 주기적으로(updatePeriodMillis) 부를 때도 저장된 상태로 다시 그린다.
 */
class PokeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        appWidgetManager.updateAppWidget(appWidgetIds, WidgetRenderer.build(context))
        // 그림 파일이 아직 없으면 이 기회에 받아 둔다.
        WidgetStore.load(context)?.let { SpriteCache.refreshAsync(context, it) }
    }

    override fun onEnabled(context: Context) {
        WidgetStore.load(context)?.let { SpriteCache.refreshAsync(context, it) }
    }
}
