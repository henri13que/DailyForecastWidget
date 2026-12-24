package com.example.wuwidget

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.wuwidget.cover.CoverScreen
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Draws the app's screens on a virtual display, so the phone's own display is not needed. The pictures are saved to
 * the app's external files, directory "screens".
 */
@RunWith(AndroidJUnit4::class)
class ScreenRenderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext

    @Test
    fun screensAreDrawn() {
        val rain = forecast(iconCode = 12, rainMm = 0.6)
        val sun = forecast(iconCode = 32, rainMm = 0.0).copy(appLanguage = "en")
        // The Razr's outer display in full screen, and the part above the cameras.
        render("cover_full_rain", 1080, 1272) { CoverScreen(rain, { _, _ -> }, {}, {}) }
        render("cover_default_sun", 1080, 1000) { CoverScreen(sun, { _, _ -> }, {}, {}) }
        val calm = forecast(iconCode = 12, rainMm = 0.6, temperature = ::calmTemperature)
        render("line_cover_5d", 1080, 1272) { CoverScreen(calm, { _, _ -> }, {}, {}) }
        // Without the five day chart the screen opens with the next 24 hours.
        render("line_cover_24h", 1080, 1272) { CoverScreen(calm.copy(chartPoints = emptyList()), { _, _ -> }, {}, {}) }
        render("sources_ru", 1080, 800) { MaterialTheme { Surface { Sources(false) } } }
        render("sources_en", 1080, 800) { MaterialTheme { Surface { Sources(true) } } }
    }

    @Composable
    private fun Sources(isEn: Boolean) = Box(Modifier.padding(20.dp)) { DataSources(isEn) }

    private fun render(name: String, width: Int, height: Int, content: @Composable () -> Unit) {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        val display = context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
            name, width, height, 400, reader.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        )
        lateinit var presentation: Presentation
        instrumentation.runOnMainSync {
            val owner = Owner()
            presentation = Presentation(context, display.display)
            presentation.setContentView(ComposeView(presentation.context).apply { setContent(content) })
            presentation.window!!.decorView.apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
            }
            presentation.show()
        }
        Thread.sleep(2_500)
        val image = reader.acquireLatestImage()
        assertNotNull("$name was not drawn", image)
        val plane = image.planes[0]
        val bitmap = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(plane.buffer)
        image.close()
        val folder = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            Bitmap.createBitmap(bitmap, 0, 0, width, height).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        instrumentation.runOnMainSync { presentation.dismiss() }
        display.release()
        reader.close()
    }

    private class Owner : SavedStateRegistryOwner {
        private val controller = SavedStateRegistryController.create(this)
        override val lifecycle = LifecycleRegistry(this)
        override val savedStateRegistry get() = controller.savedStateRegistry

        init {
            controller.performRestore(null)
            lifecycle.currentState = Lifecycle.State.RESUMED
        }
    }
}
