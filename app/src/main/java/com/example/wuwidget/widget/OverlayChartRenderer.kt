package com.example.wuwidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.widget.ForecastChartRenderer.appendMonotoneCubicSegments

/** One sample of the overlay chart; [x] is its position across the plot, from 0 to 1. */
internal data class OverlayPoint(
    val x: Float,
    val temperature: Int,
    val precipChance: Int,
    val waterMm: Double,
    val isSnow: Boolean,
    val isNight: Boolean
)

internal data class OverlayChartColors(val temperature: Int, val rain: Int, val snow: Int, val night: Int, val divider: Int)

/**
 * Main widget chart in the style of the cover screen: temperature line, chance of precipitation (0–100%)
 * and amounts share one transparent plot. Values are written in the columns above it, so it has no text.
 */
internal object OverlayChartRenderer {
    /** Keeps drizzle from filling the whole chart. */
    private const val MIN_SCALE_MM = 2.0
    private const val MAX_BAR_SHARE = 0.5f

    fun hourlyPoints(hours: List<HourForecastItem>): List<OverlayPoint> = hours.mapIndexed { index, hour ->
        OverlayPoint(
            x = (index + 0.5f) / hours.size,
            temperature = hour.temp,
            precipChance = hour.precipChance,
            waterMm = ForecastSummary.waterMm(hour.precipMm, hour.snowCm),
            isSnow = hour.isSnow,
            isNight = hour.isNight == true
        )
    }

    /** Each day takes an equal share of the plot, matching the day columns above it. */
    fun dailyPoints(days: List<DayForecastItem>, points: List<ForecastChartPoint>): List<OverlayPoint> =
        points.filter { it.dayIndex in days.indices }.map { point ->
            OverlayPoint(
                x = (point.dayIndex + (point.hour.coerceIn(0, 23) + 0.5f) / 24f) / days.size,
                temperature = point.temperature,
                precipChance = point.precipChance,
                waterMm = ForecastSummary.waterMm(point.precipMm, point.snowCm),
                isSnow = point.snowCm > 0.05,
                isNight = point.isNight
            )
        }

    fun render(
        points: List<OverlayPoint>,
        dividers: Int,
        colors: OverlayChartColors,
        widthPx: Int,
        heightPx: Int,
        maxBitmapBytes: Int
    ): Bitmap? {
        if (points.isEmpty()) return null
        val (width, height) = ForecastChartRenderer.calculateTargetSize(
            widthPx, heightPx, Bitmap.Config.ARGB_8888, maxBitmapBytes
        )
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val unit = height / 100f
        val top = 4f * unit
        val bottom = height - 2f * unit
        val plotHeight = bottom - top
        val step = width.toFloat() / points.size
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Without anti-aliasing neighbouring night hours join without seams.
        val night = Paint().apply { color = colors.night }
        points.filter { it.isNight }.forEach { point ->
            canvas.drawRect(point.x * width - step / 2, top, point.x * width + step / 2, bottom, night)
        }
        stroke.color = colors.divider
        stroke.strokeWidth = unit
        for (index in 1 until dividers) {
            val x = width.toFloat() * index / dividers
            canvas.drawLine(x, top, x, bottom, stroke)
        }

        fun chanceY(point: OverlayPoint) = bottom - point.precipChance.coerceIn(0, 100) / 100f * plotHeight
        val chance = Path().apply {
            moveTo(0f, chanceY(points.first()))
            points.forEach { lineTo(it.x * width, chanceY(it)) }
            lineTo(width.toFloat(), chanceY(points.last()))
        }
        val area = Path(chance).apply {
            lineTo(width.toFloat(), bottom)
            lineTo(0f, bottom)
            close()
        }
        fill.shader = LinearGradient(
            0f, top, 0f, bottom,
            ColorUtils.setAlphaComponent(colors.rain, 82), ColorUtils.setAlphaComponent(colors.rain, 20),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(area, fill)
        fill.shader = null
        stroke.color = colors.rain
        stroke.strokeWidth = 2f * unit
        canvas.drawPath(chance, stroke)

        val scale = maxOf(MIN_SCALE_MM, points.maxOf { it.waterMm })
        points.filter { it.waterMm > 0.0 }.forEach { point ->
            val barHeight = (point.waterMm / scale * plotHeight * MAX_BAR_SHARE).toFloat().coerceAtLeast(2f * unit)
            fill.color = ColorUtils.setAlphaComponent(if (point.isSnow) colors.snow else colors.rain, 190)
            canvas.drawRect(point.x * width - step * 0.3f, bottom - barHeight, point.x * width + step * 0.3f, bottom, fill)
        }

        val lowest = points.minOf { it.temperature }
        val range = (points.maxOf { it.temperature } - lowest).coerceAtLeast(4)
        val lineTop = top + 5f * unit
        val lineBottom = bottom - 10f * unit
        val line = points.map {
            PointF(it.x * width, lineBottom - (it.temperature - lowest).toFloat() / range * (lineBottom - lineTop))
        }
        stroke.color = colors.temperature
        stroke.strokeWidth = 3.5f * unit
        canvas.drawPath(
            Path().apply {
                moveTo(line.first().x, line.first().y)
                appendMonotoneCubicSegments(line)
            },
            stroke
        )
        return bitmap
    }
}
