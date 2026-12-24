package com.example.wuwidget.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

val Context.weatherDataStore by preferencesDataStore(name = "wu_daily_widget")

enum class TemperatureChartStyle {
    DAILY_COURSE,
    DAY_AND_NIGHT
}

data class SlotForecast(
    val periodLabel: String = "",
    val temp: Int = 0,
    val windSpeed: Int = 0,
    val windDirDeg: Int = 0,
    val precipChance: Int = 0,
    val cloudCover: Int = 0,
    val iconCode: Int = 26
)

data class DayForecastItem(
    val label: String,
    val tempMax: Int,
    val tempMin: Int,
    val windSpeed: Int,
    val windDirDeg: Int,
    val precipChance: Int,
    val precipAmountText: String,
    val isSnow: Boolean,
    val dayIconCode: Int,
    val nightIconCode: Int,
    val cloudCover: Int,
    val precipMm: Double = 0.0,
    val snowCm: Double = 0.0,
    val daySlot: SlotForecast? = null,
    val nightSlot: SlotForecast? = null,
    val windGusts: Int? = null
)

data class ForecastChartPoint(
    val dayIndex: Int,
    val hour: Int,
    val timeLabel: String,
    val temperature: Int,
    val precipChance: Int,
    val isNight: Boolean,
    val precipMm: Double = 0.0,
    val snowCm: Double = 0.0,
    /** Not rounded, for the line; null in a forecast saved by an older version. */
    val exactTemperature: Double? = null
)

data class HourForecastItem(
    val timeLabel: String,
    val temp: Int,
    val windSpeed: Int,
    val windDirDeg: Int,
    val precipChance: Int,
    val precipAmountText: String,
    val isSnow: Boolean,
    val iconCode: Int,
    val cloudCover: Int,
    val precipMm: Double = 0.0,
    val snowCm: Double = 0.0,
    val isNight: Boolean? = null,
    val windGusts: Int? = null,
    /** Not rounded, for the line; null in a forecast saved by an older version. */
    val exactTemp: Double? = null
)
