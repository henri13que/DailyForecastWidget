package com.example.wuwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.CompactWidgetContent
import com.example.wuwidget.v2.CompactWidgetLayout
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.ForecastViewModeV2
import com.example.wuwidget.v2.ExpandedWidgetContent
import com.example.wuwidget.v2.ExpandedWidgetLayout
import com.example.wuwidget.v2.MainWidgetContent
import com.example.wuwidget.v2.MainWidgetLayout
import com.example.wuwidget.v2.WidgetTheme
import com.example.wuwidget.v2.renderWindRose
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lays out every widget at the sizes a launcher may give it. The pictures are saved to the app's external files,
 * directory "widgets", to look at after a change in design.
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(AndroidJUnit4::class)
class WidgetRenderTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun widgetsFitTheirSizes() {
        val rain = forecast(iconCode = 12, rainMm = 0.6)
        val sun = forecast(iconCode = 32, rainMm = 0.0)
        val fog = forecast(iconCode = 20, rainMm = 0.0)
        val night = rain.copy(sunriseTime = "00:00", sunsetTime = "00:01")
        val stale = rain.copy(updatedAtMillis = System.currentTimeMillis() - 30 * 3_600_000L, alertMessage = "💨 Штормовой ветер до 20,0 м/с, с 18:00")

        compact("compact_small_rain", rain, 130, 56)
        compact("compact_small_stale", stale, 130, 90)
        compact("compact_low_rain", rain, 320, 56)
        compact("compact_rain", rain, 360, 90)
        compact("compact_sun", sun, 360, 90)
        compact("compact_low_stale", stale, 320, 56)
        compact("compact_light", rain.copy(theme = WidgetTheme.LIGHT), 360, 90)
        main("main_rain", rain, 360, 180)
        main("main_tall_sun", sun, 360, 290)
        main("main_stale", stale, 360, 290)
        main("main_low_stale", stale, 260, 130)
        expanded("expanded_smallest", rain, 250, 200)
        expanded("expanded_fog", fog, 360, 290)
        expanded("expanded_night", night, 360, 400)
        expanded("expanded_light", rain.copy(theme = WidgetTheme.LIGHT), 360, 290)
        val calm = forecast(iconCode = 12, rainMm = 0.6, temperature = ::calmTemperature)
        main("line_main_5d", calm, 360, 220)
        main("line_main_24h", calm.copy(viewMode = ForecastViewModeV2.HOURLY), 360, 220)
        compact("line_compact", calm, 360, 90)
        expanded("expanded_empty", DailyWidgetStateV2(lastError = "Нет сети или таймаут Open-Meteo"), 360, 290)
    }

    private fun compact(name: String, state: DailyWidgetStateV2, width: Int, height: Int) {
        val size = DpSize(width.dp, height.dp)
        val chart = CompactWidgetLayout.renderChart(context, state, size)
        render(name, size) { CompactWidgetContent(context, state, chart, size, interactive = false) }
    }

    private fun main(name: String, state: DailyWidgetStateV2, width: Int, height: Int) {
        val size = DpSize(width.dp, height.dp)
        val chart = MainWidgetLayout.renderChart(context, state, size)
        render(name, size) { MainWidgetContent(context, state, chart, size, interactive = false) }
    }

    private fun expanded(name: String, state: DailyWidgetStateV2, width: Int, height: Int) {
        val size = DpSize(width.dp, height.dp)
        val chart = MainWidgetLayout.renderChart(context, state, ExpandedWidgetLayout.forecastSize(size))
        render(name, size) {
            ExpandedWidgetContent(context, state, chart, renderWindRose(context, state), size, interactive = false)
        }
    }

    private fun render(name: String, size: DpSize, content: @Composable () -> Unit) {
        val remoteViews = runBlocking { GlanceRemoteViews().compose(context, size, content = content) }.remoteViews
        val density = context.resources.displayMetrics.density
        val width = (size.width.value * density).roundToInt()
        val height = (size.height.value * density).roundToInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val parent = FrameLayout(context)
            val view = remoteViews.apply(context, parent)
            parent.addView(view, FrameLayout.LayoutParams(width, height))
            parent.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            parent.layout(0, 0, width, height)
            parent.draw(Canvas(bitmap))
            assertTrue(name, view.visibility == View.VISIBLE)
        }
        val folder = File(context.getExternalFilesDir(null), "widgets").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("$name is blank", bitmap.getPixel(width / 2, height / 2) != 0)
    }
}

/** [temperature] takes the hour counted from the first midnight. */
internal fun forecast(
    iconCode: Int,
    rainMm: Double,
    temperature: (Int) -> Double = { hour -> 4 + 6 * sin((hour - 9) / 24.0 * 2 * Math.PI) + hour / 24 }
): DailyWidgetStateV2 {
    fun rain(hour: Int) = if (hour % 24 in 9..15) rainMm * (1 + hour % 3) else 0.0
    val days = listOf("СЕЙЧАС", "Пт", "Сб", "Вс", "Пн").mapIndexed { i, label ->
        DayForecastItem(
            label, 10 + i, -2 + i, 18, 220, if (rainMm > 0) 85 - i * 15 else 5, "", false, iconCode, iconCode, 60,
            precipMm = if (i < 3) rainMm * 14 / (i + 1) else 0.0
        )
    }
    return DailyWidgetStateV2(
        cities = listOf(CityItem("Санкт-Петербург", "59.93,30.31", "UTC"), CityItem("Казань", "55.79,49.12", "UTC")),
        locationName = "Санкт-Петербург",
        updatedAt = "12:40",
        updatedAtMillis = System.currentTimeMillis(),
        currentTemperature = 9,
        currentApparentTemperature = 6,
        currentPressure = 1008.0,
        currentHumidity = 84,
        currentIconCode = iconCode,
        currentWindSpeed = 18,
        currentWindDirDeg = 220,
        sunriseTime = "00:00",
        sunsetTime = "23:59",
        europeanAqi = 35,
        pm25 = 8.4,
        pm10 = 14.1,
        no2 = 22.0,
        o3 = 41.0,
        pollenBirch = 12.0,
        days = days,
        hourlyItems = List(24) { i ->
            val hour = (13 + i) % 24
            HourForecastItem(
                "%02d:00".format(hour), temperature(13 + i).roundToInt(), 18, 200 + i, if (rain(hour) > 0) 80 else 15, "", false,
                iconCode, 60, precipMm = rain(hour), isNight = hour !in 8..18,
                    exactTemp = temperature(13 + i)
            )
        },
        chartPoints = List(5 * 24) { i ->
            val hour = i % 24
            ForecastChartPoint(
                i / 24, hour, "", temperature(i).roundToInt(), if (rain(hour) > 0) 80 else 15, hour !in 8..18,
                precipMm = if (i < 72) rain(hour) / (i / 24 + 1) else 0.0,
                    exactTemperature = temperature(i)
            )
        }
    )
}

/** Overcast days whose temperature hardly changes, with the small irregularities of a real forecast. */
internal fun calmTemperature(hour: Int): Double =
    2.0 + 1.3 * sin((hour - 9) / 24.0 * 2 * Math.PI) + 0.5 * sin(hour / 31.0) + 0.25 * sin(hour * 1.9) + 0.15 * sin(hour * 2.7)
