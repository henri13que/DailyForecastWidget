package com.example.wuwidget.cover

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.wuwidget.R
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.WeatherTimeUtils
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.DailyWidgetStateV2

private val Primary = Color.White
private val Secondary = Color(0xFFDCEBFA)
private val Sun = Color(0xFFFFB057)
private val Moon = Color(0xFFF3E7C4)
private val Cloud = Color(0xFFC3D6E8)
private val Rain = Color(0xFF7FE3FF)
private val Snow = Color.White
private val NightShade = Color(0x24000A24)
private val LabelShadow = Shadow(Color(0xCC001433), blurRadius = 6f)
private val Panel = Color(0x33001433)

/** Tallest bar as a share of the plot, so amounts stay below most of the temperature line. */
private const val MAX_BAR_SHARE = 0.5f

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
    val sky = CoverForecast.sky(iconCode)
    val background = when {
        isNight -> listOf(Color(0xFF0B1533), Color(0xFF24407A))
        sky == Sky.CLEAR || sky == Sky.PARTLY_CLOUDY -> listOf(Color(0xFF1B51A3), Color(0xFF2277BD))
        else -> listOf(Color(0xFF33475F), Color(0xFF4D6A86))
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(background))
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        if (state == null) return@BoxWithConstraints
        val isEn = state.appLanguage == "en"
        // Everything except the chart needs about 308 dp; smaller displays scroll.
        val chartHeight = (maxHeight - 308.dp).coerceIn(140.dp, 280.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Header(state, isEn, onSelectCity, onRefresh, onOpenSettings)
            if (state.days.isEmpty()) {
                EmptyForecast(state, isEn, onRefresh)
            } else {
                CurrentWeather(state, iconCode, sky, isNight, isEn)
                HourlyPanel(state, isEn, chartHeight)
                DaysRow(state, isEn)
            }
        }
    }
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
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(CoverForecast.skyLabel(iconCode, isEn), color = Primary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(
                "↑${state.formatTemp(today.tempMax)}  ↓${state.formatTemp(today.tempMin)}",
                color = Secondary,
                fontSize = 14.sp
            )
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
private fun HourlyPanel(state: DailyWidgetStateV2, isEn: Boolean, chartHeight: Dp) {
    val hours = state.hourlyItems
    val summary = CoverForecast.precipitationSummary(hours, isEn)
    val total = CoverForecast.amount(hours.sumOf { it.precipMm }, hours.sumOf { it.snowCm }, isEn)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(10.dp),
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
            Modifier.fillMaxWidth().height(chartHeight).semantics { contentDescription = "$summary. $total" }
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
        val plotBottom = chanceTop - 3.dp.toPx()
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

        val scale = CoverForecast.chartScaleMm(hours)
        val barWidth = step * 0.6f
        hours.forEachIndexed { index, hour ->
            val water = CoverForecast.waterMm(hour)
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

        for (index in hours.indices step 3) {
            val hour = hours[index]
            drawSky(
                CoverForecast.sky(hour.iconCode),
                hour.isNight == true,
                Offset(x(index) - iconSize / 2, 0f).let { it.copy(x = it.x.coerceAtLeast(0f)) },
                iconSize
            )
            drawCircle(Sun, 3.dp.toPx(), Offset(x(index), y(hour.temp)))
            label(state.formatTemp(hour.temp), x(index), y(hour.temp) - textRow - 4.dp.toPx(), Primary, bold = true)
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
        SkyIcon(CoverForecast.sky(day.dayIconCode), false, Modifier.padding(vertical = 2.dp).size(26.dp))
        Text(
            "${state.formatTemp(day.tempMax)} ${state.formatTemp(day.tempMin)}",
            color = Primary,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            maxLines = 1
        )
        val amount = CoverForecast.amount(day.precipMm, day.snowCm, isEn)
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
    Canvas(modifier) { drawSky(sky, isNight, Offset.Zero, size.minDimension) }
}

private fun DrawScope.drawSky(sky: Sky, isNight: Boolean, origin: Offset, side: Float) {
    fun at(x: Float, y: Float) = origin + Offset(x * side, y * side)

    fun luminary(cx: Float, cy: Float, radius: Float) {
        if (!isNight) {
            drawCircle(Sun, radius * side, at(cx, cy))
            return
        }
        val full = Path().apply { addOval(Rect(at(cx, cy), radius * side)) }
        val shade = Path().apply {
            addOval(Rect(at(cx + radius * 0.55f, cy - radius * 0.3f), radius * side * 0.9f))
        }
        drawPath(Path.combine(PathOperation.Difference, full, shade), Moon)
    }

    fun cloud(top: Float) {
        drawCircle(Cloud, 0.2f * side, at(0.27f, top + 0.3f))
        drawCircle(Cloud, 0.25f * side, at(0.5f, top + 0.25f))
        drawCircle(Cloud, 0.18f * side, at(0.76f, top + 0.32f))
        drawRoundRect(Cloud, at(0.07f, top + 0.28f), Size(0.87f * side, 0.22f * side), CornerRadius(0.11f * side))
    }

    val stroke = 0.07f * side
    when (sky) {
        Sky.CLEAR -> luminary(0.5f, 0.5f, 0.38f)
        Sky.PARTLY_CLOUDY -> {
            luminary(0.66f, 0.34f, 0.28f)
            cloud(0.38f)
        }
        Sky.CLOUDY -> cloud(0.22f)
        Sky.RAIN -> {
            cloud(0.05f)
            for (x in listOf(0.28f, 0.52f, 0.76f)) {
                drawLine(Rain, at(x, 0.66f), at(x - 0.08f, 0.9f), stroke, StrokeCap.Round)
            }
        }
        Sky.SNOW -> {
            cloud(0.05f)
            for (x in listOf(0.24f, 0.5f, 0.76f)) drawCircle(Snow, 0.06f * side, at(x, if (x == 0.5f) 0.9f else 0.74f))
        }
        Sky.THUNDER -> {
            cloud(0.05f)
            val bolt = Path().apply {
                moveTo(at(0.55f, 0.55f).x, at(0.55f, 0.55f).y)
                listOf(0.36f to 0.8f, 0.5f to 0.8f, 0.44f to 0.99f, 0.66f to 0.7f, 0.52f to 0.7f)
                    .forEach { (x, y) -> lineTo(at(x, y).x, at(x, y).y) }
                close()
            }
            drawPath(bolt, Sun)
        }
        Sky.FOG, Sky.WIND -> listOf(0.3f to 0.8f, 0.5f to 0.92f, 0.7f to 0.7f).forEach { (y, end) ->
            drawLine(Cloud, at(0.12f, y), at(end, y), stroke * 1.3f, StrokeCap.Round)
        }
    }
}
