@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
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
import com.example.wuwidget.EXTRA_WIDGET_REQUEST_GPS
import com.example.wuwidget.MainActivity
import com.example.wuwidget.R
import com.example.wuwidget.cover.WeatherCoverActivity
import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.Sky
import com.example.wuwidget.data.WeatherTimeUtils
import com.example.wuwidget.data.glass
import com.example.wuwidget.data.icon
import com.example.wuwidget.widget.OverlayChartColors
import com.example.wuwidget.widget.OverlayChartRenderer
import androidx.glance.appwidget.action.actionStartActivity as actionStartIntentActivity

internal object MainWidgetLayout {
    private const val HOUR_COLUMNS = 6

    /** From this height the current weather gets its own row. */
    val TALL = 220.dp

    /** From this height there is room for both the chart and precipitation in the columns. */
    val MEDIUM = 170.dp

    /** Below this height the chart would be a thin strip, so it is hidden. */
    val CHART = 150.dp

    /** Enough for precipitation in the columns when there is no chart. */
    val SHORT = 126.dp

    fun showsPrecipitation(height: Dp): Boolean = height >= MEDIUM || (height >= SHORT && height < CHART)
    val WIDE = 340.dp

    /** A warning takes the place of the small icons on a low widget, so that precipitation is never cut off. */
    fun showsIcons(height: Dp, hasAlert: Boolean): Boolean = !hasAlert || height >= CHART

    /** Hours whose place in the chart is right under the middle of each column. */
    fun columnIndices(hours: Int): List<Int> {
        val columns = minOf(HOUR_COLUMNS, hours)
        return List(columns) { ((it + 0.5f) * hours / columns).toInt() }
    }

    /** Precipitation amounts under the chart, one per column; blank for dry columns. */
    fun amounts(
        state: DailyWidgetStateV2,
        withMarkers: Boolean,
        hourly: Boolean = state.viewMode == ForecastViewModeV2.HOURLY
    ): List<String> {
        val isEn = state.appLanguage == "en"
        fun text(rainMm: Double, snowCm: Double, thunder: Boolean): String {
            val amount = ForecastSummary.mainAmount(rainMm, snowCm, isEn)
            return if (amount.isEmpty() || !withMarkers) amount else ForecastSummary.marker(rainMm, snowCm, thunder) + amount
        }
        fun isThunder(iconCode: Int) = ForecastSummary.sky(iconCode) == Sky.THUNDER
        if (!hourly) {
            return state.days.map {
                text(it.precipMm, it.snowCm, isThunder(it.dayIconCode) || isThunder(it.nightIconCode))
            }
        }
        val hours = state.hourlyItems
        val columns = minOf(HOUR_COLUMNS, hours.size)
        return List(columns) { column ->
            val part = hours.subList(column * hours.size / columns, (column + 1) * hours.size / columns)
            text(part.sumOf { it.precipMm }, part.sumOf { it.snowCm }, part.any { isThunder(it.iconCode) })
        }
    }

    /** Space left for the chart, so that its text is drawn at the size it is shown. */
    fun chartSize(size: DpSize, state: DailyWidgetStateV2): DpSize {
        var used = 79.dp // paddings, header, day or hour, icon and temperature
        if (size.height >= TALL) used += if (state.currentTemperature != null) 62.dp else 12.dp // current weather and wind
        if (showsPrecipitation(size.height)) used += 13.dp
        if (state.alertMessage.isNotEmpty()) used += 18.dp
        if (amounts(state, withMarkers = false).any { it.isNotEmpty() }) used += 14.dp
        return DpSize(size.width - 16.dp, maxOf(size.height - used - 32.dp, 20.dp))
    }

    fun renderChart(context: Context, state: DailyWidgetStateV2, size: DpSize, maxBytes: Int = 480 * 1024): Bitmap? {
        if (size.height < CHART) return null
        return renderChart(context, state, chartSize(size, state), state.viewMode == ForecastViewModeV2.HOURLY, maxBytes)
    }

    /** Draws a chart that is shown at the size [chart]. */
    fun renderChart(context: Context, state: DailyWidgetStateV2, chart: DpSize, hourly: Boolean, maxBytes: Int): Bitmap? {
        val density = context.resources.displayMetrics.density
        val colors = if (WidgetThemeSupport.isLightChartBackground(context, state.theme)) {
            OverlayChartColors(
                temperature = 0xFFD97706.toInt(), rain = 0xFF0284C7.toInt(), snow = 0xFF64748B.toInt(),
                night = 0x14334155, divider = 0x33334155,
                isLight = true
            )
        } else {
            OverlayChartColors(
                temperature = 0xFFFFB057.toInt(), rain = 0xFF7FE3FF.toInt(), snow = Color.White.toArgb(),
                night = 0x30000A24, divider = 0x33FFFFFF,
                isLight = false
            )
        }
        return OverlayChartRenderer.render(
            points = if (hourly) {
                OverlayChartRenderer.hourlyPoints(state.hourlyItems)
            } else {
                OverlayChartRenderer.dailyPoints(state.days, state.chartPoints)
            },
            dividers = if (hourly) 0 else state.days.size,
            colors = colors,
            widthDp = chart.width.value,
            heightDp = chart.height.value,
            density = density,
            maxBitmapBytes = maxBytes,
            formatTemperature = { state.formatTemp(it).removeSuffix("F") }
        )
    }
}

internal data class MainWidgetColors(val palette: WidgetColorPalette, val panel: ColorProvider, val precipitation: ColorProvider)

/** The default (dark) theme takes the cover screen's sky; the other themes keep their own backgrounds. */
internal fun colorsFor(theme: WidgetTheme, palette: WidgetColorPalette): MainWidgetColors = when (theme) {
    WidgetTheme.DARK -> MainWidgetColors(
        palette.copy(
            secondaryText = ColorProvider(Color(0xFFDCEBFA)),
            activeTabBg = ColorProvider(Color(0xFFFFFFFF)),
            activeTabText = ColorProvider(Color(0xFF1B51A3)),
            alertBg = ColorProvider(Color(0x66401F00)),
            alertText = ColorProvider(Color(0xFFFFE0B8)),
            errorBg = ColorProvider(Color(0x66401F00)),
            errorText = ColorProvider(Color(0xFFFFE0B8))
        ),
        panel = ColorProvider(Color(0x33001433)),
        precipitation = ColorProvider(Color(0xFF7FE3FF))
    )
    WidgetTheme.TRANSPARENT -> MainWidgetColors(
        palette, ColorProvider(Color(0x33000000)), ColorProvider(Color(0xFF7FE3FF))
    )
    WidgetTheme.LIGHT -> MainWidgetColors(palette, ColorProvider(Color(0xFFE8EFF7)), ColorProvider(Color(0xFF0369A1)))
    WidgetTheme.MATERIAL_YOU -> MainWidgetColors(palette, palette.buttonBg, palette.precipText)
}

/** Weather right now, as every widget shows it. */
internal class CurrentSky(state: DailyWidgetStateV2) {
    val iconCode = state.currentIconCode ?: state.days.firstOrNull()?.dayIconCode ?: 32
    val sky = ForecastSummary.sky(iconCode)
    val isNight = WeatherTimeUtils.isNightNow(
        state.sunriseTime, state.sunsetTime, state.locationTimezone.ifBlank { state.activeCity.timezone }
    )
}

/** The dark theme shows the weather on the glass: drops, condensation or sun glare. [size] is the whole widget. */
internal fun GlanceModifier.widgetBackground(
    theme: WidgetTheme, palette: WidgetColorPalette, current: CurrentSky, size: DpSize
): GlanceModifier {
    if (theme != WidgetTheme.DARK) return background(palette.bg)
    // Older versions cannot round the corners of a picture, so they get a plain sky with rounded corners.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        val drawable = when {
            current.isNight -> R.drawable.widget_sky_night
            current.sky == Sky.CLEAR || current.sky == Sky.PARTLY_CLOUDY -> R.drawable.widget_sky_day
            else -> R.drawable.widget_sky_overcast
        }
        return background(ImageProvider(drawable))
    }
    val isTall = size.width / size.height < 1.5f
    return background(ImageProvider(current.sky.glass(current.isNight, isTall)), ContentScale.Crop)
}

/**
 * The forecast in the style of the cover screen. [size] is the space for it; a [footer] of the height [footerHeight]
 * goes below, on the same background.
 */
@Composable
internal fun MainWidgetContent(
    context: Context,
    state: DailyWidgetStateV2,
    chart: Bitmap?,
    size: DpSize,
    interactive: Boolean,
    footerHeight: Dp = 0.dp,
    footer: (@Composable (MainWidgetColors) -> Unit)? = null
) {
    WidgetThemeSupport.WithWidgetTheme(context, state.theme) { base ->
        val colors = colorsFor(state.theme, base)
        val isEn = state.appLanguage == "en"
        val current = CurrentSky(state)
        val iconCode = current.iconCode
        val isNight = current.isNight
        val tall = size.height >= MainWidgetLayout.TALL
        val openApp = actionStartActivity<WeatherCoverActivity>().takeIf { interactive }

        Column(
            GlanceModifier.fillMaxSize()
                .widgetBackground(state.theme, colors.palette, current, DpSize(size.width, size.height + footerHeight))
                .cornerRadius(20.dp).padding(8.dp)
        ) {
            Header(context, state, colors, iconCode, isNight, isEn, size, interactive, openApp)
            if (tall) CurrentWeather(state, colors, iconCode, isNight, isEn, openApp)
            Spacer(GlanceModifier.height(4.dp))
            if (state.lastError.isNotEmpty() && state.days.isEmpty()) {
                Label(
                    state.lastError, colors.palette.errorText, 12.sp,
                    modifier = GlanceModifier.fillMaxWidth().background(colors.palette.errorBg).cornerRadius(10.dp).padding(8.dp),
                    maxLines = 3
                )
            } else {
                WidgetSharedComponents.AlertBanner(state.alertMessage, colors.palette)
                Column(
                    GlanceModifier.fillMaxWidth().defaultWeight().background(colors.panel).cornerRadius(14.dp)
                        .padding(vertical = 4.dp).onClick(openApp)
                ) {
                    ForecastColumns(state, colors, isEn, size)
                    if (chart != null) {
                        Image(
                            provider = ImageProvider(chart),
                            contentDescription = ForecastSummary.precipitationSummary(state.hourlyItems, isEn),
                            contentScale = ContentScale.FillBounds,
                            modifier = GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 3.dp)
                        )
                        AmountsRow(MainWidgetLayout.amounts(state, withMarkers = size.width >= MainWidgetLayout.WIDE), colors)
                    }
                }
            }
            if (state.days.isNotEmpty()) footer?.invoke(colors)
        }
    }
}

@Composable
private fun Header(
    context: Context,
    state: DailyWidgetStateV2,
    colors: MainWidgetColors,
    iconCode: Int,
    isNight: Boolean,
    isEn: Boolean,
    size: DpSize,
    interactive: Boolean,
    openApp: Action?
) {
    val palette = colors.palette
    val tall = size.height >= MainWidgetLayout.TALL
    val wide = size.width >= MainWidgetLayout.WIDE
    val hasCurrent = state.currentTemperature != null
    Row(GlanceModifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!tall && hasCurrent) {
            Row(GlanceModifier.onClick(openApp), verticalAlignment = Alignment.CenterVertically) {
                SkyImage(iconCode, isNight, 24.dp)
                Label(
                    state.formatTemp(state.currentTemperature).removeSuffix("F"), palette.primaryText, 20.sp, FontWeight.Bold,
                    GlanceModifier.padding(start = 4.dp)
                )
                HighLow(state, palette, 9.sp)
            }
        }
        // With several cities a tap on the name switches to the next one.
        val cityAction = if (interactive && state.cities.size > 1) actionRunCallback<CycleCityAction>() else openApp
        Column(GlanceModifier.defaultWeight().padding(end = 4.dp).onClick(cityAction)) {
            Label(
                state.activeCity.name.ifBlank { if (isEn) "Location not set" else "Локация не задана" },
                palette.primaryText, if (tall) 15.sp else 13.sp, FontWeight.Bold
            )
            val sky = ForecastSummary.skyLabel(iconCode, isEn).takeIf { !tall && hasCurrent && !state.isStale() }
            UpdateTime(state, palette, sky)
        }
        state.europeanAqi?.takeIf { wide }?.let { aqi ->
            Label("AQI $aqi", palette.primaryText, 11.sp, FontWeight.Medium, GlanceModifier.padding(horizontal = 6.dp))
        }
        Row(GlanceModifier.background(colors.panel).cornerRadius(12.dp).padding(2.dp)) {
            val fiveDay = state.viewMode == ForecastViewModeV2.FIVE_DAY
            ModeTab(
                if (isEn) "5 d" else "5 дн", fiveDay, palette,
                actionRunCallback<ShowFiveDayForecastAction>().takeIf { interactive }
            )
            ModeTab(
                if (isEn) "24 h" else "24 ч", !fiveDay, palette,
                actionRunCallback<ShowHourlyForecastAction>().takeIf { interactive }
            )
        }
        if (wide) {
            val gpsIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_WIDGET_REQUEST_GPS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            IconAction(
                R.drawable.ic_widget_locate, if (isEn) "Find my location" else "Определить местоположение", palette,
                actionStartIntentActivity(gpsIntent).takeIf { interactive }
            )
        }
        IconAction(
            R.drawable.ic_notif_refresh, if (isEn) "Refresh" else "Обновить", palette,
            actionRunCallback<WidgetLocationRefreshAction>().takeIf { interactive }
        )
    }
}

@Composable
private fun CurrentWeather(
    state: DailyWidgetStateV2,
    colors: MainWidgetColors,
    iconCode: Int,
    isNight: Boolean,
    isEn: Boolean,
    openApp: Action?
) {
    if (state.currentTemperature == null) return
    val palette = colors.palette
    val feelsLike = state.currentApparentTemperature?.takeIf { it != state.currentTemperature }?.let {
        (if (isEn) " · feels " else " · ощущ. ") + state.formatTemp(it)
    }.orEmpty()
    val details = listOfNotNull(
        state.currentPressure?.let { state.formatPressure(it, isEn) },
        state.currentHumidity?.let { "$it%" },
        state.currentUvIndex?.takeIf { it > 5.0 }?.let { (if (isEn) "UV " else "УФ ") + it.toInt() }
    ).joinToString(" · ")
    Row(GlanceModifier.fillMaxWidth().onClick(openApp), verticalAlignment = Alignment.CenterVertically) {
        Label(state.formatTemp(state.currentTemperature), palette.primaryText, 36.sp, FontWeight.Bold)
        HighLow(state, palette, 12.sp)
        Column(GlanceModifier.defaultWeight().padding(horizontal = 6.dp)) {
            Label(ForecastSummary.skyLabel(iconCode, isEn) + feelsLike, palette.primaryText, 13.sp, FontWeight.Medium)
            if (details.isNotEmpty()) Label(details, palette.secondaryText, 11.sp)
            if (state.sunriseTime.isNotBlank() && state.sunsetTime.isNotBlank()) {
                Label(
                    "☼ ${state.sunriseTime} – ${state.sunsetTime}  ${WidgetSharedComponents.moonPhaseEmoji()}",
                    palette.secondaryText, 11.sp
                )
            }
        }
        SkyImage(iconCode, isNight, 44.dp)
    }
}

/** Time of the forecast, followed by [details]; it stands out when the forecast is out of date. */
@Composable
internal fun UpdateTime(state: DailyWidgetStateV2, palette: WidgetColorPalette, details: String? = null) {
    if (state.days.isEmpty()) return
    val color = if (state.isStale()) palette.alertText else palette.secondaryText
    val weight = if (state.isStale()) FontWeight.Bold else FontWeight.Normal
    Label(listOfNotNull(state.updateLabel(), details).joinToString(" · "), color, 10.sp, weight)
}

/** Today's high over the low, right beside the current temperature. */
@Composable
internal fun HighLow(state: DailyWidgetStateV2, palette: WidgetColorPalette, size: TextUnit) {
    val today = state.days.firstOrNull() ?: return
    Column(GlanceModifier.padding(start = 4.dp, end = 6.dp)) {
        Label(state.formatTemp(today.tempMax).removeSuffix("F"), palette.primaryText, size, FontWeight.Medium)
        Label(state.formatTemp(today.tempMin).removeSuffix("F"), palette.secondaryText, size)
    }
}

/** Precipitation amounts, each under its own column of the forecast. */
@Composable
internal fun AmountsRow(amounts: List<String>, colors: MainWidgetColors) {
    if (amounts.all { it.isEmpty() }) return
    Row(GlanceModifier.fillMaxWidth()) {
        amounts.forEach { amount ->
            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Label(amount, colors.precipitation, 9.sp, FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ForecastColumns(state: DailyWidgetStateV2, colors: MainWidgetColors, isEn: Boolean, size: DpSize) {
    val showIcons = MainWidgetLayout.showsIcons(size.height, state.alertMessage.isNotEmpty())
    Row(GlanceModifier.fillMaxWidth()) {
        if (state.viewMode == ForecastViewModeV2.HOURLY) {
            MainWidgetLayout.columnIndices(state.hourlyItems.size).forEach { index ->
                val hour = state.hourlyItems[index]
                val night = hour.isNight
                    ?: WeatherTimeUtils.isNightAtTimeLabel(hour.timeLabel, state.sunriseTime, state.sunsetTime)
                ForecastColumn(
                    GlanceModifier.defaultWeight(), colors, size, hour.timeLabel, hour.iconCode, night,
                    temperature = state.formatTemp(hour.temp).removeSuffix("F"),
                    precipitation = "${hour.precipChance}%",
                    wind = "${WidgetSharedComponents.windArrow(hour.windDirDeg)} ${state.formatWind(hour.windSpeed, isEn)}",
                    showIcon = showIcons
                )
            }
        } else {
            state.days.forEachIndexed { index, day ->
                val label = if (index == 0) (if (isEn) "Today" else "Сегодня") else day.label
                val high = state.formatTemp(day.tempMax).removeSuffix("F")
                val low = state.formatTemp(day.tempMin).removeSuffix("F")
                ForecastColumn(
                    GlanceModifier.defaultWeight(), colors, size, label, day.dayIconCode, night = false,
                    temperature = "$high $low",
                    // With the chart visible, amounts are written under it and the column shows the chance.
                    precipitation = ForecastSummary.mainAmount(day.precipMm, day.snowCm, isEn)
                        .takeIf { it.isNotEmpty() && size.height < MainWidgetLayout.CHART }
                        ?: if (day.precipChance >= 0) "${day.precipChance}%" else "–",
                    wind = "${WidgetSharedComponents.windArrow(day.windDirDeg)} ${state.formatWind(day.windSpeed, isEn)}",
                    showIcon = showIcons
                )
            }
        }
    }
}

@Composable
private fun ForecastColumn(
    modifier: GlanceModifier,
    colors: MainWidgetColors,
    size: DpSize,
    label: String,
    iconCode: Int,
    night: Boolean,
    temperature: String,
    precipitation: String,
    wind: String,
    showIcon: Boolean
) {
    val palette = colors.palette
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Label(label, palette.primaryText, 10.sp, FontWeight.Medium)
        if (showIcon) SkyImage(iconCode, night, 20.dp)
        Label(temperature, palette.primaryText, 12.sp, FontWeight.Bold)
        if (MainWidgetLayout.showsPrecipitation(size.height)) Label(precipitation, colors.precipitation, 10.sp, FontWeight.Medium)
        if (size.height >= MainWidgetLayout.TALL) Label(wind, palette.secondaryText, 9.sp)
    }
}

@Composable
private fun ModeTab(text: String, active: Boolean, palette: WidgetColorPalette, action: Action?) {
    val base = if (active) GlanceModifier.background(palette.activeTabBg).cornerRadius(10.dp) else GlanceModifier
    Box(base.height(26.dp).padding(horizontal = 7.dp).onClick(action), contentAlignment = Alignment.Center) {
        Label(text, if (active) palette.activeTabText else palette.primaryText, 11.sp, FontWeight.Bold)
    }
}

@Composable
internal fun IconAction(icon: Int, description: String, palette: WidgetColorPalette, action: Action?) {
    Image(
        provider = ImageProvider(icon),
        contentDescription = description,
        colorFilter = ColorFilter.tint(palette.primaryText),
        modifier = GlanceModifier.width(32.dp).height(32.dp).padding(7.dp).onClick(action)
    )
}

@Composable
internal fun SkyImage(iconCode: Int, isNight: Boolean, side: Dp) {
    Image(ImageProvider(ForecastSummary.sky(iconCode).icon(isNight)), contentDescription = null, modifier = GlanceModifier.size(side))
}

@Composable
internal fun Label(
    text: String,
    color: ColorProvider,
    size: TextUnit,
    weight: FontWeight = FontWeight.Normal,
    modifier: GlanceModifier = GlanceModifier,
    maxLines: Int = 1
) {
    Text(text, modifier, TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = TextAlign.Start), maxLines)
}

internal fun GlanceModifier.onClick(action: Action?): GlanceModifier = if (action != null) clickable(action) else this
