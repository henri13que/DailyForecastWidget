package com.example.wuwidget

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a network connection and a geocoder on the device. */
@RunWith(AndroidJUnit4::class)
class PlaceNamesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun placesAreNamedInTheChosenLanguage() = runBlocking {
        assertEquals("Казань", PlaceNames.find(context, "55.79,49.12", isEn = false))
        assertEquals("Kazan", PlaceNames.find(context, "55.79,49.12", isEn = true))
        assertNull(PlaceNames.find(context, "not coordinates", isEn = true))
    }
}
