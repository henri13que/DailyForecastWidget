package com.example.wuwidget

import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.LiveStatusContent
import com.example.wuwidget.v2.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveStatusContentTest {
    private val now = 1_798_110_000_000L / 3_600_000L * 3_600_000L

    /** 24 hours from 13:00. */
    private fun state(
        rain: Map<Int, Double> = emptyMap(), snow: Map<Int, Double> = emptyMap(), chance: Int = 80, dryChance: Int = 10,
        icon: Int = 12, temperature: (Int) -> Int = { 14 }
    ) = DailyWidgetStateV2(
        locationName = "Подгорица", locationTimezone = "UTC", updatedAt = "13:00", updatedAtMillis = now,
        currentTemperature = temperature(0),
        days = listOf(DayForecastItem("", 17, 8, 18, 220, 10, "", false, 30, 30, 60)),
        hourlyItems = List(24) { i ->
            val hour = (13 + i) % 24
            val isWet = hour in rain || hour in snow
            HourForecastItem(
                "%02d:00".format(hour), temperature(i), 18, 220, if (isWet) chance else dryChance, "", false,
                if (isWet) icon else 30, 60, precipMm = rain[hour] ?: 0.0, snowCm = snow[hour] ?: 0.0
            )
        }
    )

    private fun text(state: DailyWidgetStateV2, atMillis: Long = now) = LiveStatusContent(state, atMillis).forecast

    @Test
    fun calmWeatherIsOneSentence() {
        val content = LiveStatusContent(state(), now)
        assertEquals("14° Подгорица", content.title)
        assertEquals(listOf("До 19:00 без осадков и резкой смены температуры"), content.forecast)
        assertNull(content.staleLabel)
        assertEquals("До 19:00 скорее без осадков, их вероятность 45%", text(state(dryChance = 45)).single())
    }

    @Test
    fun rainHasTimeStrengthAndAmount() {
        assertEquals("Дождь с 16:00 до 18:00, около 2 мм", text(state(mapOf(16 to 1.2, 17 to 1.0))).single())
        assertEquals("Сильный дождь до 15:00, около 11 мм", text(state(mapOf(13 to 5.0, 14 to 6.0))).single())
        assertEquals("Небольшой дождь с 14:00 до 15:00, меньше 1 мм, снова с 17:00", text(state(mapOf(14 to 0.3, 17 to 0.2))).single())
        assertEquals("Возможен дождь с 16:00 до 17:00, около 1 мм", text(state(mapOf(16 to 1.0), chance = 40)).single())
        assertEquals("Возможна гроза с 16:00 до 17:00, около 5 мм", text(state(mapOf(16 to 5.0), chance = 40, icon = 4)).single())
        assertEquals("Дождь все сутки, около 24 мм", text(state((0..23).associateWith { 1.0 })).single())
    }

    @Test
    fun snowIsInCentimetres() {
        assertEquals("Снег с 14:00 до 16:00, около 3 см", text(state(snow = mapOf(14 to 1.0, 15 to 2.0))).single())
        assertEquals("Дождь со снегом до 14:00, около 2 мм", text(state(mapOf(13 to 1.0), mapOf(13 to 0.7))).single())
    }

    @Test
    fun rainAfterTheWindowIsNotMentioned() {
        assertEquals("До 19:00 без осадков и резкой смены температуры", text(state(mapOf(19 to 3.0))).single())
    }

    @Test
    fun onlyNoticeableTemperatureChangeIsReported() {
        assertEquals(1, text(state { 14 - it.coerceAtMost(3) }).size)
        assertEquals(listOf("К 17:00 похолодает на 4°, до 10°", "До 19:00 без осадков"), text(state { 14 - it.coerceAtMost(4) }))
        assertEquals("К 18:00 потеплеет на 5°, до 3°", text(state { it - 2 }).first())
        assertEquals("К 18:00 похолодает на 9°, до 48°F", text(state { 14 - it }.copy(tempUnit = TempUnit.FAHRENHEIT)).first())
        assertEquals(
            listOf("Дождь до 14:00, около 2 мм", "К 18:00 похолодает на 5°, до 9°"), text(state(mapOf(13 to 2.0)) { 14 - it })
        )
        assertEquals(
            listOf("Rain until 14:00, about 2 mm", "Colder by 5° by 18:00, 9°"),
            text(state(mapOf(13 to 2.0)) { 14 - it }.copy(appLanguage = "en"))
        )
    }

    @Test
    fun hoursThatAreOverAreDropped() {
        val rain = state(mapOf(18 to 1.0, 19 to 1.0, 20 to 1.0))
        assertEquals("Дождь до 21:00, около 2 мм", text(rain, now + 6 * 3_600_000L).single())
        val old = LiveStatusContent(rain, now + 40 * 3_600_000L)
        assertNotNull(old.staleLabel)
        assertEquals(listOf("Нет прогноза на ближайшие часы"), old.forecast)
    }

    @Test
    fun onlyDangerousWeatherIsShownAsAlert() {
        val aurora = state().copy(alertMessage = "Сияние")
        assertEquals("", LiveStatusContent(aurora, now).alert)
        assertEquals("Сияние", LiveStatusContent(aurora.copy(isAlertSevere = true), now).alert)
    }
}
