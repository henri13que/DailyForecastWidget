package com.example.wuwidget.v2

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.weatherDataStore
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

enum class ForecastViewModeV2 {
    FIVE_DAY,
    HOURLY
}

enum class WidgetTheme {
    DARK,
    LIGHT,
    TRANSPARENT,
    MATERIAL_YOU
}

enum class TempUnit {
    CELSIUS,
    FAHRENHEIT
}

enum class PressureUnit {
    MMHG,
    MBAR,
    HPA
}

enum class WindUnit {
    MS,
    KMH,
    KNOTS
}

data class CityItem(
    val name: String,
    val geocode: String,
    val timezone: String = "",
    /** Found with the location button; a new position replaces only this city. */
    val isGps: Boolean = false
) {
    /** The name is only the coordinates, because the place could not be named yet. */
    internal val hasPlaceholderName: Boolean
        get() = name.isBlank() || name == geocode || name == gpsPlaceholder(geocode)

    internal companion object {
        fun gpsPlaceholder(geocode: String) = "GPS ($geocode)"
    }
}

data class DailyWidgetStateV2(
    val cities: List<CityItem> = listOf(CityItem("Санкт-Петербург", "59.93,30.31", "Europe/Moscow")),
    val selectedCityIndex: Int = 0,
    val locationName: String = "",
    val apiKeyOverride: String = "",
    val updatedAt: String = "",
    /** 0 for forecasts saved by versions that did not store the date. */
    val updatedAtMillis: Long = 0L,
    val currentTemperature: Int? = null,
    val temperatureDeltaCelsius: Double? = null,
    val currentApparentTemperature: Int? = null,
    val currentUvIndex: Double? = null,
    val currentPressure: Double? = null,
    val currentHumidity: Int? = null,
    val currentPrecipitationRate: Double? = null,
    val currentIconCode: Int? = null,
    val sunriseTime: String = "",
    val sunsetTime: String = "",
    val isLoading: Boolean = false,
    val lastError: String = "",
    val alertMessage: String = "",
    val days: List<DayForecastItem> = emptyList(),
    val chartPoints: List<ForecastChartPoint> = emptyList(),
    val hourlyItems: List<HourForecastItem> = emptyList(),
    val viewMode: ForecastViewModeV2 = ForecastViewModeV2.FIVE_DAY,
    val updateIntervalMinutes: Int = 15,
    val appLanguage: String = "ru",
    val locationTimezone: String = "",
    val theme: WidgetTheme = WidgetTheme.DARK,
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val pressureUnit: PressureUnit = PressureUnit.MMHG,
    val windUnit: WindUnit = WindUnit.MS,
    val europeanAqi: Int? = null,
    val pm25: Double? = null,
    val pm10: Double? = null,
    val no2: Double? = null,
    val o3: Double? = null,
    val pollenAlder: Double? = null,
    val pollenBirch: Double? = null,
    val pollenGrass: Double? = null,
    val pollenMugwort: Double? = null,
    val pollenOlive: Double? = null,
    val pollenRagweed: Double? = null,
    val currentWindSpeed: Int? = null,
    val currentWindDirDeg: Int? = null,
    val currentWindGusts: Int? = null,
    val liveStatusEnabled: Boolean = true,
    val liveStatusTempUnit: TempUnit? = null,
    val liveStatusPressureUnit: PressureUnit? = null,
    val liveStatusWindUnit: WindUnit? = null,
    val liveStatusShowApparentTemp: Boolean = true,
    val liveStatusShowPressure: Boolean = true,
    val liveStatusShowHumidity: Boolean = true,
    val liveStatusShowUv: Boolean = true,
    val liveStatusShowWind: Boolean = true
) {
    val activeCity: CityItem
        get() = cities.getOrNull(selectedCityIndex) ?: cities.firstOrNull() ?: CityItem("Санкт-Петербург", "59.93,30.31", "Europe/Moscow")

    fun removeCity(index: Int): DailyWidgetStateV2 {
        if (cities.size <= 1 || index !in cities.indices) return this
        val remaining = cities.filterIndexed { i, _ -> i != index }
        val selected = selectedCityIndex.takeIf { it in cities.indices } ?: 0
        val nextIndex = if (index <= selected) (selected - 1).coerceAtLeast(0) else selected
        val city = remaining[nextIndex]
        return copy(
            cities = remaining,
            selectedCityIndex = nextIndex,
            locationName = city.name,
            locationTimezone = city.timezone
        )
    }

    /** Selects the current position. Saved cities are never overwritten, only the previous position is. */
    fun withGpsCity(name: String, geocode: String): DailyWidgetStateV2 {
        val existing = cities.indexOfFirst { it.geocode == geocode }
        val previousGps = cities.indexOfFirst { it.isGps }
        val gpsCity = CityItem(name, geocode, isGps = true)
        val (updated, selected) = when {
            existing >= 0 -> cities to existing
            previousGps >= 0 -> cities.mapIndexed { i, city -> if (i == previousGps) gpsCity else city } to previousGps
            else -> cities + gpsCity to cities.size
        }
        return copy(
            cities = updated,
            selectedCityIndex = selected,
            locationName = updated[selected].name,
            locationTimezone = updated[selected].timezone
        )
    }

    /** An update may come late by itself, so one missed update does not count yet. */
    internal val staleAfterMillis: Long
        get() = maxOf(updateIntervalMinutes + 60, 120) * 60_000L

    fun isStale(nowMillis: Long = System.currentTimeMillis()): Boolean =
        days.isNotEmpty() && nowMillis - updatedAtMillis >= staleAfterMillis

    /** Time of the last update; an old one has a date too, because the widget may not be redrawn for days. */
    fun updateLabel(nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (!isStale(nowMillis)) return updatedAt
        val time = if (updatedAtMillis == 0L) updatedAt else {
            DateTimeFormatter.ofPattern("dd.MM HH:mm").format(Instant.ofEpochMilli(updatedAtMillis).atZone(zone))
        }
        return (if (appLanguage == "en") "outdated, " else "устарело, ") + time
    }

    /**
     * Whether a widget should ask for the first forecast. After an error it must not: every failed update redraws the
     * widgets, so that would send requests without end. WorkManager retries by itself.
     */
    internal val needsFirstForecast: Boolean
        get() = days.isEmpty() && !isLoading && lastError.isBlank()

    internal fun matchesRequest(request: DailyWidgetStateV2): Boolean =
        activeCity.geocode == request.activeCity.geocode &&
            appLanguage == request.appLanguage && apiKeyOverride == request.apiKeyOverride

    // A single forecast is cached. Never display it under a different city's name.
    internal fun afterEdit(previous: DailyWidgetStateV2): DailyWidgetStateV2 {
        if (activeCity.geocode == previous.activeCity.geocode) return this
        return DailyWidgetStateV2(
            cities = cities,
            selectedCityIndex = selectedCityIndex,
            locationName = activeCity.name,
            locationTimezone = activeCity.timezone,
            apiKeyOverride = apiKeyOverride,
            viewMode = viewMode,
            updateIntervalMinutes = updateIntervalMinutes,
            appLanguage = appLanguage,
            theme = theme,
            tempUnit = tempUnit,
            pressureUnit = pressureUnit,
            windUnit = windUnit,
            liveStatusEnabled = liveStatusEnabled,
            liveStatusTempUnit = liveStatusTempUnit,
            liveStatusPressureUnit = liveStatusPressureUnit,
            liveStatusWindUnit = liveStatusWindUnit,
            liveStatusShowApparentTemp = liveStatusShowApparentTemp,
            liveStatusShowPressure = liveStatusShowPressure,
            liveStatusShowHumidity = liveStatusShowHumidity,
            liveStatusShowUv = liveStatusShowUv,
            liveStatusShowWind = liveStatusShowWind
        )
    }

    fun dailySummary(forLiveStatus: Boolean = false): String {
        val today = days.firstOrNull() ?: return ""
        val isEn = appLanguage == "en"
        fun temp(value: Int) = if (forLiveStatus) formatLiveStatusTemp(value) else formatTemp(value)
        val low = temp(today.tempMin)
        val high = temp(today.tempMax)
        val range = if (isEn) "Today’s low is $low and the high is $high." else "Сегодня от $low до $high."
        val chance = today.precipChance
        val details = when {
            chance >= 50 && today.isSnow -> if (isEn) "Snow is possible. Chance of precipitation is $chance%." else "Возможен снег. Вероятность осадков $chance%."
            chance >= 50 -> if (isEn) "Chance of precipitation is $chance%. Bring an umbrella." else "Вероятность осадков $chance%. Возьмите зонт."
            today.tempMin <= 0 -> if (isEn) "Dress warmly." else "Одевайтесь теплее."
            today.tempMax >= 28 -> if (isEn) "Stay hydrated." else "Не забывайте пить воду."
            else -> ""
        }
        val unit = if (forLiveStatus) liveStatusTempUnit ?: tempUnit else tempUnit
        val comparison = formatYesterdayComparison(temperatureDeltaCelsius, unit, isEn)
        return listOf(range, comparison, details).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun formatLiveStatusTemp(celsius: Int?, isEn: Boolean = false): String {
        if (celsius == null) return "--°"
        val effectiveUnit = liveStatusTempUnit ?: tempUnit
        val value = if (effectiveUnit == TempUnit.FAHRENHEIT) (celsius * 9.0 / 5.0 + 32.0).roundToInt() else celsius
        val unitStr = if (effectiveUnit == TempUnit.FAHRENHEIT) "°F" else "°"
        return "$value$unitStr"
    }

    fun formatLiveStatusPressure(pressureMb: Double?, isEn: Boolean = false): String {
        if (pressureMb == null) return ""
        val effectiveUnit = liveStatusPressureUnit ?: pressureUnit
        return when (effectiveUnit) {
            PressureUnit.MMHG -> "${(pressureMb * 0.750062).roundToInt()} ${if (isEn) "mmHg" else "мм рт. ст."}"
            PressureUnit.MBAR -> "${pressureMb.roundToInt()} ${if (isEn) "mb" else "мб"}"
            PressureUnit.HPA -> "${pressureMb.roundToInt()} ${if (isEn) "hPa" else "гПа"}"
        }
    }

    fun formatLiveStatusWind(speedKmh: Int?, isEn: Boolean = false): String {
        if (speedKmh == null) return ""
        val effectiveUnit = liveStatusWindUnit ?: windUnit
        val locale = if (isEn) java.util.Locale.US else java.util.Locale.getDefault()
        return when (effectiveUnit) {
            WindUnit.MS -> String.format(locale, if (isEn) "%.1f m/s" else "%.1f м/с", speedKmh / 3.6)
            WindUnit.KMH -> String.format(locale, if (isEn) "%d km/h" else "%d км/ч", speedKmh)
            WindUnit.KNOTS -> String.format(locale, if (isEn) "%.1f kn" else "%.1f уз", speedKmh / 1.852)
        }
    }

    fun formatTemp(celsius: Int?, isEn: Boolean = false): String {
        if (celsius == null) return "--°"
        val value = if (tempUnit == TempUnit.FAHRENHEIT) (celsius * 9.0 / 5.0 + 32.0).roundToInt() else celsius
        val unit = if (tempUnit == TempUnit.FAHRENHEIT) "°F" else "°"
        return "$value$unit"
    }

    fun formatPressure(pressureMb: Double?, isEn: Boolean = false): String {
        if (pressureMb == null) return ""
        return when (pressureUnit) {
            PressureUnit.MMHG -> "${(pressureMb * 0.750062).roundToInt()} ${if (isEn) "mmHg" else "мм рт. ст."}"
            PressureUnit.MBAR -> "${pressureMb.roundToInt()} ${if (isEn) "mb" else "мб"}"
            PressureUnit.HPA -> "${pressureMb.roundToInt()} ${if (isEn) "hPa" else "гПа"}"
        }
    }

    fun formatWind(speedKmh: Int, isEn: Boolean = false): String {
        val locale = if (isEn) java.util.Locale.US else java.util.Locale.getDefault()
        return when (windUnit) {
            WindUnit.MS -> String.format(locale, if (isEn) "%.1f m/s" else "%.1f м/с", speedKmh / 3.6)
            WindUnit.KMH -> String.format(locale, if (isEn) "%d km/h" else "%d км/ч", speedKmh)
            WindUnit.KNOTS -> String.format(locale, if (isEn) "%.1f kn" else "%.1f уз", speedKmh / 1.852)
        }
    }

    fun aqiLabel(isEn: Boolean = false): String {
        val aqi = europeanAqi ?: return if (isEn) "N/A" else "Нет данных"
        return when {
            aqi <= 20 -> if (isEn) "Good" else "Хорошее"
            aqi <= 40 -> if (isEn) "Fair" else "Удовл."
            aqi <= 60 -> if (isEn) "Moderate" else "Умеренное"
            aqi <= 80 -> if (isEn) "Poor" else "Плохое"
            else -> if (isEn) "Very Poor" else "Опасное"
        }
    }

    fun dominantPollen(isEn: Boolean = false): Pair<String, Double>? {
        val entries = listOfNotNull(
            pollenBirch?.let { (if (isEn) "Birch" else "Берёза") to it },
            pollenAlder?.let { (if (isEn) "Alder" else "Ольха") to it },
            pollenGrass?.let { (if (isEn) "Grass" else "Злаки") to it },
            pollenMugwort?.let { (if (isEn) "Mugwort" else "Полынь") to it },
            pollenOlive?.let { (if (isEn) "Olive" else "Олива") to it },
            pollenRagweed?.let { (if (isEn) "Ragweed" else "Амброзия") to it }
        )
        return entries.maxByOrNull { it.second }
    }

    fun pollenRiskLabel(value: Double?, isEn: Boolean = false): String {
        if (value == null) return if (isEn) "No data" else "Нет данных"
        return when {
            value < 1.0 -> if (isEn) "None" else "Отсутствует"
            value < 10.0 -> if (isEn) "Low" else "Низкий"
            value < 50.0 -> if (isEn) "Moderate" else "Средний"
            value < 200.0 -> if (isEn) "High" else "Высокий"
            else -> if (isEn) "Very High" else "Очень высокий"
        }
    }
}

internal object AlertCooldownPolicy {
    const val DEFAULT_COOLDOWN_MS: Long = 6L * 60L * 60L * 1000L // 6 hours
    private const val MAX_AGE_MS: Long = 48L * 60L * 60L * 1000L // 48 hours

    fun shouldNotify(
        history: Map<String, Long>,
        key: String,
        nowMillis: Long,
        cooldownMillis: Long = DEFAULT_COOLDOWN_MS
    ): Boolean {
        val lastSent = history[key] ?: return true
        return (nowMillis - lastSent) >= cooldownMillis
    }

    fun recordSent(
        history: Map<String, Long>,
        key: String,
        nowMillis: Long
    ): Map<String, Long> {
        val pruned = history.filterValues { (nowMillis - it) < MAX_AGE_MS }.toMutableMap()
        pruned[key] = nowMillis
        return pruned
    }
}

object WeatherStorageV2 {
    private val gson = Gson()
    private val KEY_STATE_V2_JSON = stringPreferencesKey("daily_state_v2_json")
    private val KEY_ALERT_COOLDOWNS_JSON = stringPreferencesKey("alert_cooldowns_v1_json")
    private val KEY_LAST_PREVIEW_SYNC_MS = androidx.datastore.preferences.core.longPreferencesKey("last_widget_preview_sync_ms")

    private fun decodeState(json: String?): DailyWidgetStateV2 {
        if (json.isNullOrBlank()) return DailyWidgetStateV2()
        return try {
            gson.fromJson(json, DailyWidgetStateV2::class.java) ?: DailyWidgetStateV2()
        } catch (_: Exception) {
            DailyWidgetStateV2()
        }
    }

    private fun decodeCooldowns(json: String?): Map<String, Long> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val type = object : com.google.gson.reflect.TypeToken<Map<String, Long>>() {}.type
            gson.fromJson<Map<String, Long>>(json, type) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    suspend fun tryAcquireAlertSlot(
        context: Context,
        alertKey: String,
        nowMillis: Long = System.currentTimeMillis(),
        cooldownMillis: Long = AlertCooldownPolicy.DEFAULT_COOLDOWN_MS
    ): Boolean {
        var allowed = false
        context.weatherDataStore.edit { prefs ->
            val current = decodeCooldowns(prefs[KEY_ALERT_COOLDOWNS_JSON])
            if (AlertCooldownPolicy.shouldNotify(current, alertKey, nowMillis, cooldownMillis)) {
                allowed = true
                val updated = AlertCooldownPolicy.recordSent(current, alertKey, nowMillis)
                prefs[KEY_ALERT_COOLDOWNS_JSON] = gson.toJson(updated)
            }
        }
        return allowed
    }

    suspend fun readLastPreviewSyncMs(context: Context): Long {
        val prefs = context.weatherDataStore.data.first()
        return prefs[KEY_LAST_PREVIEW_SYNC_MS] ?: 0L
    }

    suspend fun recordPreviewSyncMs(context: Context, timestampMillis: Long) {
        context.weatherDataStore.edit { prefs ->
            prefs[KEY_LAST_PREVIEW_SYNC_MS] = timestampMillis
        }
    }

    suspend fun saveState(context: Context, state: DailyWidgetStateV2) {
        context.weatherDataStore.edit { prefs ->
            prefs[KEY_STATE_V2_JSON] = gson.toJson(state)
        }
    }

    suspend fun updateState(
        context: Context,
        transform: (DailyWidgetStateV2) -> DailyWidgetStateV2
    ): DailyWidgetStateV2 = checkNotNull(editState(context, null, transform))

    suspend fun updateForecast(
        context: Context,
        request: DailyWidgetStateV2,
        transform: (DailyWidgetStateV2) -> DailyWidgetStateV2
    ): DailyWidgetStateV2? = editState(context, request, transform)

    private suspend fun editState(
        context: Context,
        request: DailyWidgetStateV2?,
        transform: (DailyWidgetStateV2) -> DailyWidgetStateV2
    ): DailyWidgetStateV2? {
        var updated: DailyWidgetStateV2? = null
        context.weatherDataStore.edit { prefs ->
            val current = decodeState(prefs[KEY_STATE_V2_JSON])
            // Check and commit in the same DataStore transaction.
            if (request != null && !current.matchesRequest(request)) return@edit
            updated = transform(current).afterEdit(current)
            prefs[KEY_STATE_V2_JSON] = gson.toJson(updated)
        }
        return updated
    }

    suspend fun readState(context: Context): DailyWidgetStateV2 {
        val prefs = context.weatherDataStore.data.first()
        return decodeState(prefs[KEY_STATE_V2_JSON])
    }

    fun observeState(context: Context): Flow<DailyWidgetStateV2> =
        context.weatherDataStore.data.map { prefs ->
            decodeState(prefs[KEY_STATE_V2_JSON])
        }
}
