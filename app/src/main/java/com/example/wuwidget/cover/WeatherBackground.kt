package com.example.wuwidget.cover

import android.animation.ValueAnimator
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.example.wuwidget.data.Sky
import kotlinx.coroutines.delay

/** What the glass in front of the sky shows; every value goes from 0 to 1. */
internal data class WeatherEffects(
    val rain: Float = 0f,
    val fog: Float = 0f,
    val snow: Float = 0f,
    val sun: Float = 0f,
    val stars: Float = 0f,
    val clouds: Float = 0f,
    val wind: Float = 0f,
    val lightning: Float = 0f
) {
    companion object {
        /** [waterMm] is the amount in the current hour; from 3 mm the rain or snow is at its strongest. */
        fun of(sky: Sky, isNight: Boolean, waterMm: Double): WeatherEffects {
            val strength = (0.4 + waterMm / 3.0 * 0.6).coerceIn(0.4, 1.0).toFloat()
            return when (sky) {
                Sky.CLEAR -> if (isNight) WeatherEffects(stars = 1f) else WeatherEffects(sun = 1f)
                Sky.PARTLY_CLOUDY ->
                    if (isNight) WeatherEffects(stars = 0.6f, clouds = 0.5f) else WeatherEffects(sun = 0.7f, clouds = 0.5f)
                Sky.CLOUDY -> WeatherEffects(clouds = 1f)
                Sky.WIND -> WeatherEffects(clouds = 0.8f, wind = 1f)
                Sky.FOG -> WeatherEffects(fog = 1f)
                Sky.RAIN -> WeatherEffects(rain = strength, clouds = 0.6f)
                Sky.THUNDER -> WeatherEffects(rain = maxOf(strength, 0.8f), clouds = 1f, lightning = 1f)
                Sky.SNOW -> WeatherEffects(snow = strength, clouds = 0.5f)
            }
        }
    }
}

/**
 * Sky with drops, condensation, snow or sun glare, drawn behind the forecast. Before Android 13 there are no runtime
 * shaders, so only the plain gradient is shown.
 */
@Composable
internal fun WeatherBackground(colors: List<Color>, effects: WeatherEffects, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ShaderBackground(colors, effects, modifier)
    } else {
        Box(modifier.fillMaxSize().background(Brush.linearGradient(colors)))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ShaderBackground(colors: List<Color>, effects: WeatherEffects, modifier: Modifier) {
    val context = LocalContext.current
    val shader = remember { RuntimeShader(WEATHER_SHADER) }
    // A later moment than 0, so that a still picture already has drops with trails.
    var time by remember { mutableFloatStateOf(START_TIME) }
    LaunchedEffect(Unit) {
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        if (powerSave || !ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        val start = withFrameNanos { it }
        // Frames stop while the screen is not visible. Half the usual rate is enough for slow drops.
        while (true) {
            withFrameNanos { time = START_TIME + (it - start) / 1_000_000_000f }
            delay(FRAME_PAUSE_MS)
        }
    }
    Box(
        modifier.fillMaxSize().drawWithCache {
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uDp", density)
            shader.setColorUniform("uTop", colors.first().toArgb())
            shader.setColorUniform("uBottom", colors.last().toArgb())
            shader.setFloatUniform("uWeather", effects.rain, effects.fog, effects.snow, effects.sun)
            shader.setFloatUniform("uAir", effects.stars, effects.clouds, effects.wind, effects.lightning)
            val brush = ShaderBrush(shader)
            onDrawBehind {
                shader.setFloatUniform("uTime", time)
                drawRect(brush)
            }
        }
    )
}

private const val START_TIME = 20f
private const val FRAME_PAUSE_MS = 20L
