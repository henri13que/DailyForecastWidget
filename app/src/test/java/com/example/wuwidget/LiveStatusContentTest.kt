package com.example.wuwidget

import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.LiveStatusContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStatusContentTest {
    private val now = 1_798_110_000_000L / 3_600_000L * 3_600_000L

    private fun hours(rain: (Int) -> Double) = List(24) { i ->
        val hour = (13 + i) % 24
        HourForecastItem(
            "%02d:00".format(hour), 10, 18, 220, if (rain(hour) > 0) 80 else 10, "", false,
            if (rain(hour) > 0) 12 else 30, 60, precipMm = rain(hour), isNight = hour !in 8..18
        )
    }

    private fun day(max: Int, min: Int, rain: Double) =
        DayForecastItem("", max, min, 18, 220, 70, "", false, 12, 12, 60, precipMm = rain)

    private val state = DailyWidgetStateV2(
        locationName = "Подгорица", locationTimezone = "UTC", updatedAt = "13:00", updatedAtMillis = now, currentTemperature = 15,
        currentApparentTemperature = 10, currentIconCode = 32, currentWindSpeed = 18, currentWindGusts = 36,
        currentHumidity = 40, currentPressure = 1012.0, currentUvIndex = 2.0,
        days = listOf(day(17, 8, 4.2), day(12, 6, 3.0)),
        hourlyItems = hours { if (it in 18..20) 1.4 else 0.0 }
    )

    @Test
    fun rainComesWithTimeAmountAndChance() {
        val content = LiveStatusContent(state, now)
        assertEquals("15° Подгорица · ↑17° ↓8°", content.title)
        assertEquals("Дождь с 18:00 до 21:00 · 4,2 мм · до 80%", content.precipitation)
        assertEquals(24, content.bars.length)
        assertEquals("14:00", content.rows.first().take(5))
        assertEquals(4, content.rows.size)
        assertEquals("17:00  🌧 10°  ·  2,8 мм  ·  80%", content.rows[1])
        assertEquals("Завтра  🌧 6°…12°  ·  3,0 мм  ·  70%", content.tomorrow)
        assertNull(content.staleLabel)
    }

    @Test
    fun dryDayHasNoBars() {
        val content = LiveStatusContent(state.copy(hourlyItems = hours { 0.0 }), now)
        assertEquals("Без осадков, вероятность до 10%", content.precipitation)
        assertEquals("", content.bars)
    }

    @Test
    fun hiddenIndicatorsAreLeftOut() {
        val all = LiveStatusContent(state, now)
        assertTrue(all.now.contains("ощущается 10°"))
        assertTrue(all.details, all.details.startsWith("Ветер") && all.details.contains("порывы") && all.details.contains("40%"))
        val none = LiveStatusContent(
            state.copy(
                liveStatusShowApparentTemp = false, liveStatusShowWind = false, liveStatusShowHumidity = false,
                liveStatusShowPressure = false, liveStatusShowUv = false
            ), now
        )
        assertEquals("", none.details)
        assertFalse(none.now.contains("ощущается"))
    }

    @Test
    fun hoursThatAreOverAreDropped() {
        val later = LiveStatusContent(state.copy(updateIntervalMinutes = 720), now + 6 * 3_600_000L)
        assertEquals("Дождь до 21:00 · 2,8 мм · до 80%", later.precipitation)
        assertEquals("19:00", later.barsFrom)
        val old = LiveStatusContent(state, now + 40 * 3_600_000L)
        assertNotNull(old.staleLabel)
        assertEquals("", old.bars)
        assertEquals("", old.precipitationLine)
        assertEquals("", old.tomorrow)
        assertEquals(emptyList<String>(), old.rows)
    }
}
