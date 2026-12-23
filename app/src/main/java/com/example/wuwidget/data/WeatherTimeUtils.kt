package com.example.wuwidget.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

object WeatherTimeUtils {

    fun parseTimeToMinutes(timeStr: String): Int? {
        val parts = timeStr.trim().split(":")
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].take(2).toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun isNightAtTime(
        hour: Int,
        minute: Int,
        sunrise: String,
        sunset: String
    ): Boolean {
        val currentMinutes = hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)
        if (sunrise.isBlank() || sunset.isBlank()) {
            return hour < 6 || hour >= 20
        }
        val sunriseMinutes = parseTimeToMinutes(sunrise) ?: (6 * 60)
        val sunsetMinutes = parseTimeToMinutes(sunset) ?: (20 * 60)
        return if (sunriseMinutes <= sunsetMinutes) {
            currentMinutes < sunriseMinutes || currentMinutes >= sunsetMinutes
        } else {
            currentMinutes in sunsetMinutes until sunriseMinutes
        }
    }

    fun isNightAtTimeLabel(
        timeLabel: String,
        sunrise: String,
        sunset: String
    ): Boolean {
        val parts = timeLabel.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: return false
        val minute = parts.getOrNull(1)?.take(2)?.toIntOrNull() ?: 0
        return isNightAtTime(hour, minute, sunrise, sunset)
    }

    fun isNightNow(
        sunrise: String,
        sunset: String,
        timezone: String = "",
        nowInstant: Instant = Instant.now()
    ): Boolean {
        val zone = if (timezone.isNotBlank()) {
            try {
                ZoneId.of(timezone)
            } catch (_: Exception) {
                ZoneId.systemDefault()
            }
        } else {
            ZoneId.systemDefault()
        }
        val nowAtZone = LocalDateTime.ofInstant(nowInstant, zone)
        return isNightAtTime(nowAtZone.hour, nowAtZone.minute, sunrise, sunset)
    }

    fun weatherGlyph(code: Int, isNight: Boolean): String = when (code) {
        in 13..16, in 41..43, 46 -> "🌨"
        25 -> "❄"
        in 5..12, 17, 18, 35, 39, 40, 45 -> "🌧"
        in 1..4, 37, 38, 47 -> "⛈"
        19, 20, 21, 22 -> "🌫"
        23, 24 -> "💨"
        26 -> "☁"
        27, 28 -> if (isNight) "🌙☁️" else "🌥"
        29, 30, 34 -> if (isNight) "🌙☁️" else "⛅"
        31, 33 -> "🌙"
        32, 36 -> if (isNight) "🌙" else "☀"
        else -> "☁"
    }
}
