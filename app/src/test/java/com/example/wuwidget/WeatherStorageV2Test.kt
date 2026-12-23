package com.example.wuwidget

import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.PressureUnit
import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherStorageV2Test {
    private val cities = listOf(
        CityItem("A", "10,20", "Europe/London"),
        CityItem("B", "30,40", "Europe/Berlin"),
        CityItem("C", "50,60", "Europe/Moscow")
    )
    private val state = DailyWidgetStateV2(
        cities = cities, selectedCityIndex = 1, locationName = "B",
        locationTimezone = cities[1].timezone, currentTemperature = 15,
        appLanguage = "en", tempUnit = TempUnit.FAHRENHEIT,
        liveStatusShowUv = false, updateIntervalMinutes = 60
    )

    @Test
    fun removingOtherCitiesKeepsSelectionAndForecast() {
        val after = state.removeCity(2).afterEdit(state)
        val before = state.removeCity(0).afterEdit(state)
        assertEquals(1, after.selectedCityIndex)
        assertEquals(0, before.selectedCityIndex)
        for (updated in listOf(before, after)) {
            assertEquals(cities[1], updated.activeCity)
            assertEquals(15, updated.currentTemperature)
            assertTrue(updated.matchesRequest(state))
        }
    }

    @Test
    fun removingActiveCityResetsWeatherAndKeepsSettings() {
        val loading = state.copy(isLoading = true, alertMessage = "Wind", europeanAqi = 40, currentHumidity = 83)
        val updated = loading.removeCity(1).afterEdit(loading)
        assertEquals(cities[0], updated.activeCity)
        assertEquals("A", updated.locationName)
        assertEquals("Europe/London", updated.locationTimezone)
        assertEquals(null, updated.currentTemperature)
        assertEquals(null, updated.currentHumidity)
        assertEquals(null, updated.europeanAqi)
        assertEquals("", updated.alertMessage)
        assertFalse(updated.isLoading)
        assertFalse(updated.liveStatusShowUv)
        assertEquals(60, updated.updateIntervalMinutes)
        assertEquals("en", updated.appLanguage)
        assertEquals(TempUnit.FAHRENHEIT, updated.tempUnit)
    }

    @Test
    fun removingLastCityOrInvalidIndexDoesNothing() {
        val single = DailyWidgetStateV2()
        assertEquals(single, single.removeCity(0))
        assertEquals(state, state.removeCity(-1))
        assertEquals(state, state.removeCity(3))
    }

    @Test
    fun oldResponseIsRejectedAfterCityLanguageOrKeyChange() {
        assertFalse(state.copy(selectedCityIndex = 2).matchesRequest(state))
        assertFalse(state.copy(appLanguage = "ru").matchesRequest(state))
        assertFalse(state.copy(apiKeyOverride = "new").matchesRequest(state))
        assertTrue(state.copy(liveStatusEnabled = false).matchesRequest(state))
    }

    @Test
    fun summaryUsesCurrentLanguageAndIndependentLiveStatusUnits() {
        val day = DayForecastItem(
            label = "NOW", tempMax = 10, tempMin = 0, windSpeed = 1, windDirDeg = 0,
            precipChance = 80, precipAmountText = "", isSnow = true, dayIconCode = 16,
            nightIconCode = 16, cloudCover = 80
        )
        val forecast = state.copy(days = listOf(day), liveStatusTempUnit = TempUnit.CELSIUS)
        assertTrue(forecast.dailySummary().contains("32°F"))
        assertTrue(forecast.dailySummary().contains("50°F"))
        assertTrue(forecast.dailySummary().contains("Snow"))
        assertTrue(forecast.dailySummary(forLiveStatus = true).contains("10°"))
        assertTrue(forecast.copy(appLanguage = "ru").dailySummary().contains("снег"))
        assertEquals("", state.dailySummary())
    }

    @Test
    fun formatTemp_celsiusAndFahrenheit_formatsCorrectly() {
        val celsiusState = DailyWidgetStateV2(tempUnit = TempUnit.CELSIUS)
        assertEquals("0°", celsiusState.formatTemp(0))
        assertEquals("20°", celsiusState.formatTemp(20))
        assertEquals("--°", celsiusState.formatTemp(null))

        val fahrenheitState = DailyWidgetStateV2(tempUnit = TempUnit.FAHRENHEIT)
        assertEquals("32°F", fahrenheitState.formatTemp(0, isEn = true))
        assertEquals("68°F", fahrenheitState.formatTemp(20, isEn = true))
    }

    @Test
    fun formatPressure_supportsAllUnits() {
        val mmhgState = DailyWidgetStateV2(pressureUnit = PressureUnit.MMHG)
        assertEquals("750 mmHg", mmhgState.formatPressure(1000.0, isEn = true))
        assertEquals("750 мм рт. ст.", mmhgState.formatPressure(1000.0, isEn = false))

        val hpaState = DailyWidgetStateV2(pressureUnit = PressureUnit.HPA)
        assertEquals("1013 hPa", hpaState.formatPressure(1013.2, isEn = true))

        val mbarState = DailyWidgetStateV2(pressureUnit = PressureUnit.MBAR)
        assertEquals("1013 mb", mbarState.formatPressure(1013.2, isEn = true))
    }

    @Test
    fun formatWind_supportsAllUnits() {
        val msState = DailyWidgetStateV2(windUnit = WindUnit.MS)
        assertEquals("10.0 m/s", msState.formatWind(36, isEn = true))

        val kmhState = DailyWidgetStateV2(windUnit = WindUnit.KMH)
        assertEquals("36 km/h", kmhState.formatWind(36, isEn = true))

        val knotsState = DailyWidgetStateV2(windUnit = WindUnit.KNOTS)
        assertEquals("9.7 kn", knotsState.formatWind(18, isEn = true))
    }

    @Test
    fun activeCity_fallsBackSafelyWhenIndexOutOfBounds() {
        val city1 = CityItem("City1", "10.0,20.0")
        val city2 = CityItem("City2", "30.0,40.0")
        val state = DailyWidgetStateV2(cities = listOf(city1, city2), selectedCityIndex = 5)
        assertEquals(city1, state.activeCity)
    }
}
