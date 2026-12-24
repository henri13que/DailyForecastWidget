package com.example.wuwidget

import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.Hazard
import com.example.wuwidget.v2.HazardForecast
import com.example.wuwidget.v2.HourConditions
import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.WeatherAlerts
import com.example.wuwidget.v2.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WeatherAlertsTest {
    private val now = LocalDateTime.of(2026, 12, 24, 15, 0)
    private val en = DailyWidgetStateV2(appLanguage = "en")

    private fun hours(change: (Int, HourConditions) -> HourConditions = { _, hour -> hour }) =
        List(24) { change(it, HourConditions(now.plusHours(it.toLong()), pressureMb = 1010.0)) }

    @Test
    fun hazardIsAnnouncedAheadWithItsStart() {
        val storm = hours { i, hour -> if (i in 6..8) hour.copy(windKmh = 60.0 + i) else hour }
        val found = WeatherAlerts.hazard(storm, 5.0, 0.0)
        assertEquals(HazardForecast(Hazard.STORM_WIND, now.plusHours(6), 68.0), found)
    }

    @Test
    fun hazardOutsideTheWindowIsIgnored() {
        assertNull(WeatherAlerts.hazard(hours { i, hour -> if (i == 13) hour.copy(wmoCode = 95) else hour }, 5.0, 0.0))
        assertNull(WeatherAlerts.hazard(emptyList(), null, 0.0))
    }

    @Test
    fun mostDangerousHazardWinsAndCurrentOneHasNoStart() {
        val both = hours { i, hour -> if (i == 0) hour.copy(snowCm = 2.0) else if (i == 5) hour.copy(windKmh = 100.0) else hour }
        assertEquals(Hazard.HURRICANE_WIND, WeatherAlerts.hazard(both, 0.0, 0.0)?.hazard)
        val snow = hours { i, hour -> if (i == 0) hour.copy(snowCm = 2.0) else hour }
        assertEquals(HazardForecast(Hazard.HEAVY_SNOW, null), WeatherAlerts.hazard(snow, 0.0, 0.0))
        assertEquals(HazardForecast(Hazard.SEVERE_FROST, null), WeatherAlerts.hazard(hours(), -26.0, 0.0))
    }

    @Test
    fun hazardTextUsesChosenUnitsAndDay() {
        val storm = HazardForecast(Hazard.STORM_WIND, now.plusHours(3), 72.0)
        fun text(state: DailyWidgetStateV2, forecast: HazardForecast = storm, temperature: Double? = null) =
            WeatherAlerts.hazardText(forecast, now, temperature, state)
        assertEquals("💨 Stormy wind up to 20.0 m/s, from 18:00", text(en))
        assertEquals("💨 Stormy wind up to 72 km/h, from 18:00", text(en.copy(windUnit = WindUnit.KMH)))
        assertEquals("⚡ Гроза, завтра с 01:00", text(DailyWidgetStateV2(), HazardForecast(Hazard.THUNDERSTORM, now.plusHours(10))))
        val heat = HazardForecast(Hazard.EXTREME_HEAT, null)
        assertEquals("🔥 Extreme heat (95°F)", text(en.copy(tempUnit = TempUnit.FAHRENHEIT), heat, 35.0))
    }

    @Test
    fun rainIsAnnouncedOnlyWhenItIsDryNowAndLikelySoon() {
        fun rainAt(index: Int, chance: Int = 80) =
            hours { i, hour -> if (i == index) hour.copy(rainMm = 1.0, precipChance = chance) else hour }
        val start = WeatherAlerts.precipitationStart(rainAt(2))
        assertEquals(now.plusHours(2), start?.time)
        assertEquals("Дождь с 17:00, вероятность 80%", WeatherAlerts.precipitationText(start!!, now, isEn = false))
        assertNull(WeatherAlerts.precipitationStart(rainAt(0)))
        assertNull(WeatherAlerts.precipitationStart(rainAt(4)))
        assertNull(WeatherAlerts.precipitationStart(rainAt(2, chance = 30)))
    }

    @Test
    fun onlySharpPressureDropCounts() {
        fun falling(perHour: Double) = hours { i, hour -> hour.copy(pressureMb = 1010.0 - i * perHour) }
        assertEquals(12.0, WeatherAlerts.sharpPressureDrop(falling(1.0), 1010.0)!!, 0.01)
        assertNull(WeatherAlerts.sharpPressureDrop(falling(0.5), 1010.0))
        assertNull(WeatherAlerts.sharpPressureDrop(emptyList(), null))
    }
}
