package com.example.wuwidget

import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.formatYesterdayComparison
import com.example.wuwidget.v2.yesterdayAtSameLocalTime
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WeatherComparisonTest {

    @Test
    fun comparisonRoundsBothSignsAndOmitsMissingHistory() {
        fun comparison(delta: Double?) = formatYesterdayComparison(delta, TempUnit.CELSIUS, false)
        assertEquals("Сейчас на 4° теплее, чем вчера.", comparison(22.4 - 18.1))
        assertEquals("Сейчас на 5° холоднее, чем вчера.", comparison(-4.5))
        assertEquals("Температура как вчера.", comparison(-0.2))
        assertEquals("", comparison(null))
    }

    @Test
    fun fahrenheitDifferenceHasNoOffset() {
        assertEquals("It’s 9°F colder than yesterday.", formatYesterdayComparison(-5.0, TempUnit.FAHRENHEIT, true))
    }

    @Test
    fun comparesTheSameLocalHourAcrossClockChanges() {
        val zone = ZoneId.of("Europe/Podgorica")
        fun millis(instant: String) = Instant.parse(instant).toEpochMilli()
        assertEquals(
            millis("2026-03-28T11:00:00Z"),
            yesterdayAtSameLocalTime(millis("2026-03-29T10:00:00Z"), zone)
        )
        assertEquals(
            millis("2026-10-24T10:00:00Z"),
            yesterdayAtSameLocalTime(millis("2026-10-25T11:00:00Z"), zone)
        )
    }
}
