package com.example.wuwidget

import androidx.core.app.NotificationCompat
import com.example.wuwidget.v2.AlertCooldownPolicy
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.PressureUnit
import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.WeatherNotificationManager
import com.example.wuwidget.v2.WidgetSharedComponents
import com.example.wuwidget.widget.ForecastChartRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class Android17FeaturesTest {

    @Test
    fun alertCooldownPolicy_preventsSpamAndExpiresCleanly() {
        val t0 = 1_700_000_000_000L
        val cooldown = AlertCooldownPolicy.DEFAULT_COOLDOWN_MS
        val empty = emptyMap<String, Long>()

        assertTrue(AlertCooldownPolicy.shouldNotify(empty, "59.93,30.31:pressure", t0))

        val afterFirst = AlertCooldownPolicy.recordSent(empty, "59.93,30.31:pressure", t0)
        assertFalse(AlertCooldownPolicy.shouldNotify(afterFirst, "59.93,30.31:pressure", t0 + 15 * 60_000L))
        assertTrue(AlertCooldownPolicy.shouldNotify(afterFirst, "59.93,30.31:aurora", t0 + 15 * 60_000L))
        assertTrue(AlertCooldownPolicy.shouldNotify(afterFirst, "55.75,37.61:pressure", t0 + 15 * 60_000L))
        assertTrue(AlertCooldownPolicy.shouldNotify(afterFirst, "59.93,30.31:pressure", t0 + cooldown))
    }

    @Test
    fun shortCriticalText_formatsStatusChipConcisely() {
        assertNull(WeatherNotificationManager.buildShortCriticalText(DailyWidgetStateV2(currentTemperature = null)))
        assertEquals("+12°", WeatherNotificationManager.buildShortCriticalText(DailyWidgetStateV2(currentTemperature = 12)))
        assertEquals("0°", WeatherNotificationManager.buildShortCriticalText(DailyWidgetStateV2(currentTemperature = 0)))
        assertEquals("-7°", WeatherNotificationManager.buildShortCriticalText(DailyWidgetStateV2(currentTemperature = -7)))
        assertEquals(
            "68°F",
            WeatherNotificationManager.buildShortCriticalText(
                DailyWidgetStateV2(currentTemperature = 20, tempUnit = TempUnit.FAHRENHEIT)
            )
        )
    }

    @Test
    fun temperatureSemanticStyle_mapsThresholdsAccurately() {
        assertEquals(NotificationCompat.SEMANTIC_STYLE_DANGER, WeatherNotificationManager.temperatureSemanticStyle(36))
        assertEquals(NotificationCompat.SEMANTIC_STYLE_DANGER, WeatherNotificationManager.temperatureSemanticStyle(-26))
        assertEquals(NotificationCompat.SEMANTIC_STYLE_CAUTION, WeatherNotificationManager.temperatureSemanticStyle(31))
        assertEquals(NotificationCompat.SEMANTIC_STYLE_CAUTION, WeatherNotificationManager.temperatureSemanticStyle(-18))
        assertEquals(NotificationCompat.SEMANTIC_STYLE_INFO, WeatherNotificationManager.temperatureSemanticStyle(-2))
        assertEquals(NotificationCompat.SEMANTIC_STYLE_SAFE, WeatherNotificationManager.temperatureSemanticStyle(20))
    }

    @Test
    fun pressureDropFormatting_respectsUserUnit() {
        assertEquals("7.5 mmHg", WeatherNotificationManager.formatPressureDrop(10.0, PressureUnit.MMHG, isEn = true))
        assertEquals("10.0 hPa", WeatherNotificationManager.formatPressureDrop(10.0, PressureUnit.HPA, isEn = true))
        assertEquals("10.0 mb", WeatherNotificationManager.formatPressureDrop(10.0, PressureUnit.MBAR, isEn = true))
    }

    @Test
    fun chartTargetSize_preservesSquareWindRoseAndHonorsMemoryCap() {
        // Previously 80x80 was distorted to 120x80 because minWidth was hardcoded to 120.
        val (roseW, roseH) = ForecastChartRenderer.calculateTargetSizeForBytesPerPixel(
            widthPx = 80,
            heightPx = 80,
            bytesPerPixel = 4,
            maxBitmapBytes = 48 * 1024
        )
        assertEquals(80, roseW)
        assertEquals(80, roseH)

        // Strict Android 17 memory cap check: RGB_565 (2 bpp) retains higher resolution than ARGB_8888 (4 bpp).
        val maxBytes = 180 * 1024
        val (w565, h565) = ForecastChartRenderer.calculateTargetSizeForBytesPerPixel(900, 260, 2, maxBytes)
        val (w8888, h8888) = ForecastChartRenderer.calculateTargetSizeForBytesPerPixel(900, 260, 4, maxBytes)
        assertTrue("RGB_565 bytes must be <= maxBytes", w565 * h565 * 2 <= maxBytes)
        assertTrue("ARGB_8888 bytes must be <= maxBytes", w8888 * h8888 * 4 <= maxBytes)
        assertTrue("RGB_565 should allow more pixels than ARGB_8888", w565 * h565 > w8888 * h8888)
    }

    @Test
    fun moonPhaseAndPreviewSample_areDeterministicAndPopulated() {
        // Known UTC new moon reference epoch: 2000-01-06T18:14:00Z
        assertEquals("🌑", WidgetSharedComponents.moonPhaseEmoji(Instant.parse("2000-01-06T18:14:00Z")))
        // ~14.76 days later -> full moon
        assertEquals("🌕", WidgetSharedComponents.moonPhaseEmoji(Instant.parse("2000-01-21T12:00:00Z")))

        val sample = WidgetSharedComponents.previewStateOrSample(DailyWidgetStateV2())
        assertEquals(5, sample.days.size)
        assertTrue(sample.hourlyItems.size >= 6)
        assertTrue(sample.chartPoints.isNotEmpty())
    }
}
