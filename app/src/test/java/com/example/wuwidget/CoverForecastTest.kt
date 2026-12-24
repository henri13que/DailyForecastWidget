package com.example.wuwidget

import com.example.wuwidget.cover.CoverForecast
import com.example.wuwidget.data.HourForecastItem
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverForecastTest {
    private fun hour(time: String, rain: Double = 0.0, snow: Double = 0.0, chance: Int = 0) = HourForecastItem(
        timeLabel = time, temp = 5, windSpeed = 0, windDirDeg = 0, precipChance = chance, precipAmountText = "",
        isSnow = snow > 0.05, iconCode = 26, cloudCover = 0, precipMm = rain, snowCm = snow
    )

    @Test
    fun summaryNamesStartOfRain() {
        val hours = listOf(hour("08:00"), hour("09:00", rain = 0.4), hour("10:00"))
        assertEquals("Дождь с 09:00", CoverForecast.precipitationSummary(hours, isEn = false))
    }

    @Test
    fun summaryNamesEndWhenAlreadyWet() {
        val hours = listOf(hour("23:00", snow = 0.5), hour("00:00", snow = 0.2), hour("01:00"))
        assertEquals("Snow until 01:00", CoverForecast.precipitationSummary(hours, isEn = true))
    }

    @Test
    fun summaryHandlesDryWetAndEmptyForecasts() {
        assertEquals("Без осадков, вероятность до 15%", CoverForecast.precipitationSummary(listOf(hour("08:00", chance = 15)), false))
        assertEquals("Дождь все сутки", CoverForecast.precipitationSummary(listOf(hour("08:00", rain = 1.0)), false))
        assertEquals("", CoverForecast.precipitationSummary(emptyList(), false))
    }

    @Test
    fun amountUsesAppLanguageAndSkipsTraces() {
        assertEquals("4,2 мм", CoverForecast.amount(4.2, 0.0, isEn = false))
        assertEquals("1.0 mm + 3.5 cm", CoverForecast.amount(1.0, 3.5, isEn = true))
        assertEquals("", CoverForecast.amount(0.04, 0.0, isEn = false))
    }

    @Test
    fun chartScaleHasFloorAndConvertsSnowToWater() {
        assertEquals(2.0, CoverForecast.chartScaleMm(listOf(hour("08:00", rain = 0.3))), 0.001)
        assertEquals(10.0, CoverForecast.chartScaleMm(listOf(hour("08:00", snow = 7.0))), 0.001)
    }
}
