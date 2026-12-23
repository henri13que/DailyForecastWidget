package com.example.wuwidget.v2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WeatherNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_REFRESH -> {
                WeatherSyncWorker.enqueueImmediate(context.applicationContext)
            }
            ACTION_NEXT_CITY -> {
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val updated = WeatherStorageV2.updateState(appContext) { current ->
                            if (current.cities.size <= 1) current
                            else {
                                val nextIdx = (current.selectedCityIndex + 1) % current.cities.size
                                val nextCity = current.cities[nextIdx]
                                current.copy(
                                    selectedCityIndex = nextIdx,
                                    locationName = nextCity.name,
                                    locationTimezone = nextCity.timezone
                                )
                            }
                        }
                        WeatherNotificationManager.updateLiveStatus(appContext, updated)
                        WidgetUpdater.updateAll(appContext)
                        WeatherSyncWorker.enqueueImmediate(appContext)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.example.wuwidget.action.NOTIF_REFRESH"
        const val ACTION_NEXT_CITY = "com.example.wuwidget.action.NOTIF_NEXT_CITY"
    }
}
