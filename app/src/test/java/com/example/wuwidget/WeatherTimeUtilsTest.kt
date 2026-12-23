package com.example.wuwidget

import com.example.wuwidget.data.WeatherTimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WeatherTimeUtilsTest {

    @Test
    fun hourlyForecast_usesForecastHourInCityTimezone_notCurrentDeviceTime() {
        // Sunrise 07:00, sunset 16:30 in the viewed city's local time
        val sunrise = "07:00"
        val sunset = "16:30"

        // 13:00 clear (32) and partly cloudy (30) -> daytime sun icons even when viewed at night
        val isNightAt13 = WeatherTimeUtils.isNightAtTimeLabel("13:00", sunrise, sunset)
        assertFalse(isNightAt13)
        assertEquals("☀", WeatherTimeUtils.weatherGlyph(32, isNightAt13))
        assertEquals("⛅", WeatherTimeUtils.weatherGlyph(30, isNightAt13))
        assertEquals("🌥", WeatherTimeUtils.weatherGlyph(28, isNightAt13))

        // 01:00 clear (32) and partly cloudy (30) -> nighttime moon icons
        val isNightAt01 = WeatherTimeUtils.isNightAtTimeLabel("01:00", sunrise, sunset)
        assertTrue(isNightAt01)
        assertEquals("🌙", WeatherTimeUtils.weatherGlyph(32, isNightAt01))
        assertEquals("🌙☁️", WeatherTimeUtils.weatherGlyph(30, isNightAt01))
        assertEquals("🌙☁️", WeatherTimeUtils.weatherGlyph(28, isNightAt01))
    }

    @Test
    fun currentWeather_usesViewedCityTimezone_podgoricaViewingLosAngeles() {
        // 2026-12-03T21:00:00Z:
        // - In Europe/Podgorica (UTC+1): 22:00 (night)
        // - In America/Los_Angeles (UTC-8): 13:00 (day)
        val instant = Instant.parse("2026-12-03T21:00:00Z")

        val isNightInPodgorica = WeatherTimeUtils.isNightNow(
            sunrise = "07:01",
            sunset = "16:12",
            timezone = "Europe/Podgorica",
            nowInstant = instant
        )
        assertTrue(isNightInPodgorica)
        assertEquals("🌙", WeatherTimeUtils.weatherGlyph(32, isNightInPodgorica))

        val isNightInLosAngeles = WeatherTimeUtils.isNightNow(
            sunrise = "06:43",
            sunset = "16:44",
            timezone = "America/Los_Angeles",
            nowInstant = instant
        )
        assertFalse(isNightInLosAngeles)
        assertEquals("☀", WeatherTimeUtils.weatherGlyph(32, isNightInLosAngeles))
        assertEquals("⛅", WeatherTimeUtils.weatherGlyph(30, isNightInLosAngeles))
    }

    @Test
    fun currentWeather_usesViewedCityTimezone_podgoricaDayViewingLosAngelesNight() {
        // 2026-12-03T09:00:00Z:
        // - In Europe/Podgorica (UTC+1): 10:00 (day)
        // - In America/Los_Angeles (UTC-8): 01:00 (night)
        val instant = Instant.parse("2026-12-03T09:00:00Z")

        val isNightInPodgorica = WeatherTimeUtils.isNightNow(
            sunrise = "07:01",
            sunset = "16:12",
            timezone = "Europe/Podgorica",
            nowInstant = instant
        )
        assertFalse(isNightInPodgorica)

        val isNightInLosAngeles = WeatherTimeUtils.isNightNow(
            sunrise = "06:43",
            sunset = "16:44",
            timezone = "America/Los_Angeles",
            nowInstant = instant
        )
        assertTrue(isNightInLosAngeles)
        assertEquals("🌙", WeatherTimeUtils.weatherGlyph(32, isNightInLosAngeles))
        assertEquals("🌙☁️", WeatherTimeUtils.weatherGlyph(30, isNightInLosAngeles))
    }

    @Test
    fun sunriseSunsetBoundaries_areHandledAccurately() {
        val sunrise = "06:45"
        val sunset = "17:15"

        assertTrue(WeatherTimeUtils.isNightAtTime(6, 44, sunrise, sunset))
        assertFalse(WeatherTimeUtils.isNightAtTime(6, 45, sunrise, sunset))
        assertFalse(WeatherTimeUtils.isNightAtTime(17, 14, sunrise, sunset))
        assertTrue(WeatherTimeUtils.isNightAtTime(17, 15, sunrise, sunset))
    }
}
