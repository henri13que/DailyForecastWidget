package com.example.wuwidget.v2

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.text.style.StyleSpan
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.text.buildSpannedString
import androidx.core.text.inSpans
import com.example.wuwidget.R
import com.example.wuwidget.cover.WeatherCoverActivity
import com.example.wuwidget.data.Sky
import com.example.wuwidget.data.icon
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

    private const val ACCENT = 0xFF2277BD.toInt()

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
        val content = LiveStatusContent(state)

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_STATUS)
            .setSmallIcon(
                when (content.statusSky) {
                    Sky.RAIN -> R.drawable.ic_sky_rain
                    Sky.SNOW -> R.drawable.ic_sky_snow
                    Sky.THUNDER -> R.drawable.ic_sky_thunder
                    else -> R.drawable.ic_notif_weather
                }
            )
            .setLargeIcon(skyTile(context, content))
            .setColor(ACCENT)
            .setContentTitle(content.title)
            .setContentText(content.alert.ifBlank { content.precipitation }.ifBlank { content.now })
            .setSubText(content.staleLabel)
            // Android 16 and newer only promote standard styles, so the design is made of text, see LiveStatusContent.
            .setStyle(NotificationCompat.BigTextStyle().bigText(liveStatusText(content)))
            .setContentIntent(openAppPendingIntent(context, REQ_CODE_LIVE_OPEN))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setColorized(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setRequestPromotedOngoing(true)

        // The time in the header is the time of the forecast, not of the last redraw.
        if (state.updatedAtMillis > 0) builder.setWhen(state.updatedAtMillis).setShowWhen(true)

        buildShortCriticalText(state)?.let { chipText ->
            builder.setShortCriticalText(chipText)
        }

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

    private fun liveStatusText(content: LiveStatusContent): CharSequence = buildSpannedString {
        fun line(text: String, vararg spans: Any) {
            if (text.isEmpty()) return
            if (isNotEmpty()) append("\n")
            inSpans(*spans) { append(text) }
        }
        // Android removes colours from the text of a promoted notification, so only weight and emoji set lines apart.
        line(content.alert, StyleSpan(Typeface.BOLD))
        line(content.now)
        line(content.precipitationLine, StyleSpan(Typeface.BOLD))
        if (content.bars.isNotEmpty()) {
            line("${content.barsFrom} ${content.bars} ${content.barsTo}")
        }
        content.rows.forEach { line(it) }
        line(content.tomorrow, StyleSpan(Typeface.BOLD))
        line(content.details)
    }

    /** Coloured sky icon on a piece of the app's sky, so that the pale clouds are visible on a light shade too. */
    private fun skyTile(context: Context, content: LiveStatusContent): Bitmap {
        val size = (48 * context.resources.displayMetrics.density).roundToInt()
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val (top, bottom) = when {
            content.isNight -> 0xFF0B1533.toInt() to 0xFF24407A.toInt()
            content.statusSky == Sky.CLEAR || content.statusSky == Sky.PARTLY_CLOUDY -> 0xFF1B51A3.toInt() to 0xFF2277BD.toInt()
            else -> 0xFF33475F.toInt() to 0xFF4D6A86.toInt()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, size.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.25f, size * 0.25f, paint)
        val inset = size / 6
        ContextCompat.getDrawable(context, content.statusSky.icon(content.isNight))?.run {
            setBounds(inset, inset, size - inset, size - inset)
            draw(canvas)
        }
        return bitmap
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
