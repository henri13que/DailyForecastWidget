package com.example.wuwidget.v2

import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.Sky
import com.example.wuwidget.data.WeatherTimeUtils
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Text of the live notification: what falls and how the temperature changes in the next [WINDOW_HOURS] hours.
 * Clock times are used rather than "in two hours", so that the text stays true until the next update.
 * Free of Android types so that it can be unit tested.
 */
internal class LiveStatusContent(private val state: DailyWidgetStateV2, nowMillis: Long = System.currentTimeMillis()) {
    private val isEn = state.appLanguage == "en"

    /** The forecast may be hours old when updates are rare, so hours that are already over are left out. */
    private val hoursOver = (nowMillis / HOUR_MILLIS - state.updatedAtMillis / HOUR_MILLIS).coerceIn(0, 24).toInt()
    private val hours: List<HourForecastItem> = state.hourlyItems.drop(hoursOver)

    /** The hour that has begun and the next five. */
    private val window = hours.take(WINDOW_HOURS + 1)

    val isNight: Boolean = WeatherTimeUtils.isNightNow(
        state.sunriseTime, state.sunsetTime, state.locationTimezone.ifBlank { state.activeCity.timezone }
    )

    /** Sky for the picture and the status bar icon. */
    val sky: Sky = ForecastSummary.sky(state.currentIconCode ?: state.days.firstOrNull()?.dayIconCode ?: 26)

    val title: String =
        state.formatLiveStatusTemp(state.currentTemperature) + " " + state.locationName.ifBlank { state.activeCity.name }

    /** Shown in the header only when the forecast is out of date. */
    val staleLabel: String? = if (state.isStale(nowMillis)) state.updateLabel(nowMillis) else null

    /** Dangerous weather only: the aurora, UV and the like stay in the widgets. */
    val alert: String = if (state.isAlertSevere) state.alertMessage else ""

    /** One or two sentences, the more important one first. */
    val forecast: List<String> = run {
        if (window.isEmpty()) return@run listOf(if (isEn) "No forecast for the next hours" else "Нет прогноза на ближайшие часы")
        val change = temperatureChange()
        val wet = precipitation()
        when {
            wet != null -> listOfNotNull(wet, change)
            change != null -> listOf(change, dry(isSteady = false))
            else -> listOf(dry(isSteady = true))
        }
    }

    /** For example "Небольшой дождь с 16:00 до 18:00, около 2 мм", or null when it stays dry. */
    private fun precipitation(): String? {
        val first = window.indexOfFirst(ForecastSummary::isWet)
        if (first < 0) return null
        // The end and the amount belong to the whole spell, even when it outlasts the window.
        val spell = hours.drop(first).takeWhile(ForecastSummary::isWet)
        val after = first + spell.size
        val from = hours[first].timeLabel.takeIf { first > 0 }
        val end = hours.getOrNull(after)?.timeLabel
        val again = window.drop(after).firstOrNull(ForecastSummary::isWet)?.timeLabel

        val time = when {
            from != null && end != null -> if (isEn) " from $from to $end" else " с $from до $end"
            from != null -> if (isEn) " from $from" else " с $from"
            end != null -> if (isEn) " until $end" else " до $end"
            else -> if (isEn) " all day" else " все сутки"
        }
        val repeat = again?.let { if (isEn) ", again from $it" else ", снова с $it" }.orEmpty()
        return (kind(spell) + time + ", " + amount(spell) + repeat).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    private fun kind(spell: List<HourForecastItem>): String {
        val rain = spell.sumOf { it.precipMm } >= MIN_AMOUNT
        val snow = spell.sumOf { it.snowCm } >= MIN_AMOUNT
        val thunder = spell.any { ForecastSummary.sky(it.iconCode) == Sky.THUNDER }
        val noun = when {
            thunder -> if (isEn) "thunderstorm" else "гроза"
            rain && snow -> if (isEn) "rain and snow" else "дождь со снегом"
            snow -> if (isEn) "snow" else "снег"
            else -> if (isEn) "rain" else "дождь"
        }
        val strongest = spell.maxOf { maxOf(it.precipMm, it.snowCm) }
        val strength = when {
            thunder -> ""
            strongest < LIGHT_PER_HOUR -> if (isEn) "light " else "небольшой "
            strongest > HEAVY_PER_HOUR -> if (isEn) "heavy " else "сильный "
            else -> ""
        }
        // A chance of zero means that the source gave none.
        val isUnsure = spell.maxOf { it.precipChance } in 1 until LIKELY_CHANCE
        val possible = when {
            !isUnsure -> ""
            isEn -> "possible "
            thunder -> "возможна "
            else -> "возможен "
        }
        return possible + strength + noun
    }

    private fun amount(spell: List<HourForecastItem>): String {
        val rainMm = spell.sumOf { it.precipMm }
        val snowCm = spell.sumOf { it.snowCm }
        val onlySnow = rainMm < MIN_AMOUNT
        val value = if (onlySnow) snowCm else ForecastSummary.waterMm(rainMm, snowCm)
        val unit = if (onlySnow) (if (isEn) "cm" else "см") else (if (isEn) "mm" else "мм")
        return when {
            value < 1.0 -> if (isEn) "less than 1 $unit" else "меньше 1 $unit"
            else -> (if (isEn) "about " else "около ") + "${value.roundToInt()} $unit"
        }
    }

    private fun dry(isSteady: Boolean): String {
        val until = hours.getOrNull(window.size)?.timeLabel
        val time = when {
            until == null -> if (isEn) "In the next hours" else "В ближайшие часы"
            else -> if (isEn) "Until $until" else "До $until"
        }
        val chance = window.maxOf { it.precipChance }
        return time + when {
            chance >= WORTH_MENTIONING_CHANCE ->
                if (isEn) " probably dry, chance of precipitation $chance%" else " скорее без осадков, их вероятность $chance%"
            isSteady -> if (isEn) " dry, no sharp temperature change" else " без осадков и резкой смены температуры"
            else -> if (isEn) " dry" else " без осадков"
        }
    }

    /** For example "К 19:00 похолодает на 6°, до 8°", or null when the change is small. */
    private fun temperatureChange(): String? {
        // The title shows the measured temperature, so the change is counted from it while it is recent.
        val now = state.currentTemperature?.takeIf { hoursOver == 0 } ?: window.first().temp
        val extreme = window.drop(1).maxByOrNull { abs(it.temp - now) } ?: return null
        if (abs(extreme.temp - now) < NOTICEABLE_CELSIUS) return null
        val difference = abs(state.liveStatusDegrees(extreme.temp) - state.liveStatusDegrees(now))
        val target = state.formatLiveStatusTemp(extreme.temp)
        val isWarmer = extreme.temp > now
        return if (isEn) "${if (isWarmer) "Warmer" else "Colder"} by $difference° by ${extreme.timeLabel}, $target"
        else "К ${extreme.timeLabel} ${if (isWarmer) "потеплеет" else "похолодает"} на $difference°, до $target"
    }

    private companion object {
        const val HOUR_MILLIS = 3_600_000L
        const val WINDOW_HOURS = 5
        const val NOTICEABLE_CELSIUS = 4
        const val MIN_AMOUNT = 0.1

        /** Millimetres of rain or centimetres of snow in the wettest hour. */
        const val LIGHT_PER_HOUR = 0.5
        const val HEAVY_PER_HOUR = 4.0

        const val LIKELY_CHANCE = 60
        const val WORTH_MENTIONING_CHANCE = 40
    }
}
