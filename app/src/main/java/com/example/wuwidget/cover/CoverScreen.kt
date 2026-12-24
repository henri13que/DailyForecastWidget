package com.example.wuwidget.cover

import android.os.Build
import android.view.Display
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.wuwidget.R
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.Sky
import com.example.wuwidget.data.WeatherTimeUtils
import com.example.wuwidget.data.icon
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.widget.ForecastChartRenderer
import kotlin.math.abs

private val Primary = Color.White
private val Secondary = Color(0xFFDCEBFA)
private val Sun = Color(0xFFFFB057)
private val Rain = Color(0xFF7FE3FF)
private val Snow = Color.White
private val NightShade = Color(0x24000A24)
private val LabelShadow = Shadow(Color(0xCC001433), blurRadius = 6f)
private val Panel = Color(0x33001433)

/** Tallest bar as a share of the plot, so amounts stay below most of the temperature line. */
private const val MAX_BAR_SHARE = 0.5f

/** Chart panel height the layout is planned for, and the most it may take on a tall display. */
private val CHART_HEIGHT = 150.dp
private val MAX_PANEL_HEIGHT = 420.dp

/** Displays wider than this get larger text. */
private val BASE_WIDTH = 440.dp

/** Size of the row of days at normal scale. */
private val DAYS_WIDTH = 260.dp
private val DAYS_HEIGHT = 90.dp
private const val MIN_SCALE = 0.6f
private const val MAX_SCALE = 1.4f

/**
 * The Razr reports no cutout for the cameras on its outer display. On the Razr 70 Ultra they cover
 * x 585–1080 and y 923–1272 of 1080x1272 px (system property persist.sys.cli.display_cutout).
 */
private const val RAZR_CAMERA_HEIGHT_SHARE = 349f / 1272f
private const val RAZR_FREE_WIDTH_SHARE = 585f / 1080f

@Composable
internal fun CoverScreen(
    state: DailyWidgetStateV2?,
    onSelectCity: (Int, CityItem) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val iconCode = state?.currentIconCode ?: state?.days?.firstOrNull()?.dayIconCode ?: 32
    val isNight = state != null &&
        WeatherTimeUtils.isNightNow(state.sunriseTime, state.sunsetTime, state.locationTimezone)
    val sky = ForecastSummary.sky(iconCode)
    val background = when {
        isNight -> listOf(Color(0xFF0B1533), Color(0xFF24407A))
        sky == Sky.CLEAR || sky == Sky.PARTLY_CLOUDY -> listOf(Color(0xFF1B51A3), Color(0xFF2277BD))
        else -> listOf(Color(0xFF33475F), Color(0xFF4D6A86))
    }

    val strip = rememberCameraStrip()
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(background))) {
        if (state == null) return@Box
        val isEn = state.appLanguage == "en"
        val hasForecast = state.days.isNotEmpty()
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = strip?.height ?: 0.dp)))
        ) {
            // Nothing scrolls: the chart takes the space that is left, and on small displays everything shrinks.
            val fontScale = LocalDensity.current.fontScale
            val fixedHeight = 125.dp + (if (strip == null) 185.dp else 115.dp) * fontScale
            Scaled(coverScale(maxWidth, maxHeight, fixedHeight + CHART_HEIGHT)) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Header(state, isEn, onSelectCity, onRefresh, onOpenSettings)
                    if (hasForecast) {
                        CurrentWeather(state, iconCode, sky, isNight, isEn)
                        HourlyPanel(state, isEn, Modifier.weight(1f, fill = false).heightIn(max = MAX_PANEL_HEIGHT))
                        if (strip == null) DaysRow(state, isEn)
                    } else {
                        EmptyForecast(state, isEn, onRefresh)
                    }
                }
            }
        }
        if (strip != null && hasForecast) {
            BoxWithConstraints(
                Modifier
                    .align(if (strip.atEnd) Alignment.BottomEnd else Alignment.BottomStart)
                    .size(strip.width, strip.height)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
                contentAlignment = Alignment.Center
            ) {
                Scaled(minOf(maxWidth / DAYS_WIDTH, maxHeight / DAYS_HEIGHT).coerceIn(MIN_SCALE, MAX_SCALE)) {
                    DaysRow(state, isEn)
                }
            }
        }
    }
}

/** Free part of the bottom of the display, beside the cameras, when the app runs full screen on an outer display. */
private data class CameraStrip(val width: Dp, val height: Dp, val atEnd: Boolean)

@Composable
private fun rememberCameraStrip(): CameraStrip? {
    val density = LocalDensity.current
    val view = LocalView.current
    // Read as state, so the strip is found again when the app moves between displays.
    val cutoutBottom = WindowInsets.displayCutout.getBottom(density)
    val window = LocalWindowInfo.current.containerSize
    val safeBottom = WindowInsets.safeDrawing.getBottom(density)
    return remember(cutoutBottom, safeBottom, window, density) {
        if (cutoutBottom == 0) {
            val height = window.height * RAZR_CAMERA_HEIGHT_SHARE
            // In the default mode Motorola ends the window above the cameras, so it is wider than high.
            val isFullScreenRazr = Build.MANUFACTURER.equals("motorola", ignoreCase = true) &&
                (view.display?.displayId ?: Display.DEFAULT_DISPLAY) != Display.DEFAULT_DISPLAY &&
                window.height > window.width && safeBottom < height / 2
            return@remember if (!isFullScreenRazr) null else with(density) {
                CameraStrip((window.width * RAZR_FREE_WIDTH_SHARE).toDp(), height.toDp(), atEnd = false)
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@remember null
        val cameras = view.rootWindowInsets?.displayCutout?.boundingRectBottom ?: return@remember null
        if (cameras.isEmpty) return@remember null
        val left = cameras.left
        val right = window.width - cameras.right
        with(density) {
            CameraStrip(maxOf(left, right).toDp(), cutoutBottom.toDp(), atEnd = right > left)
                .takeIf { it.width >= DAYS_WIDTH * MIN_SCALE && it.height >= DAYS_HEIGHT * MIN_SCALE }
        }
    }
}

/** Scale at which [needed] fits the height; larger displays get larger text up to [MAX_SCALE]. */
private fun coverScale(width: Dp, height: Dp, needed: Dp): Float {
    val byHeight = height / needed
    return if (byHeight < 1f) byHeight.coerceAtLeast(MIN_SCALE) else minOf(byHeight, width / BASE_WIDTH).coerceIn(1f, MAX_SCALE)
}

@Composable
private fun Scaled(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * scale, density.fontScale),
        content = content
    )
}

@Composable
private fun Header(
    state: DailyWidgetStateV2,
    isEn: Boolean,
    onSelectCity: (Int, CityItem) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .clickable(enabled = state.cities.size > 1) { menuOpen = true },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    state.locationName.ifBlank { state.activeCity.name },
                    Modifier.weight(1f, fill = false),
                    color = Primary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.cities.size > 1) {
                    Icon(
                        painterResource(R.drawable.ic_cover_expand),
                        contentDescription = if (isEn) "Choose city" else "Выбрать город",
                        tint = Primary
                    )
                }
            }
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                state.cities.forEachIndexed { index, city ->
                    DropdownMenuItem(
                        text = { Text(city.name) },
                        onClick = {
                            menuOpen = false
                            onSelectCity(index, city)
                        }
                    )
                }
            }
        }
        IconButton(onRefresh, enabled = !state.isLoading) {
            Icon(
                painterResource(R.drawable.ic_notif_refresh),
                contentDescription = if (isEn) "Refresh" else "Обновить",
                modifier = Modifier.size(20.dp),
                tint = if (state.isLoading) Primary.copy(alpha = 0.4f) else Primary
            )
        }
        IconButton(onOpenSettings) {
            Icon(
                painterResource(R.drawable.ic_cover_settings),
                contentDescription = if (isEn) "Settings" else "Настройки",
                modifier = Modifier.size(20.dp),
                tint = Primary
            )
        }
    }
}

@Composable
private fun EmptyForecast(state: DailyWidgetStateV2, isEn: Boolean, onRefresh: () -> Unit) {
    val message = when {
        state.lastError.isNotBlank() -> state.lastError
        isEn -> "Loading the forecast…"
        else -> "Загружаем прогноз…"
    }
    Text(message, color = Primary, fontSize = 16.sp)
    if (state.lastError.isNotBlank()) {
        Text(
            if (isEn) "Try again" else "Повторить",
            Modifier.clickable(onClick = onRefresh).padding(vertical = 14.dp),
            color = Primary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun CurrentWeather(
    state: DailyWidgetStateV2,
    iconCode: Int,
    sky: Sky,
    isNight: Boolean,
    isEn: Boolean
) {
    val today = state.days.first()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            state.formatTemp(state.currentTemperature),
            color = Primary,
            fontSize = 52.sp,
            lineHeight = 54.sp,
            fontWeight = FontWeight.SemiBold
        )
        Box(Modifier.padding(horizontal = 10.dp).size(1.5.dp, 40.dp).background(Primary))
        Column {
            Text(state.formatTemp(today.tempMax), color = Primary, fontSize = 15.sp, lineHeight = 20.sp)
            Text(state.formatTemp(today.tempMin), color = Secondary, fontSize = 15.sp, lineHeight = 20.sp)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(ForecastSummary.skyLabel(iconCode, isEn), color = Primary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            val status = when {
                state.lastError.isNotBlank() -> state.lastError
                isEn -> "Updated ${state.updatedAt}"
                else -> "Обновлено ${state.updatedAt}"
            }
            Text(status, color = Secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SkyIcon(sky, isNight, Modifier.size(60.dp))
    }
}

@Composable
private fun HourlyPanel(state: DailyWidgetStateV2, isEn: Boolean, modifier: Modifier) {
    val hours = state.hourlyItems
    val summary = ForecastSummary.precipitationSummary(hours, isEn)
    val total = ForecastSummary.amount(hours.sumOf { it.precipMm }, hours.sumOf { it.snowCm }, isEn)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row {
            Text(summary, Modifier.weight(1f), color = Primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (total.isNotEmpty()) {
                Text(if (isEn) "$total in 24 h" else "$total за 24 ч", color = Rain, fontSize = 14.sp)
            }
        }
        HourlyChart(
            state,
            hours,
            isEn,
            Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "$summary. $total" }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            state.currentHumidity?.let { Metric(if (isEn) "Humidity" else "Влажность", "$it%") }
            state.currentWindSpeed?.let { Metric(if (isEn) "Wind" else "Ветер", state.formatWind(it, isEn)) }
            state.currentPressure?.let { Metric(if (isEn) "Pressure" else "Давление", state.formatPressure(it, isEn)) }
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = Secondary, fontSize = 11.sp, lineHeight = 13.sp)
        Text(value, color = Primary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * One plot for the next 24 hours: temperature line, chance of precipitation as a filled area (0–100%)
 * and hourly amounts as bars.
 */
@Composable
private fun HourlyChart(
    state: DailyWidgetStateV2,
    hours: List<HourForecastItem>,
    isEn: Boolean,
    modifier: Modifier
) {
    val measurer = rememberTextMeasurer()
    val icons = (hours.indices step 3).associateWith { index ->
        val hour = hours[index]
        painterResource(ForecastSummary.sky(hour.iconCode).icon(hour.isNight == true))
    }
    Canvas(modifier) {
        if (hours.isEmpty()) return@Canvas
        val side = 8.dp.toPx()
        val step = (size.width - side * 2) / hours.size
        fun x(index: Int) = side + step * (index + 0.5f)

        fun label(text: String, centerX: Float, top: Float, color: Color, bold: Boolean = false) {
            val layout = measurer.measure(
                text,
                TextStyle(
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                    shadow = LabelShadow
                )
            )
            val left = (centerX - layout.size.width / 2f)
                .coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
            drawText(layout, topLeft = Offset(left, top))
        }

        val textRow = measurer.measure("0", TextStyle(fontSize = 11.sp)).size.height.toFloat()
        val iconSize = 18.dp.toPx()
        val hourTop = size.height - textRow
        val chanceTop = hourTop - textRow
        // As in the widgets, temperature and precipitation share one plot and may cross.
        val plotTop = iconSize + 4.dp.toPx()
        val amountTop = chanceTop - textRow
        val hasPrecipitation = hours.any { ForecastSummary.waterMm(it) > 0.0 }
        val plotBottom = (if (hasPrecipitation) amountTop else chanceTop) - 3.dp.toPx()
        val plotHeight = plotBottom - plotTop

        hours.forEachIndexed { index, hour ->
            if (hour.isNight == true) {
                drawRect(NightShade, Offset(side + step * index, plotTop), Size(step, plotHeight))
            }
        }

        val chance = Path()
        hours.forEachIndexed { index, hour ->
            val chanceY = plotBottom - hour.precipChance.coerceIn(0, 100) / 100f * plotHeight
            if (index == 0) chance.moveTo(side, chanceY)
            chance.lineTo(x(index), chanceY)
            if (index == hours.lastIndex) chance.lineTo(size.width - side, chanceY)
        }
        val chanceArea = Path().apply {
            addPath(chance)
            lineTo(size.width - side, plotBottom)
            lineTo(side, plotBottom)
            close()
        }
        drawPath(
            chanceArea,
            Brush.verticalGradient(listOf(Rain.copy(alpha = 0.32f), Rain.copy(alpha = 0.08f)), plotTop, plotBottom)
        )
        drawPath(chance, Rain, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(Secondary.copy(alpha = 0.4f), Offset(side, plotBottom), Offset(size.width - side, plotBottom), 1.dp.toPx())

        val scale = ForecastSummary.chartScaleMm(hours)
        val barWidth = step * 0.6f
        hours.forEachIndexed { index, hour ->
            val water = ForecastSummary.waterMm(hour)
            if (water > 0.0) {
                val height = (water / scale * plotHeight * MAX_BAR_SHARE).toFloat().coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    if (hour.isSnow) Snow else Rain,
                    Offset(x(index) - barWidth / 2, plotBottom - height),
                    Size(barWidth, height),
                    CornerRadius(2.dp.toPx()),
                    alpha = 0.75f
                )
            }
        }

        val minTemp = hours.minOf { it.temp }
        val tempRange = (hours.maxOf { it.temp } - minTemp).coerceAtLeast(4)
        val lineTop = plotTop + textRow + 5.dp.toPx()
        val lineBottom = plotBottom - 10.dp.toPx()
        fun y(temp: Int) = lineBottom - (temp - minTemp).toFloat() / tempRange * (lineBottom - lineTop)

        val line = Path()
        hours.forEachIndexed { index, hour ->
            if (index == 0) line.moveTo(x(index), y(hour.temp)) else line.lineTo(x(index), y(hour.temp))
        }
        drawPath(line, Sun, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        // The day's extremes always have a label, coloured by temperature like in the widgets.
        val extremes = setOf(hours.indices.maxBy { hours[it].temp }, hours.indices.minBy { hours[it].temp })
        fun temperatureLabel(index: Int, color: Color) {
            val temp = hours[index].temp
            drawCircle(Sun, 3.dp.toPx(), Offset(x(index), y(temp)))
            label(state.formatTemp(temp), x(index), y(temp) - textRow - 4.dp.toPx(), color, bold = true)
        }
        extremes.forEach { temperatureLabel(it, Color(ForecastChartRenderer.temperatureLabelColor(hours[it].temp))) }

        for (index in hours.indices step 3) {
            val hour = hours[index]
            translate((x(index) - iconSize / 2).coerceAtLeast(0f), 0f) {
                with(icons.getValue(index)) { draw(Size(iconSize, iconSize)) }
            }
            if (extremes.none { abs(it - index) < 2 }) temperatureLabel(index, Primary)
            // Amount for the three hours starting here, centred under their bars.
            val part = hours.subList(index, minOf(index + 3, hours.size))
            val amount = ForecastSummary.mainAmount(part.sumOf { it.precipMm }, part.sumOf { it.snowCm }, isEn)
            if (amount.isNotEmpty()) {
                label(amount, (x(index) + x(index + part.lastIndex)) / 2, amountTop, Primary, bold = true)
            }
            label("${hour.precipChance}%", x(index), chanceTop, Rain)
            label(hour.timeLabel, x(index), hourTop, Secondary)
        }
    }
}

@Composable
private fun DaysRow(state: DailyWidgetStateV2, isEn: Boolean) {
    Row(Modifier.fillMaxWidth()) {
        state.days.drop(1).take(4).forEach { day -> DayCell(state, day, isEn, Modifier.weight(1f)) }
    }
}

@Composable
private fun DayCell(state: DailyWidgetStateV2, day: DayForecastItem, isEn: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(day.label, color = Primary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        SkyIcon(ForecastSummary.sky(day.dayIconCode), false, Modifier.padding(vertical = 2.dp).size(26.dp))
        Text(
            "${state.formatTemp(day.tempMax)} ${state.formatTemp(day.tempMin)}",
            color = Primary,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 1
        )
        val amount = ForecastSummary.mainAmount(day.precipMm, day.snowCm, isEn)
        Text(
            amount.ifEmpty { if (day.precipChance >= 0) "${day.precipChance}%" else "–" },
            color = Rain,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun SkyIcon(sky: Sky, isNight: Boolean, modifier: Modifier) {
    Image(painterResource(sky.icon(isNight)), contentDescription = null, modifier = modifier)
}
