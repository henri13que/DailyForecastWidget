package com.example.wuwidget.v2.domain

import android.content.Context
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.WeatherStorageV2
import com.example.wuwidget.v2.db.AppDatabase
import com.example.wuwidget.v2.db.WeatherHistoryEntity
import kotlinx.coroutines.flow.Flow

class WeatherRepository(private val context: Context) {
    private val dao = AppDatabase.getInstance(context).weatherDao()

    fun observeState(): Flow<DailyWidgetStateV2> = WeatherStorageV2.observeState(context)

    suspend fun readState(): DailyWidgetStateV2 = WeatherStorageV2.readState(context)

    suspend fun updateState(transform: (DailyWidgetStateV2) -> DailyWidgetStateV2): DailyWidgetStateV2 {
        return WeatherStorageV2.updateState(context, transform)
    }

    suspend fun getHistory(geocode: String): List<WeatherHistoryEntity> {
        return dao.getHistoryForCity(geocode)
    }
}
