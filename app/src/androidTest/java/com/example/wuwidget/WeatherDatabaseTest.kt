package com.example.wuwidget

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.wuwidget.v2.db.AppDatabase
import com.example.wuwidget.v2.db.WeatherHistoryEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WeatherDatabaseTest {
    @Test
    fun historyIsIsolatedByCityAndPrunedAtCutoff() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.weatherDao()
            val first = WeatherHistoryEntity(cityGeocode = "1,2", timestampMillis = 99L, temperature = 3.0)
            dao.insertHistory(first)
            dao.insertHistory(first.copy(timestampMillis = 100L, temperature = 4.0))
            dao.insertHistory(first.copy(cityGeocode = "3,4", timestampMillis = 101L))

            assertEquals(4.0, dao.getClosestHistory("1,2", 101L, 95L, 105L)?.temperature)
            dao.pruneOldHistory(100L)
            assertEquals(listOf(100L), dao.getHistoryForCity("1,2").map { it.timestampMillis })
            assertEquals(101L, dao.getHistoryForCity("3,4").single().timestampMillis)
        } finally {
            db.close()
        }
    }
}
