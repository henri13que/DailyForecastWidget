package com.example.wuwidget.v2.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "weather_history")
data class WeatherHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cityGeocode: String,
    val timestampMillis: Long,
    val temperature: Double,
    val apparentTemperature: Double? = null,
    val pressureMb: Double? = null,
    val humidity: Int? = null,
    val weatherCode: Int? = null
)
