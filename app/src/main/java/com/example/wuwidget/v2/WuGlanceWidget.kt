@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.glance.GlanceId
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.provideContent
import androidx.work.ExistingPeriodicWorkPolicy

class WuGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(MainWidgetLayout.sizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        if (initialState.sunriseTime.isBlank() && !initialState.isLoading) {
            WeatherSyncWorker.enqueueImmediate(context)
        }

        // Android 17 RemoteViews bitmap hoisting: share a single Bitmap instance across
        // all SizeMode.Responsive buckets so system_server deduplicates IPC bitmap memory.
        var cachedKey: List<Any?>? = null
        var cachedBitmap: Bitmap? = null

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val key = listOf(
                state.activeCity.geocode,
                state.updatedAt,
                state.days,
                state.chartPoints,
                state.hourlyItems,
                state.viewMode,
                state.theme,
                WidgetThemeSupport.isSystemDarkMode(context)
            )
            val chart = if (cachedKey == key) {
                cachedBitmap
            } else {
                MainWidgetLayout.renderChart(context, state).also {
                    cachedKey = key
                    cachedBitmap = it
                }
            }
            MainWidgetContent(context, state, chart, LocalSize.current, interactive = true)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetSharedComponents.previewStateOrSample(WeatherStorageV2.readState(context))
        val chart = MainWidgetLayout.renderChart(context, state, maxBytes = 120 * 1024)
        provideContent {
            MainWidgetContent(context, state, chart, LocalSize.current, interactive = false)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        val fallback = WidgetSharedComponents.buildFallbackRemoteViews(context, "Daily Forecast")
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
    }
}

class CycleCityAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val updated = WeatherStorageV2.updateState(context) { current ->
            if (current.cities.size <= 1) current
            else {
                val nextIdx = (current.selectedCityIndex + 1) % current.cities.size
                val nextCity = current.cities[nextIdx]
                current.copy(
                    selectedCityIndex = nextIdx,
                    locationName = nextCity.name,
                    locationTimezone = nextCity.timezone
                )
            }
        }
        WeatherNotificationManager.updateLiveStatus(context, updated)
        WidgetUpdater.updateAll(context)
        WeatherSyncWorker.enqueueImmediate(context)
    }
}

class WidgetLocationRefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WeatherSyncWorker.enqueueImmediate(context)
    }
}

class ShowFiveDayForecastAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WeatherStorageV2.updateState(context) { it.copy(viewMode = ForecastViewModeV2.FIVE_DAY) }
        WidgetUpdater.updateAll(context)
    }
}

class ShowHourlyForecastAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WeatherStorageV2.updateState(context) { it.copy(viewMode = ForecastViewModeV2.HOURLY) }
        WidgetUpdater.updateAll(context)
    }
}

class WuWidgetReceiverV2 : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WuGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherSyncWorker.schedulePeriodic(context, policy = ExistingPeriodicWorkPolicy.KEEP)
        WeatherSyncWorker.enqueueImmediate(context)
    }
}
