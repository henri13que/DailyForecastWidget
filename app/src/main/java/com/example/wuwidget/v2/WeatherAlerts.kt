package com.example.wuwidget.v2

import com.example.wuwidget.data.ForecastSummary
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Forecast for one hour, used to look for dangerous weather. */
internal data class HourConditions(
    val time: LocalDateTime,
    val windKmh: Double = 0.0,
    val rainMm: Double = 0.0,
    val snowCm: Double = 0.0,
    val precipChance: Int = 0,
    val wmoCode: Int? = null,
    val pressureMb: Double? = null
)

internal enum class Hazard(val key: String) {
    HURRICANE_WIND("hurricane_wind"),
    THUNDERSTORM("thunderstorm"),
    FREEZING_RAIN("freezing_rain"),
    STORM_WIND("storm_wind"),
    BLIZZARD("blizzard"),
    HEAVY_SNOW("heavy_snow"),
    HEAVY_RAIN("heavy_rain"),
    EXTREME_HEAT("extreme_heat"),
    SEVERE_FROST("severe_frost")
}

/** [start] is null when the hazard is already here. */
internal data class HazardForecast(val hazard: Hazard, val start: LocalDateTime?, val maxWindKmh: Double = 0.0)

/**
 * Picks warnings from the hourly forecast, free of Android types so that it can be unit tested. Every list of hours
 * starts with the current one.
 */
internal object WeatherAlerts {
    /** How far ahead dangerous weather is announced. */
    const val LOOKAHEAD_HOURS = 12

    /** Ordinary rain or snow is announced shortly before it starts. */
    private const val PRECIPITATION_LOOKAHEAD_HOURS = 3
    private const val PRECIPITATION_MIN_CHANCE = 50
    private const val PRECIPITATION_MIN_MM = 0.3
    private const val WET_MM = 0.1

    /** The most dangerous hazard of the next [LOOKAHEAD_HOURS], at the hour when it starts. */
    fun hazard(hours: List<HourConditions>, temperature: Double?, rainTodayMm: Double): HazardForecast? {
        val window = hours.take(LOOKAHEAD_HOURS + 1)
        val now = window.firstOrNull()
        for (hazard in Hazard.entries) {
            val matching = window.filter { isHazard(hazard, it) }
            matching.firstOrNull()?.let { first ->
                return HazardForecast(hazard, first.time.takeIf { first !== now }, matching.maxOf { it.windKmh })
            }
            val isNow = when (hazard) {
                Hazard.HEAVY_RAIN -> rainTodayMm > 50.0
                Hazard.EXTREME_HEAT -> temperature != null && temperature >= 35.0
                Hazard.SEVERE_FROST -> temperature != null && temperature <= -25.0
                else -> false
            }
            if (isNow) return HazardForecast(hazard, start = null)
        }
        return null
    }

    private fun isHazard(hazard: Hazard, hour: HourConditions): Boolean = when (hazard) {
        Hazard.HURRICANE_WIND -> hour.windKmh > 90.0
        Hazard.THUNDERSTORM -> hour.wmoCode in listOf(95, 96, 99)
        Hazard.FREEZING_RAIN -> hour.wmoCode in listOf(56, 57, 66, 67)
        Hazard.STORM_WIND -> hour.windKmh > 60.0
        Hazard.BLIZZARD ->
            hour.windKmh > 40.0 && (hour.snowCm > 0.1 || hour.wmoCode in listOf(71, 73, 75, 77, 85, 86))
        Hazard.HEAVY_SNOW -> hour.snowCm > 1.0 || hour.wmoCode in listOf(75, 86)
        Hazard.HEAVY_RAIN -> hour.rainMm > 10.0
        Hazard.EXTREME_HEAT, Hazard.SEVERE_FROST -> false
    }

    /** The hour in which rain or snow is likely to start, or null when it is already wet or stays dry. */
    fun precipitationStart(hours: List<HourConditions>): HourConditions? {
        val now = hours.firstOrNull() ?: return null
        if (waterMm(now) >= WET_MM) return null
        return hours.drop(1).take(PRECIPITATION_LOOKAHEAD_HOURS)
            .firstOrNull { waterMm(it) >= PRECIPITATION_MIN_MM && it.precipChance >= PRECIPITATION_MIN_CHANCE }
    }

    /** Expected fall in pressure when it is sharp: 5 mb in 6 hours or 8 mb in 12 hours. */
    fun sharpPressureDrop(hours: List<HourConditions>, currentPressureMb: Double?): Double? {
        val base = currentPressureMb ?: hours.firstOrNull()?.pressureMb ?: return null
        fun dropWithin(count: Int) = hours.drop(1).take(count).mapNotNull { it.pressureMb }.minOrNull()?.let { base - it } ?: 0.0
        val drop6h = dropWithin(6)
        val drop12h = dropWithin(12)
        return maxOf(drop6h, drop12h).takeIf { drop6h >= 5.0 || drop12h >= 8.0 }
    }

    /** One line in the units the user has chosen, for example "💨 Штормовой ветер до 20,0 м/с, с 18:00". */
    fun hazardText(forecast: HazardForecast, now: LocalDateTime, temperature: Double?, state: DailyWidgetStateV2): String {
        val isEn = state.appLanguage == "en"
        val wind = state.formatWind(forecast.maxWindKmh.roundToInt(), isEn)
        val degrees = state.formatTemp(temperature?.roundToInt())
        val text = when (forecast.hazard) {
            Hazard.HURRICANE_WIND -> if (isEn) "🌪 Hurricane wind up to $wind" else "🌪 Ураганный ветер до $wind"
            Hazard.THUNDERSTORM -> if (isEn) "⚡ Thunderstorm" else "⚡ Гроза"
            Hazard.FREEZING_RAIN -> if (isEn) "🧊 Freezing rain, icy roads" else "🧊 Ледяной дождь, гололёд"
            Hazard.STORM_WIND -> if (isEn) "💨 Stormy wind up to $wind" else "💨 Штормовой ветер до $wind"
            Hazard.BLIZZARD -> if (isEn) "❄️ Blizzard, wind up to $wind" else "❄️ Метель, ветер до $wind"
            Hazard.HEAVY_SNOW -> if (isEn) "❄️ Heavy snowfall" else "❄️ Сильный снегопад"
            Hazard.HEAVY_RAIN -> if (isEn) "🌧 Heavy rain, flood risk" else "🌧 Ливень, возможны подтопления"
            Hazard.EXTREME_HEAT -> if (isEn) "🔥 Extreme heat ($degrees)" else "🔥 Аномальная жара ($degrees)"
            Hazard.SEVERE_FROST -> if (isEn) "🧊 Severe frost ($degrees)" else "🧊 Сильный мороз ($degrees)"
        }
        return if (forecast.start == null) text else "$text, ${startText(forecast.start, now, isEn)}"
    }

    fun precipitationText(start: HourConditions, now: LocalDateTime, isEn: Boolean): String {
        val snow = ForecastSummary.waterMm(0.0, start.snowCm) > start.rainMm
        val kind = if (snow) (if (isEn) "Snow" else "Снег") else (if (isEn) "Rain" else "Дождь")
        val chance = if (isEn) "chance ${start.precipChance}%" else "вероятность ${start.precipChance}%"
        return "$kind ${startText(start.time, now, isEn)}, $chance"
    }

    private fun startText(start: LocalDateTime, now: LocalDateTime, isEn: Boolean): String {
        val time = "%02d:%02d".format(start.hour, start.minute)
        val isTomorrow = start.toLocalDate() != now.toLocalDate()
        return when {
            isTomorrow -> if (isEn) "tomorrow from $time" else "завтра с $time"
            else -> if (isEn) "from $time" else "с $time"
        }
    }

    private fun waterMm(hour: HourConditions) = ForecastSummary.waterMm(hour.rainMm, hour.snowCm)
}
