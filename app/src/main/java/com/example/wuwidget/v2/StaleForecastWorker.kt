package com.example.wuwidget.v2

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Redraws the widgets and the notification once the forecast is out of date, so that they say so. Unlike the forecast
 * update it needs no network. Every successful update moves it further away.
 */
class StaleForecastWorker(private val appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        WeatherNotificationManager.updateLiveStatus(appContext, WeatherStorageV2.readState(appContext))
        WidgetUpdater.updateAll(appContext)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, state: DailyWidgetStateV2) {
            val request = OneTimeWorkRequestBuilder<StaleForecastWorker>()
                .setInitialDelay(state.staleAfterMillis + TimeUnit.MINUTES.toMillis(1), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("StaleForecast", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
