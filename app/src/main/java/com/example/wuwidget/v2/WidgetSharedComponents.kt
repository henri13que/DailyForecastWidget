@file:Suppress("RestrictedApi")

package com.example.wuwidget.v2

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.wuwidget.MainActivity
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.SlotForecast
import java.time.Instant

internal object WidgetSharedComponents {
    // UTC reference new moon: 2000-01-06T18:14:00Z
    private const val NEW_MOON_REF_EPOCH_MS = 947182440000L
    private const val SYNODIC_MONTH_DAYS = 29.53058867

    fun moonPhaseEmoji(nowInstant: Instant = Instant.now()): String {
        val diffDays = (nowInstant.toEpochMilli() - NEW_MOON_REF_EPOCH_MS) / 86_400_000.0
        val rawPhase = (diffDays % SYNODIC_MONTH_DAYS) / SYNODIC_MONTH_DAYS
        val phase = if (rawPhase < 0.0) rawPhase + 1.0 else rawPhase
        return when {
            phase < 0.03 || phase > 0.97 -> "🌑"
            phase < 0.22 -> "🌒"
            phase < 0.28 -> "🌓"
            phase < 0.47 -> "🌔"
            phase < 0.53 -> "🌕"
            phase < 0.72 -> "🌖"
            phase < 0.78 -> "🌗"
            else -> "🌘"
        }
    }

    fun windArrow(deg: Int): String {
        val dirs = listOf("↓", "↙", "←", "↖", "↑", "↗", "→", "↘")
        return dirs[Math.floorMod(deg + 22, 360) / 45]
    }

    /**
     * Zero-bitmap RemoteViews fallback required for Android 17 `onCompositionError` resilience.
     */
    fun buildFallbackRemoteViews(context: Context, title: String): RemoteViews {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            title.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return RemoteViews(context.packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, title)
            setOnClickPendingIntent(android.R.id.text1, pi)
        }
    }

    /**
     * Supplies realistic fallback sample data for Android 15–17 generated widget previews
     * when the user has not yet fetched live weather data.
     */
    fun previewStateOrSample(state: DailyWidgetStateV2): DailyWidgetStateV2 {
        if (state.days.isNotEmpty() && state.hourlyItems.isNotEmpty()) return state
        val isEn = state.appLanguage == "en"
        val dayLabels = if (isEn) listOf("NOW", "TUE", "WED", "THU", "FRI") else listOf("СЕЙЧАС", "ВТ", "СР", "ЧТ", "ПТ")
        val sampleDays = listOf(
            DayForecastItem(dayLabels[0], 18, 11, 14, 210, 20, "0.2 mm · 0.0 cm", false, 30, 29, 35, 0.2, 0.0, SlotForecast("DAY", 18, 14, 210, 20, 35, 30)),
            DayForecastItem(dayLabels[1], 16, 10, 18, 240, 65, "4.2 mm · 0.0 cm", false, 12, 12, 75, 4.2, 0.0, SlotForecast("DAY", 16, 18, 240, 65, 75, 12)),
            DayForecastItem(dayLabels[2], 21, 13, 11, 180, 10, "0.0 mm · 0.0 cm", false, 32, 31, 15, 0.0, 0.0, SlotForecast("DAY", 21, 11, 180, 10, 15, 32)),
            DayForecastItem(dayLabels[3], 19, 12, 15, 160, 30, "1.1 mm · 0.0 cm", false, 30, 29, 45, 1.1, 0.0, SlotForecast("DAY", 19, 15, 160, 30, 45, 30)),
            DayForecastItem(dayLabels[4], 22, 14, 9, 135, 5, "0.0 mm · 0.0 cm", false, 32, 31, 10, 0.0, 0.0, SlotForecast("DAY", 22, 9, 135, 5, 10, 32))
        )
        val sampleHours = listOf(
            HourForecastItem("12:00", 17, 14, 210, 15, "0.0 mm", false, 30, 30, 0.0, 0.0, false, 22),
            HourForecastItem("14:00", 18, 15, 220, 20, "0.0 mm", false, 30, 35, 0.0, 0.0, false, 24),
            HourForecastItem("16:00", 17, 16, 235, 40, "0.4 mm", false, 12, 60, 0.4, 0.0, false, 26),
            HourForecastItem("18:00", 15, 14, 240, 35, "0.2 mm", false, 12, 55, 0.2, 0.0, false, 22),
            HourForecastItem("20:00", 13, 12, 230, 15, "0.0 mm", false, 29, 40, 0.0, 0.0, true, 18),
            HourForecastItem("22:00", 11, 10, 215, 10, "0.0 mm", false, 31, 20, 0.0, 0.0, true, 15)
        )
        val samplePoints = sampleDays.flatMapIndexed { dayIdx, day ->
            listOf(
                ForecastChartPoint(dayIdx, 3, "03:00", day.tempMin, day.precipChance / 2, true),
                ForecastChartPoint(dayIdx, 14, "14:00", day.tempMax, day.precipChance, false),
                ForecastChartPoint(dayIdx, 21, "21:00", (day.tempMax + day.tempMin) / 2, day.precipChance / 2, true)
            )
        }
        return state.copy(
            locationName = state.activeCity.name.ifBlank { if (isEn) "Saint Petersburg" else "Санкт-Петербург" },
            currentTemperature = 18,
            currentApparentTemperature = 17,
            currentPressure = 1014.0,
            currentHumidity = 56,
            currentUvIndex = 4.0,
            currentIconCode = 30,
            currentWindSpeed = 14,
            currentWindDirDeg = 210,
            sunriseTime = "06:18",
            sunsetTime = "20:42",
            europeanAqi = 18,
            pm25 = 4.2,
            pm10 = 9.5,
            no2 = 12.0,
            o3 = 48.0,
            pollenBirch = 6.0,
            days = sampleDays,
            hourlyItems = sampleHours,
            chartPoints = samplePoints,
            updatedAt = "12:00",
            updatedAtMillis = System.currentTimeMillis(),
            lastError = ""
        )
    }

    @Composable
    fun AlertBanner(alertMessage: String, palette: WidgetColorPalette) {
        if (alertMessage.isEmpty()) return
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(palette.alertBg)
                .cornerRadius(6.dp)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = alertMessage,
                style = TextStyle(
                    color = palette.alertText,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }
        Spacer(modifier = GlanceModifier.height(2.dp))
    }

}
