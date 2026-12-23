package com.example.wuwidget.v2

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.wuwidget.BuildConfig
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.SlotForecast
import com.example.wuwidget.data.WeatherTimeUtils
import com.example.wuwidget.network.AuroraClient
import com.example.wuwidget.network.OpenMeteoAirQualityClient
import com.example.wuwidget.network.OpenMeteoClient
import com.example.wuwidget.network.OpenMeteoHourly
import com.example.wuwidget.network.OvationAuroraResponse
import com.example.wuwidget.network.WuClient
import com.example.wuwidget.network.getSettlementName
import com.example.wuwidget.v2.db.AppDatabase
import com.example.wuwidget.v2.db.WeatherHistoryEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import retrofit2.HttpException
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class WeatherSyncWorker(
    private val appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val initialState = WeatherStorageV2.readState(appContext)
        val isEn = initialState.appLanguage == "en"
        val apiKey = initialState.apiKeyOverride.ifBlank { BuildConfig.WU_API_KEY }.trim()
        val activeCity = initialState.activeCity
        val parts = activeCity.geocode.split(",")
        val latitude = parts.getOrNull(0)?.trim()?.toDoubleOrNull()
        val longitude = parts.getOrNull(1)?.trim()?.toDoubleOrNull()
        if (parts.size != 2 || latitude == null || longitude == null ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) {
            val err = if (isEn) "Invalid coordinates (format: lat,lon)" else "Некорректные координаты (нужно: lat,lon)"
            WeatherStorageV2.updateForecast(appContext, initialState) {
                it.copy(isLoading = false, lastError = err)
            } ?: return Result.success()
            updateWidgets()
            return Result.failure()
        }

        WeatherStorageV2.updateForecast(appContext, initialState) {
            it.copy(isLoading = true, lastError = "")
        } ?: return Result.success()

        return try {
            val apiLang = if (isEn) "en-US" else "ru-RU"
            val (response, airQualityResp, wuPointResp, wuAlertResp) = coroutineScope {
                val forecastDeferred = async { OpenMeteoClient.api.getForecast(latitude, longitude) }
                val airQualityDeferred = async {
                    try {
                        OpenMeteoAirQualityClient.api.getAirQuality(latitude, longitude)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                val wuPointDeferred = async {
                    if (apiKey.isBlank()) null else try {
                        WuClient.api.getLocationPoint(activeCity.geocode.trim(), apiKey = apiKey, language = apiLang)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                val wuAlertDeferred = async {
                    if (apiKey.isBlank()) null else try {
                        WuClient.api.getAlertsHeadliner(activeCity.geocode.trim(), apiKey = apiKey, language = apiLang)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                Quadruple(
                    forecastDeferred.await(),
                    airQualityDeferred.await(),
                    wuPointDeferred.await(),
                    wuAlertDeferred.await()
                )
            }

            val hourly = response.hourly
                ?: throw IOException(if (isEn) "Open-Meteo returned no hourly forecast" else "Open-Meteo не вернул почасовой прогноз")
            val daily = response.daily
                ?: throw IOException(if (isEn) "Open-Meteo returned no daily forecast" else "Open-Meteo не вернул суточный прогноз")
            if (hourly.time.isNullOrEmpty() || daily.time.isNullOrEmpty()) {
                throw IOException("Empty Open-Meteo forecast")
            }

            val airQuality = airQualityResp?.current
            val airQualityHourly = airQualityResp?.hourly

            val hourlyTimes = hourly.time.orEmpty()
            val hourlyIndicesByDate = hourlyTimes.indices.groupBy { hourlyTimes[it].take(10) }
            val dailyDates = daily.time.orEmpty().take(5)
            val dailyItems = dailyDates.mapIndexed { dayIndex, date ->
                val indices = hourlyIndicesByDate[date].orEmpty()
                val hourlyTemps = indices.mapNotNull { hourly.temperature?.getOrNull(it)?.roundToInt() }
                val maxTemp = daily.temperatureMax?.getOrNull(dayIndex)?.roundToInt()
                    ?: hourlyTemps.maxOrNull() ?: 0
                val minTemp = daily.temperatureMin?.getOrNull(dayIndex)?.roundToInt()
                    ?: hourlyTemps.minOrNull() ?: maxTemp
                val noonIndex = indices.minByOrNull { index ->
                    kotlin.math.abs((hourlyTimes[index].hourOrZero()) - 12)
                }
                val nightIndex = indices.minByOrNull { index ->
                    val hour = hourlyTimes[index].hourOrZero()
                    minOf(hour, 24 - hour)
                }
                val dayCode = daily.weatherCode?.getOrNull(dayIndex) ?: noonIndex?.let { hourly.weatherCode?.getOrNull(it) } ?: 3
                val nightCode = nightIndex?.let { hourly.weatherCode?.getOrNull(it) } ?: dayCode
                val dayChance = noonIndex?.let { hourly.precipitationProbability?.getOrNull(it)?.roundToInt() }
                val nightChance = nightIndex?.let { hourly.precipitationProbability?.getOrNull(it)?.roundToInt() }
                val maxChance = daily.precipitationProbabilityMax?.getOrNull(dayIndex)?.roundToInt()
                    ?: indices.mapNotNull { hourly.precipitationProbability?.getOrNull(it)?.roundToInt() }.maxOrNull()
                    ?: -1
                val rainFromHours = indices.sumOf { index ->
                    (hourly.rain?.getOrNull(index) ?: 0.0) + (hourly.showers?.getOrNull(index) ?: 0.0)
                }
                val rainDaily = daily.rainSum?.getOrNull(dayIndex)?.let { rain ->
                    rain + (daily.showersSum?.getOrNull(dayIndex) ?: 0.0)
                } ?: rainFromHours
                val snowDaily = daily.snowfallSum?.getOrNull(dayIndex)
                    ?: indices.sumOf { hourly.snowfall?.getOrNull(it) ?: 0.0 }
                val cloud = noonIndex?.let { hourly.cloudCover?.getOrNull(it)?.roundToInt() } ?: 0
                val daySlot = makeSlot(hourly, noonIndex, if (isEn) "DAY" else "ДН", maxTemp, dayChance, dayCode)
                val nightSlot = makeSlot(hourly, nightIndex, if (isEn) "NIGHT" else "НЧ", minTemp, nightChance, nightCode)
                val rain = rainDaily.coerceAtLeast(0.0)
                val snow = snowDaily.coerceAtLeast(0.0)
                val maxGust = indices.mapNotNull { hourly.windGusts?.getOrNull(it)?.roundToInt() }.maxOrNull()
                val header = if (dayIndex == 0) (if (isEn) "NOW" else "СЕЙЧАС") else formatDayLabel(date, isEn)
                DayForecastItem(
                    label = header,
                    tempMax = maxTemp,
                    tempMin = minTemp,
                    windSpeed = daySlot.windSpeed,
                    windDirDeg = daySlot.windDirDeg,
                    precipChance = maxChance,
                    precipAmountText = String.format(Locale.getDefault(), "%.1f mm · %.1f cm", rain, snow),
                    isSnow = snow > 0.05,
                    dayIconCode = daySlot.iconCode,
                    nightIconCode = nightSlot.iconCode,
                    cloudCover = cloud,
                    precipMm = rain,
                    snowCm = snow,
                    daySlot = daySlot,
                    nightSlot = nightSlot,
                    windGusts = maxGust
                )
            }

            val forecastZone = try {
                response.timezone?.let(ZoneId::of) ?: ZoneId.systemDefault()
            } catch (_: Exception) {
                ZoneId.systemDefault()
            }
            val nowAtLocation = LocalDateTime.now(forecastZone)
            val sunTimesByDate = daily.time.orEmpty().mapIndexedNotNull { idx, date ->
                val sr = daily.sunrise?.getOrNull(idx)?.substringAfter("T", "")?.take(5).orEmpty()
                val ss = daily.sunset?.getOrNull(idx)?.substringAfter("T", "")?.take(5).orEmpty()
                if (date.isNotBlank() && sr.isNotBlank() && ss.isNotBlank()) {
                    date to (sr to ss)
                } else null
            }.toMap()
            val fallbackSunrise = daily.sunrise?.firstOrNull()?.substringAfter("T", "")?.take(5) ?: ""
            val fallbackSunset = daily.sunset?.firstOrNull()?.substringAfter("T", "")?.take(5) ?: ""
            val (todaySunrise, todaySunset) = sunTimesByDate[nowAtLocation.toLocalDate().toString()]
                ?: (fallbackSunrise to fallbackSunset)

            val currentHour = nowAtLocation.withMinute(0).withSecond(0).withNano(0)
            val rangeStart = if (nowAtLocation.isAfter(currentHour)) {
                currentHour.plusHours(1)
            } else {
                currentHour
            }
            val rangeEnd = rangeStart.plusHours(24)

            val hourlyItems = hourlyTimes.indices.mapNotNull { index ->
                val timestamp = hourlyTimes[index]
                val forecastTime = try {
                    LocalDateTime.parse(timestamp)
                } catch (_: Exception) {
                    return@mapNotNull null
                }
                if (forecastTime.isBefore(rangeStart) || !forecastTime.isBefore(rangeEnd)) {
                    return@mapNotNull null
                }
                val hour = hourly.temperature?.getOrNull(index)?.roundToInt() ?: 0
                val rain = ((hourly.rain?.getOrNull(index) ?: 0.0) +
                    (hourly.showers?.getOrNull(index) ?: 0.0)).coerceAtLeast(0.0)
                val snow = (hourly.snowfall?.getOrNull(index) ?: 0.0).coerceAtLeast(0.0)
                val wmoCode = hourly.weatherCode?.getOrNull(index) ?: 3
                val date = timestamp.take(10)
                val (daySunrise, daySunset) = sunTimesByDate[date] ?: (todaySunrise to todaySunset)
                val isHourNight = WeatherTimeUtils.isNightAtTime(
                    hour = forecastTime.hour,
                    minute = forecastTime.minute,
                    sunrise = daySunrise,
                    sunset = daySunset
                )
                HourForecastItem(
                    timeLabel = timestamp.substringAfter("T", "00:00").take(5),
                    temp = hour,
                    windSpeed = hourly.windSpeed?.getOrNull(index)?.roundToInt() ?: 0,
                    windDirDeg = hourly.windDirection?.getOrNull(index)?.roundToInt() ?: 0,
                    precipChance = hourly.precipitationProbability?.getOrNull(index)?.roundToInt()?.coerceIn(0, 100) ?: 0,
                    precipAmountText = if (snow > 0.05) {
                        String.format(Locale.getDefault(), "%.1f cm", snow)
                    } else {
                        String.format(Locale.getDefault(), "%.1f mm", rain)
                    },
                    isSnow = snow > 0.05,
                    iconCode = wmoToWuIcon(wmoCode),
                    cloudCover = hourly.cloudCover?.getOrNull(index)?.roundToInt() ?: 0,
                    precipMm = rain,
                    snowCm = snow,
                    isNight = isHourNight,
                    windGusts = hourly.windGusts?.getOrNull(index)?.roundToInt()
                )
            }

            val chartPoints = mutableListOf<ForecastChartPoint>()
            dailyDates.forEachIndexed { dayIndex, date ->
                val (daySunrise, daySunset) = sunTimesByDate[date] ?: (todaySunrise to todaySunset)
                hourlyIndicesByDate[date].orEmpty()
                    .forEach { index ->
                        val time = hourlyTimes[index]
                        val hour = time.hourOrZero()
                        chartPoints += ForecastChartPoint(
                            dayIndex = dayIndex,
                            hour = hour,
                            timeLabel = time.substringAfter("T", "00:00").take(5),
                            temperature = hourly.temperature?.getOrNull(index)?.roundToInt()
                                ?: dailyItems[dayIndex].let { if (hour in 7..18) it.tempMax else it.tempMin },
                            precipChance = hourly.precipitationProbability?.getOrNull(index)?.roundToInt()?.coerceIn(0, 100) ?: 0,
                            isNight = WeatherTimeUtils.isNightAtTime(hour, 0, daySunrise, daySunset),
                            precipMm = ((hourly.rain?.getOrNull(index) ?: 0.0) +
                                (hourly.showers?.getOrNull(index) ?: 0.0)).coerceAtLeast(0.0),
                            snowCm = (hourly.snowfall?.getOrNull(index) ?: 0.0).coerceAtLeast(0.0)
                        )
                    }
            }

            val resolvedName = wuPointResp?.getSettlementName()?.takeIf { it.isNotBlank() } ?: activeCity.name
            val alertMessage = wuAlertResp?.alerts?.firstOrNull()?.let {
                it.headlineText ?: it.eventDescription
            }?.takeIf { it.isNotBlank() }.orEmpty()

            val currentApparent = response.current?.apparentTemperature?.roundToInt()
            val currentHum = response.current?.humidity
            val currentPress = response.current?.pressure

            val nowLocationHourStr = currentHour.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH", Locale.ROOT))
            val currentHourIndex = hourlyTimes.indexOfFirst { it.startsWith(nowLocationHourStr) }
            val currentUv = hourly.uvIndex?.getOrNull(currentHourIndex)
            val currentPrecipRate = ((hourly.rain?.getOrNull(currentHourIndex) ?: 0.0) + (hourly.showers?.getOrNull(currentHourIndex) ?: 0.0)).coerceAtLeast(0.0)

            var auroraAlert = ""
            var auroraProb = 0
            if (WeatherTimeUtils.isNightNow(todaySunrise, todaySunset, response.timezone.orEmpty())) {
                try {
                    val auroraResp = AuroraClient.api.getAuroraForecast()
                    val prob = getAuroraProbability(latitude, longitude, auroraResp)
                    if (prob >= 90) {
                        auroraProb = prob
                        auroraAlert = if (isEn) "🟢 Aurora probability $prob%!" else "🟢 Вероятность сияния $prob%!"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }

            var hasSharpPressureDrop = false
            var pressureDropMb = 0.0
            var severeAlertCategory: String? = null
            val smartAlert = when {
                auroraAlert.isNotBlank() -> auroraAlert
                alertMessage.isNotBlank() -> {
                    severeAlertCategory = "wu_alert"
                    alertMessage
                }
                else -> {
                    val maxWindNow = hourly.windSpeed?.getOrNull(currentHourIndex) ?: 0.0
                    val maxRainNow = (hourly.rain?.getOrNull(currentHourIndex) ?: 0.0) + (hourly.showers?.getOrNull(currentHourIndex) ?: 0.0)
                    val maxSnowNow = hourly.snowfall?.getOrNull(currentHourIndex) ?: 0.0
                    val currentWmo = hourly.weatherCode?.getOrNull(currentHourIndex) ?: 0
                    val totalRainToday = daily.rainSum?.firstOrNull() ?: 0.0
                    val currentTempVal = response.current?.temperature ?: 0.0

                    val basePressure = currentPress ?: hourly.pressure?.getOrNull(currentHourIndex)
                    val minPressure6h = if (currentHourIndex in 0 until hourlyTimes.lastIndex) {
                        (currentHourIndex + 1..minOf(currentHourIndex + 6, hourlyTimes.lastIndex))
                            .mapNotNull { hourly.pressure?.getOrNull(it) }
                            .minOrNull()
                    } else null
                    val minPressure12h = if (currentHourIndex in 0 until hourlyTimes.lastIndex) {
                        (currentHourIndex + 1..minOf(currentHourIndex + 12, hourlyTimes.lastIndex))
                            .mapNotNull { hourly.pressure?.getOrNull(it) }
                            .minOrNull()
                    } else null
                    val drop6h = if (basePressure != null && minPressure6h != null) basePressure - minPressure6h else 0.0
                    val drop12h = if (basePressure != null && minPressure12h != null) basePressure - minPressure12h else 0.0
                    pressureDropMb = maxOf(drop6h, drop12h)
                    hasSharpPressureDrop = drop6h >= 5.0 || drop12h >= 8.0
                    val dropFormatted = WeatherNotificationManager.formatPressureDrop(
                        pressureDropMb,
                        initialState.pressureUnit,
                        isEn
                    )

                    when {
                        maxWindNow > 90.0 -> {
                            severeAlertCategory = "hurricane_wind"
                            if (isEn) "🌪 Hurricane wind (${maxWindNow.roundToInt()} km/h)" else "🌪 Ураганный ветер (${maxWindNow.roundToInt()} км/ч)"
                        }
                        currentWmo in listOf(95, 96, 99) -> {
                            severeAlertCategory = "thunderstorm"
                            if (isEn) "⚡ Thunderstorm and storm" else "⚡ Гроза и шторм"
                        }
                        currentWmo in listOf(56, 57, 66, 67) -> {
                            severeAlertCategory = "freezing_rain"
                            if (isEn) "⚠️ Freezing rain / Ice" else "⚠️ Ледяной дождь / гололед"
                        }
                        maxWindNow > 60.0 -> {
                            severeAlertCategory = "storm_wind"
                            if (isEn) "⚠️ Stormy wind (${maxWindNow.roundToInt()} km/h)" else "⚠️ Штормовой ветер (${maxWindNow.roundToInt()} км/ч)"
                        }
                        (maxSnowNow > 0.1 || currentWmo in listOf(71, 73, 75, 77, 85, 86)) && maxWindNow > 40.0 -> {
                            severeAlertCategory = "blizzard"
                            if (isEn) "❄️ Blizzard and stormy wind" else "❄️ Метель и штормовой ветер"
                        }
                        maxSnowNow > 1.0 || currentWmo in listOf(75, 86) -> {
                            severeAlertCategory = "heavy_snow"
                            if (isEn) "❄️ Heavy snowfall" else "❄️ Сильный снегопад"
                        }
                        maxRainNow > 10.0 || totalRainToday > 50.0 -> {
                            severeAlertCategory = "heavy_rain"
                            if (isEn) "🌧 Heavy rain / Flood risk" else "🌧 Угроза подтопления / ливень"
                        }
                        hasSharpPressureDrop -> if (isEn) "📉 Sharp pressure drop (-$dropFormatted)" else "📉 Резкое падение давления (-$dropFormatted)"
                        currentWmo in listOf(45, 48) -> if (isEn) "🌫 Dense fog" else "🌫 Густой туман"
                        currentTempVal >= 35.0 -> {
                            severeAlertCategory = "extreme_heat"
                            if (isEn) "🔥 Extreme heat (${currentTempVal.roundToInt()}°)" else "🔥 Аномальная жара (${currentTempVal.roundToInt()}°)"
                        }
                        currentTempVal <= -25.0 -> {
                            severeAlertCategory = "severe_frost"
                            if (isEn) "🧊 Severe frost (${currentTempVal.roundToInt()}°)" else "🧊 Сильный мороз (${currentTempVal.roundToInt()}°)"
                        }
                        currentUv != null && currentUv > 7.0 -> if (isEn) "☀️ High UV index (${currentUv.toInt()})" else "☀️ Высокий УФ-индекс (${currentUv.toInt()})"
                        else -> ""
                    }
                }
            }

            val aqHourIndex = airQualityHourly?.time?.indexOfFirst { it.startsWith(nowLocationHourStr) }
                ?.takeIf { it >= 0 }
            val alderPollen = airQuality?.alderPollen ?: aqHourIndex?.let { airQualityHourly.alderPollen?.getOrNull(it) }
            val birchPollen = airQuality?.birchPollen ?: aqHourIndex?.let { airQualityHourly.birchPollen?.getOrNull(it) }
            val grassPollen = airQuality?.grassPollen ?: aqHourIndex?.let { airQualityHourly.grassPollen?.getOrNull(it) }
            val mugwortPollen = airQuality?.mugwortPollen ?: aqHourIndex?.let { airQualityHourly.mugwortPollen?.getOrNull(it) }
            val olivePollen = airQuality?.olivePollen ?: aqHourIndex?.let { airQualityHourly.olivePollen?.getOrNull(it) }
            val ragweedPollen = airQuality?.ragweedPollen ?: aqHourIndex?.let { airQualityHourly.ragweedPollen?.getOrNull(it) }

            val currentWindSpeed = hourly.windSpeed?.getOrNull(currentHourIndex)?.roundToInt()
            val currentWindDirDeg = hourly.windDirection?.getOrNull(currentHourIndex)?.roundToInt()
            val currentWindGusts = hourly.windGusts?.getOrNull(currentHourIndex)?.roundToInt()

            val updated = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            val temperatureDelta = response.current?.temperature?.let { temperature ->
                recordAndCompare(
                    WeatherHistoryEntity(
                        cityGeocode = activeCity.geocode,
                        timestampMillis = System.currentTimeMillis(),
                        temperature = temperature,
                        apparentTemperature = response.current.apparentTemperature,
                        pressureMb = currentPress,
                        humidity = currentHum,
                        weatherCode = response.current.weatherCode
                    ),
                    forecastZone
                )
            }

            val saved = WeatherStorageV2.updateForecast(appContext, initialState) { state ->
                val updatedCities = state.cities.toMutableList()
                if (state.selectedCityIndex in updatedCities.indices) {
                    updatedCities[state.selectedCityIndex] = updatedCities[state.selectedCityIndex].copy(
                        name = resolvedName,
                        timezone = response.timezone.orEmpty()
                    )
                }
                state.copy(
                    cities = updatedCities,
                    locationName = resolvedName,
                    locationTimezone = response.timezone.orEmpty(),
                    updatedAt = updated,
                    currentTemperature = response.current?.temperature?.roundToInt(),
                    temperatureDeltaCelsius = temperatureDelta,
                    currentApparentTemperature = currentApparent,
                    currentUvIndex = currentUv,
                    currentPressure = currentPress,
                    currentHumidity = currentHum,
                    currentPrecipitationRate = currentPrecipRate,
                    currentIconCode = response.current?.weatherCode?.let(::wmoToWuIcon),
                    sunriseTime = todaySunrise,
                    sunsetTime = todaySunset,
                    days = dailyItems,
                    chartPoints = chartPoints,
                    hourlyItems = hourlyItems,
                    alertMessage = smartAlert,
                    europeanAqi = airQuality?.europeanAqi?.roundToInt(),
                    pm25 = airQuality?.pm25,
                    pm10 = airQuality?.pm10,
                    no2 = airQuality?.nitrogenDioxide,
                    o3 = airQuality?.ozone,
                    pollenAlder = alderPollen,
                    pollenBirch = birchPollen,
                    pollenGrass = grassPollen,
                    pollenMugwort = mugwortPollen,
                    pollenOlive = olivePollen,
                    pollenRagweed = ragweedPollen,
                    currentWindSpeed = currentWindSpeed,
                    currentWindDirDeg = currentWindDirDeg,
                    currentWindGusts = currentWindGusts,
                    isLoading = false,
                    lastError = ""
                )
            } ?: return Result.success()

            WeatherNotificationManager.updateLiveStatus(appContext, saved)

            if (hasSharpPressureDrop &&
                WeatherStorageV2.tryAcquireAlertSlot(appContext, "${activeCity.geocode}:pressure")
            ) {
                WeatherNotificationManager.showPressureDropAlert(
                    context = appContext,
                    cityName = resolvedName,
                    pressureDiffMb = pressureDropMb,
                    isEn = isEn,
                    pressureUnit = saved.pressureUnit
                )
            }

            if (auroraProb >= 90 &&
                WeatherStorageV2.tryAcquireAlertSlot(appContext, "${activeCity.geocode}:aurora")
            ) {
                WeatherNotificationManager.showAuroraAlert(appContext, resolvedName, auroraProb, isEn)
            }

            if (severeAlertCategory != null && smartAlert.isNotBlank() &&
                WeatherStorageV2.tryAcquireAlertSlot(appContext, "${activeCity.geocode}:severe:$severeAlertCategory")
            ) {
                WeatherNotificationManager.showSevereWeatherAlert(appContext, resolvedName, smartAlert, isEn)
            }

            updateWidgets()
            WidgetPreviewManager.refreshPreviewsIfNeeded(appContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            val message = if (isEn) "Open-Meteo: server error (${e.code()})" else "Open-Meteo: ошибка сервера (${e.code()})"
            WeatherStorageV2.updateForecast(appContext, initialState) {
                it.copy(isLoading = false, lastError = message)
            } ?: return Result.success()
            updateWidgets()
            if (e.code() == 429 || e.code() >= 500) Result.retry() else Result.failure()
        } catch (_: IOException) {
            val err = if (isEn) "No network or Open-Meteo timeout" else "Нет сети или таймаут Open-Meteo"
            WeatherStorageV2.updateForecast(appContext, initialState) {
                it.copy(isLoading = false, lastError = err)
            } ?: return Result.success()
            updateWidgets()
            Result.retry()
        } catch (e: Exception) {
            val err = if (isEn) "Forecast error: ${e.localizedMessage ?: e.javaClass.simpleName}" else "Ошибка прогноза: ${e.localizedMessage ?: e.javaClass.simpleName}"
            WeatherStorageV2.updateForecast(appContext, initialState) {
                it.copy(isLoading = false, lastError = err)
            } ?: return Result.success()
            updateWidgets()
            Result.retry()
        }
    }

    private suspend fun recordAndCompare(observation: WeatherHistoryEntity, zone: ZoneId): Double? {
        return try {
            val dao = AppDatabase.getInstance(appContext).weatherDao()
            dao.pruneOldHistory(observation.timestampMillis - TimeUnit.DAYS.toMillis(14))
            dao.insertHistory(observation)
            val target = yesterdayAtSameLocalTime(observation.timestampMillis, zone)
            val tolerance = TimeUnit.HOURS.toMillis(1)
            val yesterday = dao.getClosestHistory(
                observation.cityGeocode, target, target - tolerance, target + tolerance
            )
            yesterday?.let { observation.temperature - it.temperature }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WeatherSyncWorker", "Weather history unavailable", e)
            null
        }
    }

    private fun makeSlot(
        hourly: OpenMeteoHourly,
        index: Int?,
        label: String,
        fallbackTemp: Int,
        chance: Int?,
        wmoCode: Int
    ): SlotForecast {
        val i = index
        return SlotForecast(
            periodLabel = label,
            temp = i?.let { hourly.temperature?.getOrNull(it)?.roundToInt() } ?: fallbackTemp,
            windSpeed = i?.let { hourly.windSpeed?.getOrNull(it)?.roundToInt() } ?: 0,
            windDirDeg = i?.let { hourly.windDirection?.getOrNull(it)?.roundToInt() } ?: 0,
            precipChance = chance?.coerceIn(0, 100) ?: -1,
            cloudCover = i?.let { hourly.cloudCover?.getOrNull(it)?.roundToInt() } ?: 0,
            iconCode = wmoToWuIcon(wmoCode)
        )
    }

    private fun formatDayLabel(dateStr: String, isEn: Boolean): String {
        return try {
            val localDate = java.time.LocalDate.parse(dateStr)
            val formatter = java.time.format.DateTimeFormatter.ofPattern("EEE", if (isEn) Locale.US else Locale.forLanguageTag("ru"))
            localDate.format(formatter).replaceFirstChar { it.uppercase() }
        } catch (_: Exception) {
            dateStr.takeLast(5)
        }
    }

    private fun String.hourOrZero(): Int {
        return try {
            this.substringAfter("T", "00:00").substringBefore(":").toInt()
        } catch (_: Exception) {
            0
        }
    }

    private fun getAuroraProbability(lat: Double, lon: Double, response: OvationAuroraResponse?): Int {
        val coords = response?.coordinates ?: return 0
        val targetLon = if (lon < 0) lon + 360.0 else lon
        var closestProb = 0.0
        var minDist = Double.MAX_VALUE
        for (entry in coords) {
            if (entry.size >= 3) {
                val cLon = entry[0]
                val cLat = entry[1]
                val prob = entry[2]
                val dist = kotlin.math.abs(cLat - lat) + kotlin.math.abs(cLon - targetLon)
                if (dist < minDist) {
                    minDist = dist
                    closestProb = prob
                }
            }
        }
        return kotlin.math.round(closestProb).toInt()
    }

    private fun wmoToWuIcon(wmo: Int): Int = when (wmo) {
        0 -> 32
        1, 2 -> 30
        3 -> 26
        45, 48 -> 20
        51, 53, 55, 56, 57 -> 11
        61, 63, 65, 66, 67, 80, 81, 82 -> 12
        71, 73, 75, 77, 85, 86 -> 16
        95, 96, 99 -> 4
        else -> 26
    }

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private suspend fun updateWidgets() {
        WidgetUpdater.updateAll(appContext)
    }

    companion object {
        fun enqueueImmediate(context: Context) {
            val request = OneTimeWorkRequestBuilder<WeatherSyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "WeatherSyncWorkV2_Immediate",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun schedulePeriodic(
            context: Context,
            intervalMinutes: Long = 15,
            policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE
        ) {
            val periodic = PeriodicWorkRequestBuilder<WeatherSyncWorker>(
                intervalMinutes.coerceAtLeast(15), TimeUnit.MINUTES
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "WeatherSyncWorkV2_Periodic",
                policy,
                periodic
            )
        }
    }
}
