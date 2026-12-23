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
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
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
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.MainActivity
import com.example.wuwidget.widget.ForecastChartRenderer
import java.util.Locale
import kotlin.math.roundToInt

class WuExpandedWidget : GlanceAppWidget() {

    private val STANDARD_4X3 = DpSize(250.dp, 200.dp)
    private val TALL_4X4 = DpSize(360.dp, 280.dp)

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(STANDARD_4X3, TALL_4X4)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        if (initialState.sunriseTime.isBlank() && !initialState.isLoading) {
            WeatherSyncWorker.enqueueImmediate(context)
        }
        val density = context.resources.displayMetrics.density

        // Android 17 RemoteViews bitmap hoisting: both responsive buckets share one chart & one wind rose instance.
        var cachedChartKey: List<Any?>? = null
        var cachedChartBitmap: Bitmap? = null
        var cachedRoseKey: List<Any?>? = null
        var cachedRoseBitmap: Bitmap? = null

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val size = LocalSize.current
            val hourlyMode = state.viewMode == ForecastViewModeV2.HOURLY
            val isTall = size.height >= 260.dp

            val chartKey = listOf(
                state.activeCity.geocode,
                state.updatedAt,
                state.days,
                state.chartPoints,
                state.hourlyItems,
                state.viewMode,
                state.theme,
                state.tempUnit
            )
            val chartBitmap = if (cachedChartKey == chartKey) {
                cachedChartBitmap
            } else {
                renderSharedChart(context, state, hourlyMode, density).also {
                    cachedChartKey = chartKey
                    cachedChartBitmap = it
                }
            }

            val roseKey = listOf(
                state.activeCity.geocode,
                state.updatedAt,
                state.hourlyItems,
                state.currentWindDirDeg,
                state.theme,
                state.appLanguage
            )
            val windRoseBitmap = if (cachedRoseKey == roseKey) {
                cachedRoseBitmap
            } else {
                renderSharedWindRose(context, state, density).also {
                    cachedRoseKey = roseKey
                    cachedRoseBitmap = it
                }
            }

            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                ExpandedWidgetContent(
                    context = context,
                    state = state,
                    palette = palette,
                    chartBitmap = chartBitmap,
                    windRoseBitmap = windRoseBitmap,
                    hourlyMode = hourlyMode,
                    isTall = isTall,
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
        val windRoseBitmap = renderSharedWindRose(context, state, density, maxBytes = 36 * 1024)

        provideContent {
            val size = LocalSize.current
            val isTall = size.height >= 260.dp
            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                ExpandedWidgetContent(
                    context = context,
                    state = state,
                    palette = palette,
                    chartBitmap = chartBitmap,
                    windRoseBitmap = windRoseBitmap,
                    hourlyMode = hourlyMode,
                    isTall = isTall,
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
        val fallback = WidgetSharedComponents.buildFallbackRemoteViews(context, "Daily Forecast 4×3")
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
        val chartHeightPx = (96f * density).roundToInt().coerceIn(110, 240)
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

    private fun renderSharedWindRose(
        context: Context,
        state: DailyWidgetStateV2,
        density: Float,
        maxBytes: Int = 48 * 1024
    ): Bitmap? {
        if (state.hourlyItems.isEmpty() && state.currentWindDirDeg == null) return null
        val isLightBg = WidgetThemeSupport.isLightChartBackground(context, state.theme)
        val rosePx = (56f * density).roundToInt().coerceIn(64, 140)
        return ForecastChartRenderer.renderWindRoseBitmap(
            hourlyItems = state.hourlyItems,
            currentWindDirDeg = state.currentWindDirDeg,
            widthPx = rosePx,
            heightPx = rosePx,
            maxBitmapBytes = maxBytes,
            backgroundColor = null,
            isLightBackground = isLightBg,
            isEn = state.appLanguage == "en"
        )
    }

    @Composable
    private fun ExpandedWidgetContent(
        context: Context,
        state: DailyWidgetStateV2,
        palette: WidgetColorPalette,
        chartBitmap: Bitmap?,
        windRoseBitmap: Bitmap?,
        hourlyMode: Boolean,
        isTall: Boolean,
        interactive: Boolean
    ) {
        val isEn = state.appLanguage == "en"

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(palette.bg)
                .cornerRadius(14.dp)
                .padding(3.dp)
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
                                showPrecipLine = false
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

            // Air Quality, Pollen & Wind Rose Panel
            Spacer(modifier = GlanceModifier.height(2.dp))
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(palette.buttonBg)
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = if (isTall) 6.dp else 4.dp)
                    .let { if (interactive) it.clickable(actionStartActivity<MainActivity>()) else it },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val aqiValStr = state.europeanAqi?.toString() ?: "--"
                    val fontAqi = if (isTall) 12.sp else 11.sp
                    Text(
                        text = "AQI: $aqiValStr · ${state.aqiLabel(isEn)}",
                        style = TextStyle(color = palette.aqiColor(state.europeanAqi), fontSize = fontAqi, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )

                    val pm25Str = state.pm25?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
                    val pm10Str = state.pm10?.let { String.format(Locale.US, "%.1f", it) } ?: "--"
                    val no2Str = state.no2?.let { String.format(Locale.US, "%.0f", it) } ?: "--"
                    val o3Str = state.o3?.let { String.format(Locale.US, "%.0f", it) } ?: "--"
                    val fontDetails = if (isTall) 10.sp else 9.sp
                    Text(
                        text = "PM2.5: $pm25Str · PM10: $pm10Str · NO₂: $no2Str · O₃: $o3Str",
                        style = TextStyle(color = palette.primaryText, fontSize = fontDetails),
                        maxLines = 1
                    )

                    val domPollen = state.dominantPollen(isEn)
                    val pollenLine = if (domPollen != null) {
                        val valText = String.format(Locale.US, "%.0f", domPollen.second)
                        val risk = state.pollenRiskLabel(domPollen.second, isEn)
                        if (isEn) "🌿 Pollen: ${domPollen.first} $valText ($risk)" else "🌿 Пыльца: ${domPollen.first} $valText ($risk)"
                    } else {
                        if (isEn) "🌿 Pollen: No data" else "🌿 Пыльца: Нет данных"
                    }
                    Text(
                        text = pollenLine,
                        style = TextStyle(color = palette.headerText, fontSize = fontDetails, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                }

                if (windRoseBitmap != null) {
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val roseImageDp = if (isTall) 56.dp else 46.dp
                        Image(
                            provider = ImageProvider(windRoseBitmap),
                            contentDescription = "Wind Rose",
                            contentScale = ContentScale.Fit,
                            modifier = GlanceModifier.size(roseImageDp)
                        )
                        val speedStr = state.currentWindSpeed?.let { state.formatWind(it, isEn) } ?: "--"
                        val fontSpeed = if (isTall) 9.sp else 8.sp
                        Text(
                            text = speedStr,
                            style = TextStyle(color = palette.primaryText, fontSize = fontSpeed, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = GlanceModifier.height(2.dp))

            WidgetSharedComponents.ViewModeFooter(
                state = state,
                palette = palette,
                isEn = isEn,
                verticalPaddingDp = 4,
                interactive = interactive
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
