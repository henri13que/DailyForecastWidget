package com.example.wuwidget.cover

import android.graphics.PointF
import android.os.Build
import android.view.Display
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.wuwidget.OPEN_METEO_URL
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
import com.example.wuwidget.widget.ForecastChartRenderer.appendMonotoneCubicSegments
import com.example.wuwidget.widget.OverlayChartRenderer
import com.example.wuwidget.widget.OverlayPoint
import kotlin.math.roundToInt

private val Primary = Color.White
private val Secondary = Color(0xFFDCEBFA)
private val Sun = Color(0xFFFFB057)
private val Rain = Color(0xFF7FE3FF)
private val Snow = Color.White
private val NightShade = Color(0x24000A24)
private val LabelShadow = Shadow(Color(0xCC001433), blurRadius = 6f)
private val Panel = Color(0x33001433)
private val SelectedText = Color(0xFF1B51A3)
private val ChartText = TextStyle(fontSize = 11.sp, shadow = LabelShadow)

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

/** Motorola's round button floats over the bottom left corner in full screen, from y 1144 of 1272 px. */
private const val RAZR_BUTTON_HEIGHT_SHARE = 132f / 1272f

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
    val waterNow = state?.hourlyItems?.firstOrNull()?.let { ForecastSummary.waterMm(it.precipMm, it.snowCm) } ?: 0.0
    Box(Modifier.fillMaxSize()) {
        WeatherBackground(background, if (state == null) WeatherEffects() else WeatherEffects.of(sky, isNight, waterNow))
        if (state == null) return@Box
        val isEn = state.appLanguage == "en"
        val hasForecast = state.days.isNotEmpty()
        var showHours by rememberSaveable { mutableStateOf(false) }
        // The five day chart already has every day's values, so it needs no separate row of days.
        val showDaysRow = showHours || state.chartPoints.isEmpty()
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = strip?.height ?: 0.dp)))
        ) {
            // Nothing scrolls: the chart takes the space that is left, and on small displays everything shrinks.
            val fontScale = LocalDensity.current.fontScale
            val fixedHeight = 137.dp + (if (showDaysRow && strip == null) 185.dp else 115.dp) * fontScale +
                (if (showDaysRow) 0.dp else 32.dp * fontScale)
            Scaled(coverScale(maxWidth, maxHeight, fixedHeight + CHART_HEIGHT)) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Header(state, isEn, onSelectCity, onRefresh, onOpenSettings)
                    if (hasForecast) {
                        CurrentWeather(state, iconCode, sky, isNight, isEn)
                        ForecastPanel(
                            state, isEn, showHours = showDaysRow, onShowHours = { showHours = it },
                            showMetrics = showDaysRow || strip == null,
                            Modifier.weight(1f, fill = false).heightIn(max = MAX_PANEL_HEIGHT)
                        )
                        if (showDaysRow && strip == null) DaysRow(state, isEn)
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
                    .windowInsetsPadding(
                        WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                            .union(WindowInsets(bottom = strip.coveredHeight))
                    ),
                contentAlignment = Alignment.Center
            ) {
                Scaled(minOf(maxWidth / DAYS_WIDTH, maxHeight / DAYS_HEIGHT).coerceIn(MIN_SCALE, MAX_SCALE)) {
                    if (showDaysRow) DaysRow(state, isEn) else Metrics(state, isEn, Modifier.padding(horizontal = 14.dp))
                }
            }
        }
    }
}

/** Free part of the bottom of the display, beside the cameras, when the app runs full screen on an outer display. */
private data class CameraStrip(
    val width: Dp,
    val height: Dp,
    val atEnd: Boolean,
    /** Part of [height] at the bottom that a system button covers. */
    val coveredHeight: Dp = 0.dp
)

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
                CameraStrip(
                    (window.width * RAZR_FREE_WIDTH_SHARE).toDp(), height.toDp(), atEnd = false,
                    coveredHeight = (window.height * RAZR_BUTTON_HEIGHT_SHARE).toDp()
                )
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
                state.isStale() -> state.updateLabel().replaceFirstChar { it.uppercase() }
                isEn -> "Updated ${state.updatedAt}"
                else -> "Обновлено ${state.updatedAt}"
            }
            Text(
                status, color = Secondary, fontSize = 12.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            // The licence of the data asks for this link beside the forecast.
            val uriHandler = LocalUriHandler.current
            Text(
                if (isEn) "Data: Open-Meteo.com" else "Данные: Open-Meteo.com",
                Modifier.clickable(role = Role.Button) { runCatching { uriHandler.openUri(OPEN_METEO_URL) } },
                color = Secondary, fontSize = 12.sp, lineHeight = 15.sp,
                textDecoration = TextDecoration.Underline, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        SkyIcon(sky, isNight, Modifier.size(60.dp))
    }
}

@Composable
private fun ForecastPanel(
    state: DailyWidgetStateV2,
    isEn: Boolean,
    showHours: Boolean,
    onShowHours: (Boolean) -> Unit,
    showMetrics: Boolean,
    modifier: Modifier
) {
    val hours = state.hourlyItems
    val summary = ForecastSummary.precipitationSummary(hours, isEn)
    val total = ForecastSummary.amount(hours.sumOf { it.precipMm }, hours.sumOf { it.snowCm }, isEn)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(summary, Modifier.weight(1f), color = Primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (showHours && total.isNotEmpty()) {
                Text(
                    if (isEn) "$total in 24 h" else "$total за 24 ч",
                    Modifier.padding(horizontal = 8.dp), color = Rain, fontSize = 14.sp
                )
            }
            if (state.chartPoints.isNotEmpty()) PeriodSwitch(isEn, showHours, onShowHours)
        }
        val chartModifier = Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "$summary. $total" }
        if (showHours) HourlyChart(state, hours, isEn, chartModifier) else DailyChart(state, isEn, chartModifier)
        if (showMetrics) Metrics(state, isEn)
    }
}

@Composable
private fun PeriodSwitch(isEn: Boolean, showHours: Boolean, onShowHours: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Panel)) {
        listOf(false to if (isEn) "5 d" else "5 дн", true to if (isEn) "24 h" else "24 ч").forEach { (hours, label) ->
            val selected = hours == showHours
            Text(
                label,
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) Primary else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { onShowHours(hours) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = if (selected) SelectedText else Primary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun Metrics(state: DailyWidgetStateV2, isEn: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        state.currentHumidity?.let { Metric(if (isEn) "Humidity" else "Влажность", "$it%") }
        state.currentWindSpeed?.let { Metric(if (isEn) "Wind" else "Ветер", state.formatWind(it, isEn)) }
        state.currentPressure?.let { Metric(if (isEn) "Pressure" else "Давление", state.formatPressure(it, isEn)) }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = Secondary, fontSize = 11.sp, lineHeight = 13.sp)
        Text(value, color = Primary, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** Every day is a column: its values above and below its part of one plot. */
@Composable
private fun DailyChart(state: DailyWidgetStateV2, isEn: Boolean, modifier: Modifier) {
    val points = remember(state.days, state.chartPoints) {
        OverlayChartRenderer.dailyPoints(state.days, state.chartPoints)
    }
    val measurer = rememberTextMeasurer()
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            state.days.forEachIndexed { index, day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val label = if (index == 0) (if (isEn) "Today" else "Сегодня") else day.label
                    DayText(label, Primary, FontWeight.Medium)
                    SkyIcon(ForecastSummary.sky(day.dayIconCode), false, Modifier.padding(vertical = 1.dp).size(24.dp))
                    DayText("${state.formatTemp(day.tempMax)} ${state.formatTemp(day.tempMin)}", Primary)
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp)) {
            drawPlot(points, state.days.size, state, measurer, 0f, 0f, size.height)
        }
        Row(Modifier.fillMaxWidth()) {
            state.days.forEach { day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    DayText(ForecastSummary.mainAmount(day.precipMm, day.snowCm, isEn).ifEmpty { "–" }, Primary, FontWeight.SemiBold)
                    DayText(if (day.precipChance >= 0) "${day.precipChance}%" else "", Rain)
                }
            }
        }
    }
}

@Composable
private fun DayText(text: String, color: Color, weight: FontWeight = FontWeight.Normal) {
    Text(text, color = color, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = weight, maxLines = 1)
}

/** The next 24 hours, with values for every three hours above and below the plot. */
@Composable
private fun HourlyChart(state: DailyWidgetStateV2, hours: List<HourForecastItem>, isEn: Boolean, modifier: Modifier) {
    val points = remember(hours) { OverlayChartRenderer.hourlyPoints(hours) }
    val measurer = rememberTextMeasurer()
    val icons = (hours.indices step 3).associateWith { index ->
        val hour = hours[index]
        painterResource(ForecastSummary.sky(hour.iconCode).icon(hour.isNight == true))
    }
    Canvas(modifier) {
        if (hours.isEmpty()) return@Canvas
        val side = 8.dp.toPx()
        fun x(index: Int) = side + points[index].x * (size.width - side * 2)
        val textRow = measurer.measure("0", ChartText).size.height.toFloat()
        val iconSize = 18.dp.toPx()
        val hourTop = size.height - textRow
        val chanceTop = hourTop - textRow
        val amountTop = chanceTop - textRow
        val hasPrecipitation = points.any { it.waterMm > 0.0 }
        val plotBottom = (if (hasPrecipitation) amountTop else chanceTop) - 3.dp.toPx()
        drawPlot(points, 0, state, measurer, side, iconSize + 4.dp.toPx(), plotBottom)

        for (index in hours.indices step 3) {
            val hour = hours[index]
            translate((x(index) - iconSize / 2).coerceAtLeast(0f), 0f) {
                with(icons.getValue(index)) { draw(Size(iconSize, iconSize)) }
            }
            // Amount for the three hours starting here, centred under their bars.
            val part = hours.subList(index, minOf(index + 3, hours.size))
            val amount = ForecastSummary.mainAmount(part.sumOf { it.precipMm }, part.sumOf { it.snowCm }, isEn)
            if (amount.isNotEmpty()) {
                drawLabel(measurer, amount, (x(index) + x(index + part.lastIndex)) / 2, amountTop, Primary, bold = true)
            }
            drawLabel(measurer, "${hour.precipChance}%", x(index), chanceTop, Rain)
            drawLabel(measurer, hour.timeLabel, x(index), hourTop, Secondary)
        }
    }
}

private fun DrawScope.drawLabel(
    measurer: TextMeasurer, text: String, centerX: Float, top: Float, color: Color, bold: Boolean = false
) {
    val weight = if (bold) FontWeight.SemiBold else FontWeight.Normal
    val layout = measurer.measure(text, ChartText.copy(color = color, fontWeight = weight))
    val left = (centerX - layout.size.width / 2f).coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
    drawText(layout, topLeft = Offset(left, top))
}

/**
 * Temperature line, chance of precipitation as a pale dashed line (0–100%) and hourly amounts as bars in one plot, as
 * in the widgets. [days] is the number of day columns, or 0 for the hourly chart, which also labels every third hour.
 */
private fun DrawScope.drawPlot(
    points: List<OverlayPoint>, days: Int, state: DailyWidgetStateV2, measurer: TextMeasurer,
    side: Float, top: Float, bottom: Float
) {
    val height = bottom - top
    if (points.isEmpty() || height <= 0f) return
    val width = size.width - side * 2
    val step = width / points.size
    val xs = points.map { side + it.x * width }

    points.forEachIndexed { index, point ->
        if (point.isNight) drawRect(NightShade, Offset(xs[index] - step / 2, top), Size(step, height))
    }
    for (day in 1 until days) {
        val x = side + width * day / days
        drawLine(Secondary.copy(alpha = 0.25f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
    }

    fun chanceY(point: OverlayPoint) = bottom - point.precipChance.coerceIn(0, 100) / 100f * height
    val chance = Path().apply {
        moveTo(side, chanceY(points.first()))
        asAndroidPath().appendMonotoneCubicSegments(
            listOf(PointF(side, chanceY(points.first()))) + points.mapIndexed { index, point -> PointF(xs[index], chanceY(point)) }
        )
        lineTo(side + width, chanceY(points.last()))
    }
    val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
    drawPath(chance, Rain.copy(alpha = 0.6f), style = Stroke(1.dp.toPx(), join = StrokeJoin.Round, pathEffect = dash))
    drawLine(Secondary.copy(alpha = 0.4f), Offset(side, bottom), Offset(side + width, bottom), 1.dp.toPx())

    val bars = ForecastSummary.barShares(points.map { it.waterMm }) { points[it].group(days) }
    val barWidth = step * 0.6f
    points.forEachIndexed { index, point ->
        if (point.waterMm <= 0.0) return@forEachIndexed
        val barHeight = (bars[index] * height * OverlayChartRenderer.MAX_BAR_SHARE).coerceAtLeast(2.dp.toPx())
        drawRoundRect(
            if (point.isSnow) Snow else Rain,
            Offset(xs[index] - barWidth / 2, bottom - barHeight),
            Size(barWidth, barHeight),
            CornerRadius(minOf(2.dp.toPx(), barWidth / 2)),
            alpha = 0.95f
        )
    }

    val textHeight = measurer.measure("0", ChartText).size.height.toFloat()
    val labelRoom = textHeight + 5.dp.toPx()
    val temperatures = points.map { it.temperature }
    val ys = ForecastSummary.temperatureShares(points.map { it.lineTemperature })
        .map { bottom - labelRoom - it * (height - labelRoom * 2).coerceAtLeast(0f) }
    val line = Path()
    line.asAndroidPath().apply {
        moveTo(xs.first(), ys.first())
        appendMonotoneCubicSegments(xs.zip(ys) { x, y -> PointF(x, y) })
    }
    drawPath(line, Sun, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

    // Extremes are coloured by temperature like in the widgets; the most extreme ones win when labels would overlap.
    val drawn = mutableListOf<Rect>()
    fun temperatureLabel(index: Int, above: Boolean, color: Color) {
        val text = state.formatTemp(temperatures[index].roundToInt())
        val half = measurer.measure(text, ChartText.copy(fontWeight = FontWeight.SemiBold)).size.width / 2f
        val labelTop = if (above) ys[index] - textHeight - 4.dp.toPx() else ys[index] + 4.dp.toPx()
        val x = xs[index].coerceIn(half, (size.width - half).coerceAtLeast(half))
        val bounds = Rect(x - half, labelTop, x + half, labelTop + textHeight)
        if (drawn.any { it.overlaps(bounds) }) return
        drawn += bounds
        drawCircle(Sun, 3.dp.toPx(), Offset(xs[index], ys[index]))
        drawLabel(measurer, text, x, labelTop, color, bold = true)
    }
    ForecastSummary.extremes(temperatures) { points[it].group(days) }
        .sortedBy { (index, isHigh) -> if (isHigh) -temperatures[index] else temperatures[index] }
        .sortedByDescending { it.second }
        .forEach { (index, isHigh) ->
            temperatureLabel(index, isHigh, Color(ForecastChartRenderer.temperatureLabelColor(temperatures[index].roundToInt())))
        }
    if (days == 0) {
        for (index in points.indices step 3) temperatureLabel(index, above = true, Primary)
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
