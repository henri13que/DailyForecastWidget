@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.MainActivity
import com.example.wuwidget.widget.ForecastChartRenderer
import kotlin.math.roundToInt

class WuGlanceWidget : GlanceAppWidget() {

    private val COMPACT_SIZE = DpSize(250.dp, 120.dp)
    private val EXPANDED_SIZE = DpSize(360.dp, 120.dp)

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, EXPANDED_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        if (initialState.sunriseTime.isBlank() && !initialState.isLoading) {
            WeatherSyncWorker.enqueueImmediate(context)
        }
        val density = context.resources.displayMetrics.density

        // Android 17 RemoteViews bitmap hoisting: share a single Bitmap instance across
        // all SizeMode.Responsive buckets so system_server deduplicates IPC bitmap memory.
        var cachedKey: List<Any?>? = null
        var cachedBitmap: Bitmap? = null

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val hourlyMode = state.viewMode == ForecastViewModeV2.HOURLY
            val key = listOf(
                state.activeCity.geocode,
                state.updatedAt,
                state.days,
                state.chartPoints,
                state.hourlyItems,
                state.viewMode,
                state.theme,
                state.tempUnit
            )
            val chartBitmap = if (cachedKey == key) {
                cachedBitmap
            } else {
                renderSharedChart(context, state, hourlyMode, density).also {
                    cachedKey = key
                    cachedBitmap = it
                }
            }

            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                DailyForecastWidgetContent(
                    context = context,
                    state = state,
                    palette = palette,
                    chartBitmap = chartBitmap,
                    hourlyMode = hourlyMode,
                    interactive = true
                )
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetSharedComponents.previewStateOrSample(WeatherStorageV2.readState(context))
        val density = context.resources.displayMetrics.density
        val hourlyMode = state.viewMode == ForecastViewModeV2.HOURLY
        val chartBitmap = renderSharedChart(context, state, hourlyMode, density, maxBytes = 120 * 1024)

        provideContent {
            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                DailyForecastWidgetContent(
                    context = context,
                    state = state,
                    palette = palette,
                    chartBitmap = chartBitmap,
                    hourlyMode = hourlyMode,
                    interactive = false
                )
            }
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

    private fun renderSharedChart(
        context: Context,
        state: DailyWidgetStateV2,
        hourlyMode: Boolean,
        density: Float,
        maxBytes: Int = 180 * 1024
    ): Bitmap? {
        val chartWidthPx = (320f * density).roundToInt().coerceIn(360, 820)
        val chartHeightPx = (86f * density).roundToInt().coerceIn(110, 220)
        val chartBgColor = WidgetThemeSupport.chartBackgroundColor(state.theme)
        val isLightBg = WidgetThemeSupport.isLightChartBackground(context, state.theme)
        val bitmapConfig = WidgetThemeSupport.chartBitmapConfig(state.theme)
        val isFahrenheit = state.tempUnit == TempUnit.FAHRENHEIT
        return when {
            hourlyMode && state.hourlyItems.isNotEmpty() ->
                ForecastChartRenderer.renderHourlyChartBitmap(
                    hourlyItems = state.hourlyItems,
                    widthPx = chartWidthPx,
                    heightPx = chartHeightPx,
                    config = bitmapConfig,
                    maxBitmapBytes = maxBytes,
                    backgroundColor = chartBgColor,
                    isLightBackground = isLightBg,
                    isFahrenheit = isFahrenheit
                )
            !hourlyMode && state.days.isNotEmpty() ->
                ForecastChartRenderer.renderChartBitmap(
                    days = state.days,
                    chartPoints = state.chartPoints,
                    widthPx = chartWidthPx,
                    heightPx = chartHeightPx,
                    config = bitmapConfig,
                    maxBitmapBytes = maxBytes,
                    backgroundColor = chartBgColor,
                    isLightBackground = isLightBg,
                    isFahrenheit = isFahrenheit
                )
            else -> null
        }
    }

    @Composable
    private fun DailyForecastWidgetContent(
        context: Context,
        state: DailyWidgetStateV2,
        palette: WidgetColorPalette,
        chartBitmap: Bitmap?,
        hourlyMode: Boolean,
        interactive: Boolean
    ) {
        val isEn = state.appLanguage == "en"

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(palette.bg)
                .cornerRadius(14.dp)
                .padding(2.dp)
        ) {
            WidgetSharedComponents.HeaderRow(context, state, palette, isEn, interactive)
            WidgetSharedComponents.SubHeaderRow(state, palette, isEn, interactive)

            Spacer(modifier = GlanceModifier.height(2.dp))

            if (state.lastError.isNotEmpty() && state.days.isEmpty()) {
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(palette.errorBg)
                        .cornerRadius(8.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = state.lastError,
                        style = TextStyle(
                            color = palette.errorText,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                    )
                }
            } else {
                WidgetSharedComponents.AlertBanner(state.alertMessage, palette)

                val stripModifier = GlanceModifier
                    .fillMaxWidth()
                    .let { if (interactive) it.clickable(actionStartActivity<MainActivity>()) else it }

                if (hourlyMode) {
                    val previewHours = if (state.hourlyItems.size <= 5) {
                        state.hourlyItems
                    } else {
                        val step = (state.hourlyItems.size - 1) / 4
                        listOf(0, step, 2 * step, 3 * step, state.hourlyItems.size - 1).distinct().take(5)
                            .map { state.hourlyItems[it] }
                    }

                    Row(modifier = stripModifier, verticalAlignment = Alignment.Top) {
                        previewHours.forEach { hourItem ->
                            WidgetSharedComponents.HourColumn(
                                hour = hourItem,
                                state = state,
                                palette = palette,
                                modifier = GlanceModifier.defaultWeight(),
                                sunriseTime = state.sunriseTime,
                                sunsetTime = state.sunsetTime,
                                isEn = isEn,
                                showPrecipLine = true
                            )
                        }
                    }
                } else {
                    Row(modifier = stripModifier, verticalAlignment = Alignment.Top) {
                        state.days.forEach { day ->
                            WidgetSharedComponents.DayColumn(
                                day = day,
                                state = state,
                                palette = palette,
                                modifier = GlanceModifier.defaultWeight(),
                                isEn = isEn
                            )
                        }
                    }
                }

                Spacer(modifier = GlanceModifier.height(2.dp))

                if (chartBitmap != null) {
                    Image(
                        provider = ImageProvider(chartBitmap),
                        contentDescription = "Forecast Chart",
                        contentScale = ContentScale.FillBounds,
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .defaultWeight()
                            .let { if (interactive) it.clickable(actionStartActivity<MainActivity>()) else it }
                    )
                }
            }

            WidgetSharedComponents.ViewModeFooter(
                state = state,
                palette = palette,
                isEn = isEn,
                verticalPaddingDp = 6,
                interactive = interactive
            )
        }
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
