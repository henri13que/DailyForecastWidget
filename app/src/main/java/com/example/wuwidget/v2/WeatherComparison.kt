package com.example.wuwidget.v2

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun yesterdayAtSameLocalTime(nowMillis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(nowMillis).atZone(zone).minusDays(1).toInstant().toEpochMilli()

internal fun formatYesterdayComparison(deltaCelsius: Double?, unit: TempUnit, isEn: Boolean): String {
    if (deltaCelsius == null) return ""
    val delta = if (unit == TempUnit.FAHRENHEIT) deltaCelsius * 1.8 else deltaCelsius
    val magnitude = abs(delta).roundToInt()
    val degrees = if (unit == TempUnit.FAHRENHEIT) "$magnitude°F" else "$magnitude°"
    return when {
        magnitude == 0 -> if (isEn) "Same temperature as yesterday." else "Температура как вчера."
        delta > 0 -> if (isEn) "It’s $degrees warmer than yesterday." else "Сейчас на $degrees теплее, чем вчера."
        else -> if (isEn) "It’s $degrees colder than yesterday." else "Сейчас на $degrees холоднее, чем вчера."
    }
}
