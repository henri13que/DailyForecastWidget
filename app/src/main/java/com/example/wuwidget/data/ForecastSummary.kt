package com.example.wuwidget.data

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class Sky { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, WIND, RAIN, SNOW, THUNDER }

/** Text and chart values shared by the cover screen and the main widget, kept free of Android types so they can be unit tested. */
internal object ForecastSummary {
    private const val WET_THRESHOLD = 0.1

    /** Open-Meteo: 7 cm of snow is about 10 mm of water. */
    private const val SNOW_CM_PER_WATER_MM = 0.7

    /** Below this total a day only gets trace bars. */
    private const val TRACE_TOTAL_MM = 1.0

    /** A day with this much water, or more, has a full height bar. */
    private const val VERY_WET_TOTAL_MM = 20.0

    fun sky(iconCode: Int): Sky = when (iconCode) {
        in 1..4, 37, 38, 47 -> Sky.THUNDER
        in 13..16, 25, in 41..43, 46 -> Sky.SNOW
        in 5..12, 17, 18, 35, 39, 40, 45 -> Sky.RAIN
        in 19..22 -> Sky.FOG
        23, 24 -> Sky.WIND
        in 27..30, 34 -> Sky.PARTLY_CLOUDY
        in 31..33, 36 -> Sky.CLEAR
        else -> Sky.CLOUDY
    }

    fun skyLabel(iconCode: Int, isEn: Boolean): String = when (sky(iconCode)) {
        Sky.CLEAR -> if (isEn) "Clear" else "Ясно"
        Sky.PARTLY_CLOUDY -> if (isEn) "Partly cloudy" else "Переменная облачность"
        Sky.CLOUDY -> if (isEn) "Cloudy" else "Пасмурно"
        Sky.FOG -> if (isEn) "Fog" else "Туман"
        Sky.WIND -> if (isEn) "Windy" else "Ветрено"
        Sky.RAIN -> if (isEn) "Rain" else "Дождь"
        Sky.SNOW -> if (isEn) "Snow" else "Снег"
        Sky.THUNDER -> if (isEn) "Thunderstorm" else "Гроза"
    }

    fun waterMm(rainMm: Double, snowCm: Double): Double = rainMm + snowCm / SNOW_CM_PER_WATER_MM

    fun waterMm(hour: HourForecastItem): Double = waterMm(hour.precipMm, hour.snowCm)

    /**
     * Bar heights from 0 to 1 on a fixed scale, so that days can be compared: the tallest bar of every group (a day,
     * or the whole period) stands for its total. 1–2 mm is visible but low; 0 with some water means a trace.
     */
    fun barShares(waterMm: List<Double>, group: (Int) -> Int = { 0 }): List<Float> {
        val heights = waterMm.indices.groupBy(group).mapValues { (_, indices) ->
            val total = indices.sumOf { waterMm[it] }
            val share = if (total < TRACE_TOTAL_MM) 0.0 else (total / VERY_WET_TOTAL_MM).coerceAtMost(1.0).pow(0.7)
            share to indices.maxOf { waterMm[it] }
        }
        return waterMm.mapIndexed { index, water ->
            val (share, wettest) = heights.getValue(group(index))
            if (water <= 0.0) 0f else (share * water / wettest).toFloat()
        }
    }

    /** Places from 0 (bottom) to 1 (top) that use the full height even when the temperature hardly changes. */
    fun temperatureShares(temperatures: List<Double>): List<Float> {
        val lowest = temperatures.minOrNull() ?: return emptyList()
        val range = temperatures.max() - lowest
        // One degree takes the middle half, and an even temperature stays in the middle.
        val shown = maxOf(range, 2.0)
        return temperatures.map { ((it - lowest + (shown - range) / 2) / shown).toFloat() }
    }

    /** When precipitation starts, or when it stops if the first forecast hour is already wet. */
    fun precipitationSummary(hours: List<HourForecastItem>, isEn: Boolean): String {
        if (hours.isEmpty()) return ""
        val first = hours.indexOfFirst(::isWet)
        if (first < 0) {
            val chance = hours.maxOf { it.precipChance }
            if (chance == 0) return if (isEn) "No precipitation" else "Без осадков"
            return if (isEn) "No precipitation, chance up to $chance%" else "Без осадков, вероятность до $chance%"
        }
        val snow = hours[first].snowCm >= WET_THRESHOLD
        val kind = if (snow) (if (isEn) "Snow" else "Снег") else (if (isEn) "Rain" else "Дождь")
        if (first > 0) {
            val from = hours[first].timeLabel
            return if (isEn) "$kind from $from" else "$kind с $from"
        }
        val end = hours.firstOrNull { !isWet(it) }?.timeLabel
        return when {
            end == null -> if (isEn) "$kind all day" else "$kind все сутки"
            isEn -> "$kind until $end"
            else -> "$kind до $end"
        }
    }

    /** For example "4,2 мм + 3,0 см"; blank when the amount rounds to nothing. */
    fun amount(rainMm: Double, snowCm: Double, isEn: Boolean): String {
        val locale = if (isEn) Locale.US else Locale.forLanguageTag("ru")
        return listOfNotNull(
            rainMm.takeIf { it >= WET_THRESHOLD }?.let { String.format(locale, "%.1f", it) + if (isEn) " mm" else " мм" },
            snowCm.takeIf { it >= WET_THRESHOLD }?.let { String.format(locale, "%.1f", it) + if (isEn) " cm" else " см" }
        ).joinToString(" + ")
    }

    /** Only the larger of rain and snow, for narrow columns; from 10 up without decimals. */
    fun mainAmount(rainMm: Double, snowCm: Double, isEn: Boolean): String {
        val snow = waterMm(0.0, snowCm) > rainMm
        val value = if (snow) snowCm else rainMm
        if (value < 10.0) return if (snow) amount(0.0, snowCm, isEn) else amount(rainMm, 0.0, isEn)
        val unit = if (snow) (if (isEn) "cm" else "см") else (if (isEn) "mm" else "мм")
        return "${value.roundToInt()} $unit"
    }

    /** One to three drops or snowflakes by amount, plus lightning; the same scale as the other widgets. */
    fun marker(rainMm: Double, snowCm: Double, isThunder: Boolean): String {
        val snow = waterMm(0.0, snowCm) > rainMm
        val count = when {
            if (snow) snowCm > 5.0 else rainMm > 10.0 -> 3
            if (snow) snowCm > 2.0 else rainMm > 3.0 -> 2
            else -> 1
        }
        return (if (snow) "❄" else "💧").repeat(count) + if (isThunder) "⚡" else ""
    }

    /**
     * Index of the highest and the lowest temperature in every group (a day, or the whole period), as index to "is high".
     * A group that is flat when rounded has only a high.
     */
    fun extremes(temperatures: List<Double>, group: (Int) -> Int = { 0 }): List<Pair<Int, Boolean>> =
        temperatures.indices.groupBy(group).values.flatMap { indices ->
            val high = indices.maxBy { temperatures[it] }
            val low = indices.minBy { temperatures[it] }
            if (temperatures[high].roundToInt() == temperatures[low].roundToInt()) listOf(high to true) else listOf(high to true, low to false)
        }

    private fun isWet(hour: HourForecastItem) = hour.precipMm >= WET_THRESHOLD || hour.snowCm >= WET_THRESHOLD
}
