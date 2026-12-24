@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.R
import com.example.wuwidget.cover.WeatherCoverActivity
import com.example.wuwidget.data.ForecastSummary

internal object CompactWidgetLayout {
    /** From this width there is a chart of the next 24 hours beside the current weather. */
    val WIDE = 200.dp

    /** From this height hours are written under the chart even when the amounts are there too. */
    private val HOURS = 84.dp

    /** From this height the city and the time of the forecast have a line each. */
    val TWO_LINES = 72.dp
    val CURRENT_WIDTH = 116.dp

    fun showsHours(height: Dp, amounts: List<String>) = height >= HOURS || amounts.all { it.isEmpty() }

    fun chartSize(size: DpSize, amounts: List<String>): DpSize {
        var used = 18.dp // paddings of the widget and of the panel
        if (amounts.any { it.isNotEmpty() }) used += 13.dp
        if (showsHours(size.height, amounts)) used += 13.dp
        // The current weather, the refresh button and paddings are beside the chart.
        return DpSize(maxOf(size.width - CURRENT_WIDTH - 48.dp, 40.dp), maxOf(size.height - used, 16.dp))
    }

    fun amounts(state: DailyWidgetStateV2) = MainWidgetLayout.amounts(state, withMarkers = false, hourly = true)

    fun renderChart(context: Context, state: DailyWidgetStateV2, size: DpSize, maxBytes: Int = 240 * 1024): Bitmap? {
        if (size.width < WIDE) return null
        return MainWidgetLayout.renderChart(context, state, chartSize(size, amounts(state)), hourly = true, maxBytes)
    }
}

class WuCompactWidget : GlanceAppWidget() {

    // The chart has text, so it is drawn for the real size instead of being stretched to it.
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        WeatherSyncWorker.enqueueFirstForecast(context, initialState)

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val size = LocalSize.current
            val chart = remember(
                size,
                state.hourlyItems,
                state.theme,
                state.tempUnit,
                state.appLanguage,
                WidgetThemeSupport.isSystemDarkMode(context)
            ) { CompactWidgetLayout.renderChart(context, state, size) }
            CompactWidgetContent(context, state, chart, size, interactive = true)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetSharedComponents.previewStateOrSample(WeatherStorageV2.readState(context))
        provideContent {
            val size = LocalSize.current
            val chart = remember(size) { CompactWidgetLayout.renderChart(context, state, size, maxBytes = 56 * 1024) }
            CompactWidgetContent(context, state, chart, size, interactive = false)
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

@Composable
internal fun CompactWidgetContent(
    context: Context,
    state: DailyWidgetStateV2,
    chart: Bitmap?,
    size: DpSize,
    interactive: Boolean
) {
    WidgetThemeSupport.WithWidgetTheme(context, state.theme) { base ->
        val colors = colorsFor(state.theme, base)
        val current = CurrentSky(state)
        val isEn = state.appLanguage == "en"
        val openApp = actionStartActivity<WeatherCoverActivity>().takeIf { interactive }
        val isWide = size.width >= CompactWidgetLayout.WIDE
        Row(
            GlanceModifier.fillMaxSize()
                .widgetBackground(state.theme, colors.palette, current, size)
                .cornerRadius(20.dp).padding(horizontal = 8.dp, vertical = 6.dp).onClick(openApp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val currentModifier =
                if (isWide) GlanceModifier.width(CompactWidgetLayout.CURRENT_WIDTH) else GlanceModifier.defaultWeight()
            CurrentColumn(state, colors, current, isEn, isWide, size, interactive, currentModifier)
            if (isWide) {
                ChartPanel(state, colors, isEn, chart, size, openApp, GlanceModifier.defaultWeight())
                IconAction(
                    R.drawable.ic_notif_refresh, if (isEn) "Refresh" else "Обновить", colors.palette,
                    actionRunCallback<WidgetLocationRefreshAction>().takeIf { interactive }
                )
            }
        }
    }
}

@Composable
private fun CurrentColumn(
    state: DailyWidgetStateV2,
    colors: MainWidgetColors,
    current: CurrentSky,
    isEn: Boolean,
    isWide: Boolean,
    size: DpSize,
    interactive: Boolean,
    modifier: GlanceModifier
) {
    val palette = colors.palette
    val twoLines = size.height >= CompactWidgetLayout.TWO_LINES
    Column(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkyImage(current.iconCode, current.isNight, 24.dp)
            Label(
                state.formatTemp(state.currentTemperature).removeSuffix("F"), palette.primaryText, 20.sp, FontWeight.Bold,
                GlanceModifier.padding(start = 4.dp)
            )
            HighLow(state, palette, 9.sp)
        }
        // On one line the warning about an old forecast matters more than the city.
        if (twoLines || !state.isStale()) {
            val cityAction = actionRunCallback<CycleCityAction>().takeIf { interactive && state.cities.size > 1 }
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(
                    state.activeCity.name.ifBlank { if (isEn) "City" else "Город" }, palette.primaryText, 12.sp,
                    FontWeight.Bold, GlanceModifier.defaultWeight().onClick(cityAction)
                )
                // Without the chart this is the only place for precipitation.
                if (!isWide) Label(todayPrecipitation(state, isEn), colors.precipitation, 11.sp, FontWeight.Bold)
            }
        }
        if (twoLines || state.isStale()) UpdateTime(state, palette)
    }
}

/** Amount for today, or the chance when none is expected. */
private fun todayPrecipitation(state: DailyWidgetStateV2, isEn: Boolean): String {
    val today = state.days.firstOrNull() ?: return ""
    return ForecastSummary.mainAmount(today.precipMm, today.snowCm, isEn)
        .ifEmpty { if (today.precipChance >= 0) "${today.precipChance}%" else "" }
}

@Composable
private fun ChartPanel(
    state: DailyWidgetStateV2,
    colors: MainWidgetColors,
    isEn: Boolean,
    chart: Bitmap?,
    size: DpSize,
    openApp: Action?,
    modifier: GlanceModifier
) {
    if (chart == null) {
        val message = state.lastError.ifBlank { if (isEn) "Loading the forecast…" else "Загружаем прогноз…" }
        Label(message, colors.palette.secondaryText, 11.sp, modifier = modifier, maxLines = 2)
        return
    }
    val amounts = CompactWidgetLayout.amounts(state)
    Column(modifier.fillMaxHeight().background(colors.panel).cornerRadius(14.dp).padding(vertical = 3.dp).onClick(openApp)) {
        Image(
            provider = ImageProvider(chart),
            contentDescription = ForecastSummary.precipitationSummary(state.hourlyItems, isEn),
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxWidth().defaultWeight()
        )
        AmountsRow(amounts, colors)
        if (CompactWidgetLayout.showsHours(size.height, amounts)) {
            Row(GlanceModifier.fillMaxWidth()) {
                MainWidgetLayout.columnIndices(state.hourlyItems.size).forEach { index ->
                    Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Label(state.hourlyItems[index].timeLabel, colors.palette.secondaryText, 9.sp)
                    }
                }
            }
        }
    }
}

class WuCompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WuCompactWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherSyncWorker.schedulePeriodic(context, policy = ExistingPeriodicWorkPolicy.KEEP)
        WeatherSyncWorker.enqueueImmediate(context)
    }
}
