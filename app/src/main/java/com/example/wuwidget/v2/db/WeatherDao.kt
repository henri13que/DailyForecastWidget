package com.example.wuwidget.v2.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface WeatherDao {
    @Query("SELECT * FROM cities ORDER BY orderIndex ASC")
    suspend fun getAllCities(): List<CityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCities(cities: List<CityEntity>)

    @Query("DELETE FROM cities")
    suspend fun deleteAllCities()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(item: WeatherHistoryEntity)

    @Query("SELECT * FROM weather_history WHERE cityGeocode = :geocode ORDER BY timestampMillis DESC LIMIT 100")
    suspend fun getHistoryForCity(geocode: String): List<WeatherHistoryEntity>

    @Query("SELECT * FROM weather_history WHERE cityGeocode = :geocode AND timestampMillis BETWEEN :startTime AND :endTime ORDER BY ABS(timestampMillis - :targetTime) ASC LIMIT 1")
    suspend fun getClosestHistory(geocode: String, targetTime: Long, startTime: Long, endTime: Long): WeatherHistoryEntity?

    @Query("DELETE FROM weather_history WHERE timestampMillis < :cutoffTime")
    suspend fun pruneOldHistory(cutoffTime: Long)
}
