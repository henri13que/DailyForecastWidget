package com.example.wuwidget

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.WeatherNotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/**
 * Posts the live notification and draws it with Android's own templates, so a locked phone is no obstacle. The pictures
 * are saved to the app's external files, directory "notifications". The system's shade may add its own frame.
 */
@RunWith(AndroidJUnit4::class)
class NotificationRenderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Test
    fun liveStatusIsPromotedAndDrawn() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        draw("1_calm", state(icon = 30))
        draw("2_rain_later", state(icon = 30, rain = listOf(0.0, 0.0, 0.0, 0.6, 1.2, 0.4)))
        draw("3_rain_now_colder", state(icon = 12, rain = listOf(5.0, 6.0, 2.0), step = -1.2))
        draw("4_colder", state(icon = 32, step = -1.4))
        draw("5_warmer", state(icon = 32, step = 1.0))
        draw("6_snow", state(icon = 26, rain = listOf(0.0, 0.3, 0.4, 0.2), temperature = -3, isSnow = true))
        draw("7_storm_stale", state(icon = 26, step = -1.0).copy(
            updatedAtMillis = System.currentTimeMillis() - 3 * 3_600_000L,
            alertMessage = "💨 Штормовой ветер до 20,0 м/с, с 18:00", isAlertSevere = true
        ))
        draw("8_english", state(icon = 12, rain = listOf(0.3, 0.2), step = -1.2).copy(appLanguage = "en"))
    }

    /** Hourly [rain] from 13:00 on, and a temperature that changes by [step] degrees an hour. */
    private fun state(
        icon: Int, rain: List<Double> = emptyList(), temperature: Int = 14, step: Double = 0.0, isSnow: Boolean = false
    ) = forecast(icon, 0.0).let { base ->
        base.copy(currentTemperature = temperature, hourlyItems = base.hourlyItems.mapIndexed { i, hour ->
            val amount = rain.getOrElse(i) { 0.0 }
            hour.copy(
                temp = (temperature + step * i.coerceAtMost(6)).roundToInt(), precipChance = if (amount > 0) 80 else 10,
                precipMm = if (isSnow) 0.0 else amount, snowCm = if (isSnow) amount else 0.0
            )
        })
    }

    private fun draw(name: String, state: DailyWidgetStateV2) {
        manager.cancelAll()
        WeatherNotificationManager.updateLiveStatus(context, state)
        val posted = (1..20).firstNotNullOfOrNull {
            Thread.sleep(150)
            manager.activeNotifications.firstOrNull()?.notification
        }
        assertNotNull("$name was not posted", posted)
        assertEquals(name, true, posted!!.hasPromotableCharacteristics())
        for (dark in listOf(true, false)) {
            context.getSystemService(UiModeManager::class.java)
                .setApplicationNightMode(if (dark) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO)
            Thread.sleep(400)
            val themed = themed(dark)
            val builder = Notification.Builder.recoverBuilder(themed, posted)
            val suffix = if (dark) "dark" else "light"
            save("${name}_open_$suffix", themed, builder.createBigContentView() ?: builder.createContentView(), dark)
            save("${name}_closed_$suffix", themed, builder.createContentView(), dark)
        }
        manager.cancelAll()
    }

    private fun themed(dark: Boolean): Context {
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val config = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
        return ContextThemeWrapper(context.createConfigurationContext(config), android.R.style.Theme_DeviceDefault_DayNight)
    }

    private fun save(name: String, themed: Context, views: RemoteViews, dark: Boolean) {
        val width = (390 * context.resources.displayMetrics.density).roundToInt()
        lateinit var bitmap: Bitmap
        instrumentation.runOnMainSync {
            val parent = FrameLayout(themed)
            parent.setBackgroundColor(if (dark) 0xFF1D1F24.toInt() else 0xFFF5F6FA.toInt())
            parent.addView(views.apply(themed, parent))
            // The button texts are fitted on a second pass.
            repeat(2) {
                parent.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(width * 2, MeasureSpec.AT_MOST))
                parent.layout(0, 0, width, parent.measuredHeight)
            }
            bitmap = Bitmap.createBitmap(width, parent.measuredHeight, Bitmap.Config.ARGB_8888)
            parent.draw(Canvas(bitmap))
        }
        val folder = File(context.getExternalFilesDir(null), "notifications").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
