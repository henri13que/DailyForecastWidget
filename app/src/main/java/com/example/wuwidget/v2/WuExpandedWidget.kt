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
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.cover.WeatherCoverActivity
import com.example.wuwidget.widget.ForecastChartRenderer
import java.util.Locale
import kotlin.math.roundToInt

internal object ExpandedWidgetLayout {
    /** Lower widgets get a smaller air panel, so that the chart and its labels stay. */
    private val LARGE_AIR = 320.dp

    fun isAirLarge(size: DpSize) = size.height >= LARGE_AIR

    /** Height of the air panel together with the gap above it. */
    fun airHeight(size: DpSize): Dp = if (isAirLarge(size)) 66.dp else 40.dp

    /** The space above the air panel, laid out like the main widget. */
    fun forecastSize(size: DpSize) = DpSize(size.width, size.height - airHeight(size))
}

/** The main widget with air quality, pollen and the wind rose below. */
class WuExpandedWidget : GlanceAppWidget() {

    // The chart has text, so it is drawn for the real size instead of being stretched to it.
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        WeatherSyncWorker.enqueueFirstForecast(context, initialState)

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val size = LocalSize.current
            val isDark = WidgetThemeSupport.isSystemDarkMode(context)
            val chart = remember(
                size,
                state.days,
                state.chartPoints,
                state.hourlyItems,
                state.viewMode,
                state.theme,
                state.tempUnit,
                state.appLanguage,
                state.alertMessage,
                isDark
            ) { MainWidgetLayout.renderChart(context, state, ExpandedWidgetLayout.forecastSize(size)) }
            val windRose = remember(state.hourlyItems, state.currentWindDirDeg, state.theme, state.appLanguage, isDark) {
                renderWindRose(context, state)
            }
            ExpandedWidgetContent(context, state, chart, windRose, size, interactive = true)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetSharedComponents.previewStateOrSample(WeatherStorageV2.readState(context))
        val windRose = renderWindRose(context, state, maxBytes = 36 * 1024)
        provideContent {
            val size = LocalSize.current
            val chart = remember(size) {
                MainWidgetLayout.renderChart(context, state, ExpandedWidgetLayout.forecastSize(size), maxBytes = 120 * 1024)
            }
            ExpandedWidgetContent(context, state, chart, windRose, size, interactive = false)
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        val fallback = WidgetSharedComponents.buildFallbackRemoteViews(context, "Daily Forecast 4×3")
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
    }
}

internal fun renderWindRose(context: Context, state: DailyWidgetStateV2, maxBytes: Int = 80 * 1024): Bitmap? {
    if (state.hourlyItems.isEmpty() && state.currentWindDirDeg == null) return null
    val side = (56f * context.resources.displayMetrics.density).roundToInt().coerceIn(64, 160)
    return ForecastChartRenderer.renderWindRoseBitmap(
        hourlyItems = state.hourlyItems,
        currentWindDirDeg = state.currentWindDirDeg,
        widthPx = side,
        heightPx = side,
        maxBitmapBytes = maxBytes,
        isLightBackground = WidgetThemeSupport.isLightChartBackground(context, state.theme),
        isEn = state.appLanguage == "en"
    )
}

@Composable
internal fun ExpandedWidgetContent(
    context: Context,
    state: DailyWidgetStateV2,
    chart: Bitmap?,
    windRose: Bitmap?,
    size: DpSize,
    interactive: Boolean
) {
    MainWidgetContent(
        context, state, chart, ExpandedWidgetLayout.forecastSize(size), interactive,
        footerHeight = ExpandedWidgetLayout.airHeight(size)
    ) { colors ->
        AirPanel(state, colors, windRose, size, interactive)
    }
}

@Composable
private fun AirPanel(
    state: DailyWidgetStateV2,
    colors: MainWidgetColors,
    windRose: Bitmap?,
    size: DpSize,
    interactive: Boolean
) {
    val palette = colors.palette
    val isEn = state.appLanguage == "en"
    val isLarge = ExpandedWidgetLayout.isAirLarge(size)
    fun number(value: Double?, decimals: Int) = value?.let { String.format(Locale.US, "%.${decimals}f", it) } ?: "–"

    Spacer(GlanceModifier.height(4.dp))
    Row(
        GlanceModifier.fillMaxWidth().height(ExpandedWidgetLayout.airHeight(size) - 4.dp)
            .background(colors.panel).cornerRadius(14.dp).padding(horizontal = 8.dp, vertical = 2.dp)
            .onClick(actionStartActivity<WeatherCoverActivity>().takeIf { interactive }),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.europeanAqi != null) Label("● ", palette.aqiColor(state.europeanAqi), 11.sp)
                val value = state.europeanAqi?.toString() ?: "–"
                val pm25 = if (isLarge || size.width < 300.dp) "" else " · PM2.5 ${number(state.pm25, 1)}"
                Label("AQI $value · ${state.aqiLabel(isEn)}$pm25", palette.primaryText, 12.sp, FontWeight.Bold)
            }
            if (isLarge) {
                Label(
                    "PM2.5 ${number(state.pm25, 1)} · PM10 ${number(state.pm10, 1)} · " +
                        "NO₂ ${number(state.no2, 0)} · O₃ ${number(state.o3, 0)}",
                    palette.secondaryText, 10.sp
                )
            }
            val pollen = state.dominantPollen(isEn)?.let { (name, amount) ->
                "$name ${number(amount, 0)} (${state.pollenRiskLabel(amount, isEn)})"
            } ?: if (isEn) "no data" else "нет данных"
            Label((if (isEn) "Pollen: " else "Пыльца: ") + pollen, palette.secondaryText, 10.sp)
        }
        state.currentWindSpeed?.let {
            Label(state.formatWind(it, isEn), palette.primaryText, 11.sp, FontWeight.Bold, GlanceModifier.padding(horizontal = 6.dp))
        }
        if (windRose != null) {
            Image(
                provider = ImageProvider(windRose),
                contentDescription = if (isEn) "Wind rose for 24 hours" else "Роза ветров за 24 часа",
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.size(if (isLarge) 58.dp else 32.dp)
            )
        }
    }
}

class WuExpandedWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WuExpandedWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherSyncWorker.schedulePeriodic(context, policy = ExistingPeriodicWorkPolicy.KEEP)
        WeatherSyncWorker.enqueueImmediate(context)
    }
}
