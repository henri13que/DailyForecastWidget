package com.example.wuwidget.v2

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.wuwidget.R
import com.example.wuwidget.cover.WeatherCoverActivity
import com.example.wuwidget.data.WeatherTimeUtils
import java.time.LocalTime
import java.util.Locale
import kotlin.math.roundToInt

object WeatherNotificationManager {
    private const val TAG = "WeatherNotifManager"

    private const val CHANNEL_LIVE_STATUS = "wu_live_status_channel"
    private const val CHANNEL_ALERTS = "wu_alerts_channel"
    private const val CHANNEL_PRECIPITATION = "wu_precipitation_channel"
    private const val LEGACY_CHANNEL_DIGEST = "wu_digest_channel"

    private const val NOTIF_ID_LIVE_STATUS = 1001
    private const val NOTIF_ID_PRESSURE_ALERT = 1002
    private const val NOTIF_ID_AURORA_ALERT = 1003
    private const val NOTIF_ID_SEVERE_ALERT = 1004
    private const val NOTIF_ID_PRECIPITATION = 1005

    private const val REQ_CODE_LIVE_OPEN = 101
    private const val REQ_CODE_PRESSURE_OPEN = 102
    private const val REQ_CODE_AURORA_OPEN = 103
    private const val REQ_CODE_SEVERE_OPEN = 104
    private const val REQ_CODE_PRECIPITATION_OPEN = 105
    private const val REQ_CODE_ACTION_REFRESH = 201
    private const val REQ_CODE_ACTION_NEXT_CITY = 202

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            // Clean up legacy unused digest channel so system settings remain tidy.
            manager.deleteNotificationChannel(LEGACY_CHANNEL_DIGEST)

            // IMPORTANCE_LOW (non-MIN) is silent yet eligible for Android 16/17 Live Updates promotion.
            val liveStatusChannel = NotificationChannel(
                CHANNEL_LIVE_STATUS,
                "Live Status (Текущая погода)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Постоянное уведомление о погоде в статус-баре и Live Updates"
                setShowBadge(false)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "Smart Alerts (Экстренные предупреждения)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Оповещения при резком падении давления, шторме и северном сиянии"
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            // Separate from the storm warnings, so that rain notices can be turned off on their own.
            val precipitationChannel = NotificationChannel(
                CHANNEL_PRECIPITATION,
                "Rain Soon (Скоро осадки)",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Сообщает о дожде или снеге за несколько часов до начала"
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            manager.createNotificationChannel(liveStatusChannel)
            manager.createNotificationChannel(precipitationChannel)
            manager.createNotificationChannel(alertsChannel)
        }
    }

    /**
     * Checks whether the app can post Android 16/17 Promoted Ongoing Notifications (Live Updates).
     */
    fun canPostPromotedNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        return try {
            NotificationManagerCompat.from(context).canPostPromotedNotifications()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Opens Android 16/17 Live Updates promotion settings (or standard notification settings on older OS).
     */
    fun createPromotionSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        }
    }

    internal fun buildShortCriticalText(state: DailyWidgetStateV2): String? {
        val temp = state.currentTemperature ?: return null
        val effectiveUnit = state.liveStatusTempUnit ?: state.tempUnit
        val displayVal = if (effectiveUnit == TempUnit.FAHRENHEIT) {
            (temp * 9.0 / 5.0 + 32.0).roundToInt()
        } else {
            temp
        }
        val sign = if (displayVal > 0 && effectiveUnit == TempUnit.CELSIUS) "+" else ""
        val suffix = if (effectiveUnit == TempUnit.FAHRENHEIT) "°F" else "°"
        return "$sign$displayVal$suffix"
    }

    internal fun temperatureSemanticStyle(celsius: Int): Int = when {
        celsius >= 35 || celsius <= -25 -> NotificationCompat.SEMANTIC_STYLE_DANGER
        celsius >= 30 || celsius <= -15 -> NotificationCompat.SEMANTIC_STYLE_CAUTION
        celsius <= 0 -> NotificationCompat.SEMANTIC_STYLE_INFO
        else -> NotificationCompat.SEMANTIC_STYLE_SAFE
    }

    internal fun formatPressureDrop(
        pressureDiffMb: Double,
        unit: PressureUnit,
        isEn: Boolean
    ): String {
        val locale = if (isEn) Locale.US else Locale.getDefault()
        return when (unit) {
            PressureUnit.MMHG -> {
                val mmhg = pressureDiffMb * 0.750062
                String.format(locale, "%.1f %s", mmhg, if (isEn) "mmHg" else "мм рт. ст.")
            }
            PressureUnit.HPA -> String.format(locale, "%.1f %s", pressureDiffMb, if (isEn) "hPa" else "гПа")
            PressureUnit.MBAR -> String.format(locale, "%.1f %s", pressureDiffMb, if (isEn) "mb" else "мбар")
        }
    }

    /**
     * Builds Android 17 (API 37) MetricStyle displaying up to 3 structured live metrics
     * with semantic coloring and critical metric designation for status bar chip / lock screen / AOD.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun buildMetricStyle(
        state: DailyWidgetStateV2,
        cityName: String,
        isEn: Boolean
    ): NotificationCompat.MetricStyle? {
        val metrics = mutableListOf<NotificationCompat.Metric>()
        val effectiveTempUnit = state.liveStatusTempUnit ?: state.tempUnit

        // Metric 0 (Critical): Current temperature
        val currentTemp = state.currentTemperature
        if (currentTemp != null) {
            val displayTemp = if (effectiveTempUnit == TempUnit.FAHRENHEIT) {
                (currentTemp * 9.0 / 5.0 + 32.0).roundToInt()
            } else {
                currentTemp
            }
            val unitSymbol = if (effectiveTempUnit == TempUnit.FAHRENHEIT) "°F" else "°C"
            val label = cityName.trim().ifBlank { if (isEn) "Temp" else "Темп." }.take(10)
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(displayTemp, unitSymbol),
                label,
                temperatureSemanticStyle(currentTemp)
            )
        }

        // Add up to 2 secondary enabled indicators (Android 17 MetricStyle displays max 3 metrics; labels <= 10 chars).
        if (metrics.size < 3 && state.liveStatusShowWind && state.currentWindSpeed != null) {
            val speedKmh = state.currentWindSpeed
            val effectiveWindUnit = state.liveStatusWindUnit ?: state.windUnit
            val windValue: NotificationCompat.Metric.MetricValue = when (effectiveWindUnit) {
                WindUnit.MS -> NotificationCompat.Metric.FixedFloat(
                    (speedKmh / 3.6).toFloat(),
                    if (isEn) "m/s" else "м/с",
                    1,
                    1
                )
                WindUnit.KMH -> NotificationCompat.Metric.FixedInt(
                    speedKmh,
                    if (isEn) "km/h" else "км/ч"
                )
                WindUnit.KNOTS -> NotificationCompat.Metric.FixedFloat(
                    (speedKmh / 1.852).toFloat(),
                    if (isEn) "kn" else "уз",
                    1,
                    1
                )
            }
            val windStyle = when {
                speedKmh >= 60 -> NotificationCompat.SEMANTIC_STYLE_DANGER
                speedKmh >= 36 -> NotificationCompat.SEMANTIC_STYLE_CAUTION
                else -> NotificationCompat.SEMANTIC_STYLE_UNSPECIFIED
            }
            metrics += NotificationCompat.Metric(
                windValue,
                if (isEn) "Wind" else "Ветер",
                windStyle
            )
        }

        if (metrics.size < 3 && state.liveStatusShowHumidity && state.currentHumidity != null) {
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(state.currentHumidity, "%"),
                if (isEn) "Humidity" else "Влажн.",
                NotificationCompat.SEMANTIC_STYLE_INFO
            )
        }

        if (metrics.size < 3 && state.liveStatusShowPressure && state.currentPressure != null) {
            val effectivePressUnit = state.liveStatusPressureUnit ?: state.pressureUnit
            val (pressVal, pressUnit) = when (effectivePressUnit) {
                PressureUnit.MMHG -> (state.currentPressure * 0.750062).roundToInt() to (if (isEn) "mmHg" else "мм")
                PressureUnit.MBAR -> state.currentPressure.roundToInt() to (if (isEn) "mb" else "мб")
                PressureUnit.HPA -> state.currentPressure.roundToInt() to (if (isEn) "hPa" else "гПа")
            }
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(pressVal, pressUnit),
                if (isEn) "Pressure" else "Давлен.",
                NotificationCompat.SEMANTIC_STYLE_UNSPECIFIED
            )
        }

        if (metrics.size < 3 && state.liveStatusShowUv && state.currentUvIndex != null) {
            val uv = state.currentUvIndex.roundToInt()
            val uvStyle = when {
                uv >= 8 -> NotificationCompat.SEMANTIC_STYLE_DANGER
                uv >= 6 -> NotificationCompat.SEMANTIC_STYLE_CAUTION
                uv <= 2 -> NotificationCompat.SEMANTIC_STYLE_SAFE
                else -> NotificationCompat.SEMANTIC_STYLE_INFO
            }
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(uv),
                if (isEn) "UV Index" else "УФ-индекс",
                uvStyle
            )
        }

        if (metrics.size < 3 && state.liveStatusShowApparentTemp &&
            state.currentApparentTemperature != null &&
            state.currentApparentTemperature != state.currentTemperature
        ) {
            val displayApparent = if (effectiveTempUnit == TempUnit.FAHRENHEIT) {
                (state.currentApparentTemperature * 9.0 / 5.0 + 32.0).roundToInt()
            } else {
                state.currentApparentTemperature
            }
            val unitSymbol = if (effectiveTempUnit == TempUnit.FAHRENHEIT) "°F" else "°C"
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(displayApparent, unitSymbol),
                if (isEn) "Feels" else "Ощущ.",
                NotificationCompat.SEMANTIC_STYLE_UNSPECIFIED
            )
        }

        if (metrics.size < 3 && state.europeanAqi != null) {
            val aqi = state.europeanAqi
            val aqiStyle = when {
                aqi <= 20 -> NotificationCompat.SEMANTIC_STYLE_SAFE
                aqi <= 40 -> NotificationCompat.SEMANTIC_STYLE_INFO
                aqi <= 60 -> NotificationCompat.SEMANTIC_STYLE_CAUTION
                else -> NotificationCompat.SEMANTIC_STYLE_DANGER
            }
            metrics += NotificationCompat.Metric(
                NotificationCompat.Metric.FixedInt(aqi),
                "AQI",
                aqiStyle
            )
        }

        if (metrics.isEmpty()) return null

        val style = NotificationCompat.MetricStyle()
        metrics.take(3).forEach { style.addMetric(it) }
        style.setCriticalMetric(0)
        return style
    }

    private fun openAppPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, WeatherCoverActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun actionBroadcastPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, WeatherNotificationActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @SuppressLint("MissingPermission")
    fun updateLiveStatus(
        context: Context,
        state: DailyWidgetStateV2
    ) {
        if (!state.liveStatusEnabled || (state.currentTemperature == null && state.days.isEmpty())) {
            cancelLiveStatus(context)
            return
        }
        createChannels(context)

        val isEn = state.appLanguage == "en"
        val activeCity = state.activeCity
        val cityName = state.locationName.ifBlank { activeCity.name }
        val effectiveTz = state.locationTimezone.ifBlank { activeCity.timezone }

        val pendingIntent = openAppPendingIntent(context, REQ_CODE_LIVE_OPEN)

        val night = WeatherTimeUtils.isNightNow(state.sunriseTime, state.sunsetTime, effectiveTz)
        val glyph = state.currentIconCode?.let { WeatherTimeUtils.weatherGlyph(it, night) } ?: if (night) "🌙" else "🌤️"
        val tempStr = state.formatLiveStatusTemp(state.currentTemperature, isEn)

        val appStr = if (state.liveStatusShowApparentTemp && state.currentApparentTemperature != null && state.currentApparentTemperature != state.currentTemperature) {
            val appVal = state.formatLiveStatusTemp(state.currentApparentTemperature, isEn)
            if (isEn) " (feels $appVal)" else " (ощ. $appVal)"
        } else ""

        val title = "$glyph $cityName: $tempStr$appStr"

        val details = mutableListOf<String>()
        if (state.liveStatusShowPressure && state.currentPressure != null) {
            details.add(state.formatLiveStatusPressure(state.currentPressure, isEn))
        }
        if (state.liveStatusShowHumidity && state.currentHumidity != null) {
            details.add("💧${state.currentHumidity}%")
        }
        if (state.liveStatusShowUv && state.currentUvIndex != null) {
            details.add("UV ${state.currentUvIndex.toInt()}")
        }
        if (state.liveStatusShowWind && state.currentWindSpeed != null) {
            details.add("💨 ${state.formatLiveStatusWind(state.currentWindSpeed, isEn)}")
        }

        val content = if (details.isNotEmpty()) {
            details.joinToString(" • ")
        } else {
            if (isEn) "Live Weather Status" else "Текущие условия погоды"
        }

        val summary = state.dailySummary(forLiveStatus = true)
        val bigText = if (summary.isNotBlank()) {
            "$content\n$summary"
        } else {
            content
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_STATUS)
            .setSmallIcon(R.drawable.ic_notif_weather)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setColorized(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setRequestPromotedOngoing(true)

        if (state.isStale()) builder.setSubText(state.updateLabel())

        buildShortCriticalText(state)?.let { chipText ->
            builder.setShortCriticalText(chipText)
        }

        // Android 17 (API 37): Use native MetricStyle for glanceable structured metrics on shade, lock screen & AOD.
        val style: NotificationCompat.Style = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            buildMetricStyle(state, cityName, isEn)
                ?: NotificationCompat.BigTextStyle().bigText(bigText)
        } else {
            NotificationCompat.BigTextStyle().bigText(bigText)
        }
        builder.setStyle(style)

        // Interactive actions (both MetricStyle and BigTextStyle support up to 3 actions).
        builder.addAction(
            R.drawable.ic_notif_refresh,
            if (isEn) "Refresh" else "Обновить",
            actionBroadcastPendingIntent(
                context,
                WeatherNotificationActionReceiver.ACTION_REFRESH,
                REQ_CODE_ACTION_REFRESH
            )
        )
        if (state.cities.size > 1) {
            builder.addAction(
                R.drawable.ic_notif_city,
                if (isEn) "Next city" else "Другой город",
                actionBroadcastPendingIntent(
                    context,
                    WeatherNotificationActionReceiver.ACTION_NEXT_CITY,
                    REQ_CODE_ACTION_NEXT_CITY
                )
            )
        }

        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            !NotificationCompat.hasPromotableCharacteristics(notification)
        ) {
            Log.w(TAG, "Live Status notification does not satisfy promotable characteristics")
        }

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_LIVE_STATUS, notification)
        } catch (_: SecurityException) {
        }
    }

    fun cancelLiveStatus(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(NOTIF_ID_LIVE_STATUS)
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    fun showPressureDropAlert(
        context: Context,
        cityName: String,
        pressureDiffMb: Double,
        isEn: Boolean,
        pressureUnit: PressureUnit = PressureUnit.MMHG
    ) {
        createChannels(context)
        val pendingIntent = openAppPendingIntent(context, REQ_CODE_PRESSURE_OPEN)
        val formattedDrop = formatPressureDrop(pressureDiffMb, pressureUnit, isEn)

        val title = if (isEn) {
            "Pressure Drop Warning: $cityName"
        } else {
            "Резкое падение давления: $cityName"
        }
        val text = if (isEn) {
            "Atmospheric pressure is expected to drop by $formattedDrop. Meteosensitive persons may feel discomfort."
        } else {
            "Ожидается падение атмосферного давления на $formattedDrop. Метеочувствительные люди могут ощущать недомогание."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notif_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_PRESSURE_ALERT, notification)
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    fun showAuroraAlert(context: Context, cityName: String, probability: Int, isEn: Boolean) {
        createChannels(context)
        val pendingIntent = openAppPendingIntent(context, REQ_CODE_AURORA_OPEN)

        val title = if (isEn) {
            "Northern Lights Alert: $cityName"
        } else {
            "Северное сияние: $cityName"
        }
        val text = if (isEn) {
            "High Aurora Borealis probability detected ($probability%). Look at the northern night sky!"
        } else {
            "Высокая вероятность полярного сияния ($probability%). Взгляните на ночное северное небо!"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notif_aurora)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_AURORA_ALERT, notification)
        } catch (_: SecurityException) {
        }
    }

    /** [text] says when rain or snow starts. At night it comes without a sound. */
    @SuppressLint("MissingPermission")
    fun showPrecipitationAlert(context: Context, cityName: String, text: String, isEn: Boolean) {
        createChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_PRECIPITATION)
            .setSmallIcon(R.drawable.ic_notif_weather)
            .setContentTitle(if (isEn) "Precipitation soon: $cityName" else "Скоро осадки: $cityName")
            .setContentText(text)
            .setContentIntent(openAppPendingIntent(context, REQ_CODE_PRECIPITATION_OPEN))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setSilent(LocalTime.now().hour !in 7..22)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_PRECIPITATION, notification)
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    fun showSevereWeatherAlert(context: Context, cityName: String, alertText: String, isEn: Boolean) {
        if (alertText.isBlank()) return
        createChannels(context)
        val pendingIntent = openAppPendingIntent(context, REQ_CODE_SEVERE_OPEN)

        val title = if (isEn) {
            "Weather Warning: $cityName"
        } else {
            "Штормовое предупреждение: $cityName"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notif_alert)
            .setContentTitle(title)
            .setContentText(alertText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alertText))
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIF_ID_SEVERE_ALERT, notification)
        } catch (_: SecurityException) {
        }
    }
}
