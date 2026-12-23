@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.MainActivity
import com.example.wuwidget.data.WeatherTimeUtils
import com.example.wuwidget.widget.ForecastChartRenderer
import kotlin.math.roundToInt

class WuCompactWidget : GlanceAppWidget() {

    private val COMPACT_2X1 = DpSize(110.dp, 56.dp)
    private val COMPACT_4X1 = DpSize(250.dp, 56.dp)

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_2X1, COMPACT_4X1)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WeatherStorageV2.readState(context)
        if (initialState.sunriseTime.isBlank() && !initialState.isLoading) {
            WeatherSyncWorker.enqueueImmediate(context)
        }
        val density = context.resources.displayMetrics.density

        var cachedKey: List<Any?>? = null
        var cachedMiniBitmap: Bitmap? = null

        provideContent {
            val state by WeatherStorageV2.observeState(context).collectAsState(initial = initialState)
            val size = LocalSize.current
            val isWide = size.width >= 200.dp

            val miniChartBitmap = if (!isWide || state.hourlyItems.isEmpty()) {
                null
            } else {
                val key = listOf(
                    state.activeCity.geocode,
                    state.updatedAt,
                    state.hourlyItems,
                    state.theme,
                    state.tempUnit
                )
                if (cachedKey == key) {
                    cachedMiniBitmap
                } else {
                    renderMiniChart(context, state, density).also {
                        cachedKey = key
                        cachedMiniBitmap = it
                    }
                }
            }

            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                CompactWidgetContent(
                    state = state,
                    palette = palette,
                    isWide = isWide,
                    miniChartBitmap = miniChartBitmap,
                    interactive = true
                )
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetSharedComponents.previewStateOrSample(WeatherStorageV2.readState(context))
        val density = context.resources.displayMetrics.density
        val miniChartBitmap = renderMiniChart(context, state, density, maxBytes = 56 * 1024)

        provideContent {
            val size = LocalSize.current
            val isWide = size.width >= 200.dp
            WidgetThemeSupport.WithWidgetTheme(context, state.theme) { palette ->
                CompactWidgetContent(
                    state = state,
                    palette = palette,
                    isWide = isWide,
                    miniChartBitmap = if (isWide) miniChartBitmap else null,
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

    private fun renderMiniChart(
        context: Context,
        state: DailyWidgetStateV2,
        density: Float,
        maxBytes: Int = 64 * 1024
    ): Bitmap? {
        if (state.hourlyItems.isEmpty()) return null
        val chartWidthPx = (128f * density).roundToInt().coerceIn(140, 360)
        val chartHeightPx = (48f * density).roundToInt().coerceIn(60, 120)
        return ForecastChartRenderer.renderMini6hChartBitmap(
            hourlyItems = state.hourlyItems,
            widthPx = chartWidthPx,
            heightPx = chartHeightPx,
            config = WidgetThemeSupport.chartBitmapConfig(state.theme),
            maxBitmapBytes = maxBytes,
            backgroundColor = WidgetThemeSupport.chartBackgroundColor(state.theme),
            isLightBackground = WidgetThemeSupport.isLightChartBackground(context, state.theme),
            isFahrenheit = state.tempUnit == TempUnit.FAHRENHEIT
        )
    }

    @Composable
    private fun CompactWidgetContent(
        state: DailyWidgetStateV2,
        palette: WidgetColorPalette,
        isWide: Boolean,
        miniChartBitmap: Bitmap?,
        interactive: Boolean
    ) {
        val isEn = state.appLanguage == "en"
        val activeCity = state.activeCity
        val effectiveTimezone = state.locationTimezone.ifBlank { activeCity.timezone }
        val isCurrentNight = WeatherTimeUtils.isNightNow(state.sunriseTime, state.sunsetTime, effectiveTimezone)
        val currentGlyph = state.currentIconCode?.let { WeatherTimeUtils.weatherGlyph(it, isCurrentNight) } ?: "☁"
        val currentTempText = state.formatTemp(state.currentTemperature, isEn)
        val today = state.days.firstOrNull()

        if (!isWide) {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(palette.bg)
                    .cornerRadius(14.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .let { if (interactive) it.clickable(actionStartActivity<MainActivity>()) else it },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.cities.size > 1) {
                        Text(
                            text = "📍",
                            style = TextStyle(color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier
                                .background(palette.buttonBg)
                                .cornerRadius(6.dp)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                .let { if (interactive) it.clickable(actionRunCallback<CycleCityAction>()) else it },
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.width(4.dp))
                    }
                    Text(
                        text = activeCity.name.ifBlank { if (isEn) "City" else "Город" },
                        style = TextStyle(color = palette.primaryText, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier.defaultWeight(),
                        maxLines = 1
                    )
                    Text(
                        text = "↻",
                        style = TextStyle(color = palette.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier
                            .background(palette.buttonBg)
                            .cornerRadius(6.dp)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .let { if (interactive) it.clickable(actionRunCallback<WidgetLocationRefreshAction>()) else it },
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.height(2.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$currentGlyph $currentTempText",
                        style = TextStyle(color = palette.primaryText, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    if (today != null) {
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        val rangeStr = "${state.formatTemp(today.tempMax, isEn)}/${state.formatTemp(today.tempMin, isEn)}"
                        val precipStr = if (today.precipChance >= 0) " · 💧${today.precipChance}%" else ""
                        Text(
                            text = "$rangeStr$precipStr",
                            style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                            modifier = GlanceModifier.defaultWeight(),
                            maxLines = 1
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(palette.bg)
                    .cornerRadius(14.dp)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .let { if (interactive) it.clickable(actionStartActivity<MainActivity>()) else it },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = GlanceModifier
                        .width(114.dp)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.cities.size > 1) {
                            Text(
                                text = "📍",
                                style = TextStyle(color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier
                                    .background(palette.buttonBg)
                                    .cornerRadius(6.dp)
                                    .padding(horizontal = 3.dp, vertical = 1.dp)
                                    .let { if (interactive) it.clickable(actionRunCallback<CycleCityAction>()) else it },
                                maxLines = 1
                            )
                            Spacer(modifier = GlanceModifier.width(3.dp))
                        }
                        Text(
                            text = activeCity.name.ifBlank { if (isEn) "City" else "Город" },
                            style = TextStyle(color = palette.primaryText, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.defaultWeight(),
                            maxLines = 1
                        )
                    }

                    Text(
                        text = "$currentGlyph $currentTempText",
                        style = TextStyle(color = palette.primaryText, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )

                    val detailText = when {
                        today != null && today.precipChance >= 0 ->
                            "${state.formatTemp(today.tempMax, isEn)}/${state.formatTemp(today.tempMin, isEn)} · 💧${today.precipChance}%"
                        state.currentHumidity != null ->
                            "💧${state.currentHumidity}%"
                        else -> ""
                    }
                    if (detailText.isNotEmpty()) {
                        Text(
                            text = detailText,
                            style = TextStyle(color = palette.secondaryText, fontSize = 9.sp),
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.width(4.dp))

                if (miniChartBitmap != null) {
                    Image(
                        provider = ImageProvider(miniChartBitmap),
                        contentDescription = "6h Forecast Chart",
                        contentScale = ContentScale.FillBounds,
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                    )
                } else {
                    Text(
                        text = if (isEn) "Updating..." else "Обновление...",
                        style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                        modifier = GlanceModifier.defaultWeight(),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.width(4.dp))

                Text(
                    text = "↻",
                    style = TextStyle(color = palette.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier
                        .background(palette.buttonBg)
                        .cornerRadius(8.dp)
                        .padding(horizontal = 5.dp, vertical = 3.dp)
                        .let { if (interactive) it.clickable(actionRunCallback<WidgetLocationRefreshAction>()) else it },
                    maxLines = 1
                )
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
