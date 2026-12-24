package com.example.wuwidget

import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.ForecastViewModeV2
import com.example.wuwidget.v2.MainWidgetLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class ForecastSummaryTest {
    private fun hour(time: String, rain: Double = 0.0, snow: Double = 0.0, chance: Int = 0) = HourForecastItem(
        timeLabel = time, temp = 5, windSpeed = 0, windDirDeg = 0, precipChance = chance, precipAmountText = "",
        isSnow = snow > 0.05, iconCode = 26, cloudCover = 0, precipMm = rain, snowCm = snow
    )

    @Test
    fun summaryNamesStartOfRain() {
        val hours = listOf(hour("08:00"), hour("09:00", rain = 0.4), hour("10:00"))
        assertEquals("Дождь с 09:00", ForecastSummary.precipitationSummary(hours, isEn = false))
    }

    @Test
    fun summaryNamesEndWhenAlreadyWet() {
        val hours = listOf(hour("23:00", snow = 0.5), hour("00:00", snow = 0.2), hour("01:00"))
        assertEquals("Snow until 01:00", ForecastSummary.precipitationSummary(hours, isEn = true))
    }

    @Test
    fun summaryHandlesDryWetAndEmptyForecasts() {
        assertEquals("Без осадков, вероятность до 15%", ForecastSummary.precipitationSummary(listOf(hour("08:00", chance = 15)), false))
        assertEquals("Дождь все сутки", ForecastSummary.precipitationSummary(listOf(hour("08:00", rain = 1.0)), false))
        assertEquals("", ForecastSummary.precipitationSummary(emptyList(), false))
        assertEquals("Без осадков", ForecastSummary.precipitationSummary(listOf(hour("08:00")), false))
    }

    @Test
    fun amountUsesAppLanguageAndSkipsTraces() {
        assertEquals("4,2 мм", ForecastSummary.amount(4.2, 0.0, isEn = false))
        assertEquals("1.0 mm + 3.5 cm", ForecastSummary.amount(1.0, 3.5, isEn = true))
        assertEquals("", ForecastSummary.amount(0.04, 0.0, isEn = false))
    }

    @Test
    fun chartScaleHasFloorAndConvertsSnowToWater() {
        assertEquals(2.0, ForecastSummary.chartScaleMm(listOf(hour("08:00", rain = 0.3))), 0.001)
        assertEquals(10.0, ForecastSummary.chartScaleMm(listOf(hour("08:00", snow = 7.0))), 0.001)
    }

    @Test
    fun mainAmountKeepsTheLargerPart() {
        assertEquals("4.2 cm", ForecastSummary.mainAmount(0.5, 4.2, isEn = true))
        assertEquals("5.0 mm", ForecastSummary.mainAmount(5.0, 0.7, isEn = true))
        assertEquals("12 mm", ForecastSummary.mainAmount(12.2, 0.0, isEn = true))
    }

    @Test
    fun widgetAmountsSumTheHoursOfEachColumn() {
        val hours = List(24) { hour("%02d:00".format(it), rain = if (it in 4..7) 1.0 else 0.0) }
        val state = DailyWidgetStateV2(hourlyItems = hours, viewMode = ForecastViewModeV2.HOURLY)
        assertEquals(listOf("", "💧💧4,0 мм", "", "", "", ""), MainWidgetLayout.amounts(state, withMarkers = true))
    }

    @Test
    fun markerGrowsWithAmount() {
        assertEquals("💧", ForecastSummary.marker(1.0, 0.0, isThunder = false))
        assertEquals("💧💧💧⚡", ForecastSummary.marker(12.0, 0.0, isThunder = true))
        assertEquals("❄❄", ForecastSummary.marker(0.5, 4.2, isThunder = false))
    }

    @Test
    fun extremesAreFoundForEachDay() {
        val temperatures = listOf(4, 9, 14, 7, 3, 12, 6, 8)
        assertEquals(listOf(2 to true, 4 to false), ForecastSummary.extremes(temperatures))
        assertEquals(
            listOf(2 to true, 0 to false, 5 to true, 4 to false),
            ForecastSummary.extremes(temperatures) { it / 4 }
        )
        assertEquals(listOf(0 to true), ForecastSummary.extremes(listOf(5, 5, 5)))
        assertEquals(emptyList<Pair<Int, Boolean>>(), ForecastSummary.extremes(emptyList()))
    }

    @Test
    fun widgetColumnsSitOverTheMatchingHours() {
        assertEquals(listOf(2, 6, 10, 14, 18, 22), MainWidgetLayout.columnIndices(24))
        assertEquals(listOf(0, 1, 2), MainWidgetLayout.columnIndices(3))
        assertEquals(emptyList<Int>(), MainWidgetLayout.columnIndices(0))
    }
}
