package com.example.wuwidget.v2

import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.Sky
import com.example.wuwidget.data.WeatherTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** Text of the live notification, free of Android types so that it can be unit tested. */
internal class LiveStatusContent(private val state: DailyWidgetStateV2, nowMillis: Long = System.currentTimeMillis()) {
    private val isEn = state.appLanguage == "en"

    /** The forecast may be hours old when updates are rare, so hours that are already over are left out. */
    private val hours: List<HourForecastItem> =
        state.hourlyItems.drop((nowMillis / HOUR_MILLIS - state.updatedAtMillis / HOUR_MILLIS).coerceIn(0, 24).toInt())

    private val zoneIsNight = WeatherTimeUtils.isNightNow(
        state.sunriseTime, state.sunsetTime, state.locationTimezone.ifBlank { state.activeCity.timezone }
    )
    val isNight: Boolean get() = zoneIsNight
    val iconCode: Int = state.currentIconCode ?: state.days.firstOrNull()?.dayIconCode ?: 26

    /** The temperature goes first, because a long title is cut off at the end. */
    val title: String = state.formatLiveStatusTemp(state.currentTemperature) + " " +
        state.locationName.ifBlank { state.activeCity.name } + state.days.firstOrNull()?.let {
            " · ↑${state.formatLiveStatusTemp(it.tempMax)} ↓${state.formatLiveStatusTemp(it.tempMin)}"
        }.orEmpty()

    /** Shown in the header only when the forecast is out of date. */
    val staleLabel: String? = if (state.isStale(nowMillis)) state.updateLabel(nowMillis) else null

    val now: String = listOfNotNull(
        ForecastSummary.skyLabel(iconCode, isEn),
        state.currentApparentTemperature?.takeIf { state.liveStatusShowApparentTemp }
            ?.let { (if (isEn) "feels like " else "ощущается ") + state.formatLiveStatusTemp(it) }
    ).joinToString(" · ")

    /** For example "Дождь с 18:00 до 23:00 · 4,2 мм · до 80%": the next spell of rain or snow. */
    val precipitation: String = run {
        val first = hours.indexOfFirst(ForecastSummary::isWet)
        if (first < 0) return@run ForecastSummary.precipitationSummary(hours, isEn)
        val spell = hours.drop(first).takeWhile(ForecastSummary::isWet)
        val end = hours.getOrNull(first + spell.size)?.timeLabel
        val time = when {
            first == 0 || end == null -> ForecastSummary.precipitationSummary(hours, isEn)
            else -> ForecastSummary.precipitationSummary(hours, isEn) + if (isEn) " to $end" else " до $end"
        }
        val chance = spell.maxOf { it.precipChance }
        listOfNotNull(
            time,
            ForecastSummary.amount(spell.sumOf { it.precipMm }, spell.sumOf { it.snowCm }, isEn).ifEmpty { null },
            if (isEn) "up to $chance%" else "до $chance%"
        ).joinToString(" · ")
    }

    private val precipitationMark: String
        get() = when (hours.firstOrNull(ForecastSummary::isWet)?.let { it.snowCm > it.precipMm }) {
            null -> "🌂"
            true -> "❄️"
            false -> "💧"
        }

    val precipitationLine: String get() = if (precipitation.isEmpty()) "" else "$precipitationMark $precipitation"

    /** One bar of text for every hour, on the same scale as the charts; empty when it stays dry. */
    val bars: String = if (hours.none(ForecastSummary::isWet)) "" else {
        ForecastSummary.barShares(hours.map(ForecastSummary::waterMm)).zip(hours) { share, hour ->
            when {
                !ForecastSummary.isWet(hour) -> DRY_BAR
                else -> WET_BARS[(share * WET_BARS.length).roundToInt().coerceIn(0, WET_BARS.lastIndex)]
            }
        }.joinToString("")
    }
    val barsFrom: String get() = hours.first().timeLabel
    val barsTo: String get() = hours.last().timeLabel

    /** A row for every third hour: time, sky, temperature and what falls until the next row. */
    val rows: List<String> = hours.drop(1).chunked(ROW_HOURS).filter { it.size == ROW_HOURS }.take(MAX_ROWS).map { part ->
        val wettest = part.maxBy(ForecastSummary::waterMm).takeIf(ForecastSummary::isWet)
        val icon = (wettest ?: part.first()).let { glyph(it.iconCode, part.first().isNight == true) }
        val amount = ForecastSummary.mainAmount(part.sumOf { it.precipMm }, part.sumOf { it.snowCm }, isEn)
        listOfNotNull(
            "${part.first().timeLabel}  $icon ${state.formatLiveStatusTemp(part.first().temp)}",
            amount.ifEmpty { null },
            part.maxOf { it.precipChance }.takeIf { it >= MIN_SHOWN_CHANCE }?.let { "$it%" }
        ).joinToString("  ·  ")
    }

    /** The indicators chosen in the settings. */
    val details: String = listOfNotNull(
        state.currentWindSpeed?.takeIf { state.liveStatusShowWind }?.let { speed ->
            val gusts = state.currentWindGusts?.takeIf { it > speed }
            (if (isEn) "wind " else "ветер ") + state.formatLiveStatusWind(speed, isEn) +
                gusts?.let { (if (isEn) ", gusts " else ", порывы ") + state.formatLiveStatusWind(it, isEn) }.orEmpty()
        },
        state.currentHumidity?.takeIf { state.liveStatusShowHumidity }?.let { (if (isEn) "humidity " else "влажность ") + "$it%" },
        state.currentPressure?.takeIf { state.liveStatusShowPressure }?.let { state.formatLiveStatusPressure(it, isEn) },
        state.currentUvIndex?.takeIf { state.liveStatusShowUv && it.roundToInt() > 0 }
            ?.let { (if (isEn) "UV " else "УФ ") + it.roundToInt() }
    ).joinToString(" · ").replaceFirstChar { it.titlecase(Locale.ROOT) }

    /** Left out when the forecast is from another day, because its "tomorrow" has come. */
    val tomorrow: String = state.days.getOrNull(1)?.takeIf { localDate(nowMillis) == localDate(state.updatedAtMillis) }?.let { day ->
        listOfNotNull(
            (if (isEn) "Tomorrow" else "Завтра") + "  ${glyph(day.dayIconCode, false)} " +
                "${state.formatLiveStatusTemp(day.tempMin)}…${state.formatLiveStatusTemp(day.tempMax)}",
            ForecastSummary.mainAmount(day.precipMm, day.snowCm, isEn).ifEmpty { null },
            day.precipChance.takeIf { it >= MIN_SHOWN_CHANCE }?.let { "$it%" }
        ).joinToString("  ·  ")
    }.orEmpty()

    val alert: String get() = state.alertMessage

    /** Sky whose silhouette is worth showing in the status bar. */
    val statusSky: Sky get() = ForecastSummary.sky(iconCode)

    private fun localDate(millis: Long): LocalDate {
        val zone = runCatching { ZoneId.of(state.locationTimezone.ifBlank { state.activeCity.timezone }) }.getOrElse { ZoneId.systemDefault() }
        return Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }

    /** Always one emoji wide, so that the rows line up. */
    private fun glyph(iconCode: Int, isNight: Boolean) = WeatherTimeUtils.weatherGlyph(iconCode, isNight).removePrefix("🌙☁️").ifEmpty { "☁️" }

    private companion object {
        const val HOUR_MILLIS = 3_600_000L
        const val ROW_HOURS = 3
        const val MAX_ROWS = 4
        const val MIN_SHOWN_CHANCE = 20
        const val DRY_BAR = '▁'
        const val WET_BARS = "▂▃▄▅▆▇█"
    }
}
