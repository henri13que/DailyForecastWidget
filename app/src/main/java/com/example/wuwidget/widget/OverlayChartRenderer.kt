package com.example.wuwidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.ForecastSummary
import com.example.wuwidget.data.HourForecastItem
import com.example.wuwidget.data.SmoothLine
import com.example.wuwidget.widget.ForecastChartRenderer.appendMonotoneCubicSegments
import kotlin.math.roundToInt

/** One sample of the overlay chart; [x] is its position across the plot, from 0 to 1. */
internal data class OverlayPoint(
    val x: Float,
    val temperature: Double,
    /** Smoothed [temperature] for drawing; the same at the labelled highs and lows. */
    val lineTemperature: Double,
    val precipChance: Int,
    val waterMm: Double,
    val isSnow: Boolean,
    val isNight: Boolean
) {
    /** Day of this point when the plot is split into [days] equal parts; always 0 for the hourly chart. */
    fun group(days: Int): Int = (x * days).toInt()
}

internal data class OverlayChartColors(
    val temperature: Int,
    val rain: Int,
    val snow: Int,
    val night: Int,
    val divider: Int,
    val isLight: Boolean
)

/**
 * Main widget chart in the style of the cover screen: temperature line, chance of precipitation (0–100%)
 * and amounts share one transparent plot. The highs and lows are labelled on the line.
 */
internal object OverlayChartRenderer {
    /** Tallest bar as a share of the plot; only a day with very much precipitation reaches it. */
    const val MAX_BAR_SHARE = 0.9f

    /** Lower charts have no room for labels; the columns above still show the temperatures. */
    private const val MIN_LABELLED_HEIGHT_DP = 36f
    private const val LABEL_SIZE_DP = 11f

    fun hourlyPoints(hours: List<HourForecastItem>): List<OverlayPoint> {
        val temperatures = hours.map { it.exactTemp ?: it.temp.toDouble() }
        val line = SmoothLine.of(temperatures)
        return hours.mapIndexed { index, hour ->
            OverlayPoint(
                x = (index + 0.5f) / hours.size,
                temperature = temperatures[index],
                lineTemperature = line[index],
                precipChance = hour.precipChance,
                waterMm = ForecastSummary.waterMm(hour.precipMm, hour.snowCm),
                isSnow = hour.isSnow,
                isNight = hour.isNight == true
            )
        }
    }

    /** Each day takes an equal share of the plot, matching the day columns above it. */
    fun dailyPoints(days: List<DayForecastItem>, points: List<ForecastChartPoint>): List<OverlayPoint> {
        val shown = points.filter { it.dayIndex in days.indices }
        val temperatures = shown.map { it.exactTemperature ?: it.temperature.toDouble() }
        val line = SmoothLine.of(temperatures) { shown[it].dayIndex }
        return shown.mapIndexed { index, point ->
            OverlayPoint(
                x = (point.dayIndex + (point.hour.coerceIn(0, 23) + 0.5f) / 24f) / days.size,
                temperature = temperatures[index],
                lineTemperature = line[index],
                precipChance = point.precipChance,
                waterMm = ForecastSummary.waterMm(point.precipMm, point.snowCm),
                isSnow = point.snowCm > 0.05,
                isNight = point.isNight
            )
        }
    }

    fun render(
        points: List<OverlayPoint>,
        dividers: Int,
        colors: OverlayChartColors,
        widthDp: Float,
        heightDp: Float,
        density: Float,
        maxBitmapBytes: Int,
        formatTemperature: (Int) -> String
    ): Bitmap? {
        if (points.isEmpty()) return null
        val (width, height) = ForecastChartRenderer.calculateTargetSize(
            (widthDp * density).toInt(), (heightDp * density).toInt(), Bitmap.Config.ARGB_8888, maxBitmapBytes
        )
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Bitmap pixels per dp; below the screen density when the memory limit shrinks the bitmap.
        val dp = height / heightDp
        val top = 2f * dp
        val bottom = height - 1f * dp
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
        stroke.strokeWidth = 1f * dp
        for (index in 1 until dividers) {
            val x = width.toFloat() * index / dividers
            canvas.drawLine(x, top, x, bottom, stroke)
        }

        fun chanceY(point: OverlayPoint) = bottom - point.precipChance.coerceIn(0, 100) / 100f * plotHeight
        val chance = Path().apply {
            moveTo(0f, chanceY(points.first()))
            appendMonotoneCubicSegments(
                listOf(PointF(0f, chanceY(points.first()))) + points.map { PointF(it.x * width, chanceY(it)) }
            )
            lineTo(width.toFloat(), chanceY(points.last()))
        }
        // Pale and dashed, so it is not taken for the amount.
        stroke.color = ColorUtils.setAlphaComponent(colors.rain, 153)
        stroke.strokeWidth = 1f * dp
        stroke.pathEffect = DashPathEffect(floatArrayOf(3f * dp, 4f * dp), 0f)
        canvas.drawPath(chance, stroke)
        stroke.pathEffect = null

        val bars = ForecastSummary.barShares(points.map { it.waterMm }) { points[it].group(dividers) }
        points.forEachIndexed { index, point ->
            if (point.waterMm <= 0.0) return@forEachIndexed
            val barHeight = (bars[index] * plotHeight * MAX_BAR_SHARE).coerceAtLeast(1.5f * dp)
            fill.color = ColorUtils.setAlphaComponent(if (point.isSnow) colors.snow else colors.rain, 242)
            canvas.drawRect(point.x * width - step * 0.3f, bottom - barHeight, point.x * width + step * 0.3f, bottom, fill)
        }

        val hasLabels = heightDp >= MIN_LABELLED_HEIGHT_DP
        // Room for a label above the highest point and below the lowest one.
        val labelRoom = if (hasLabels) (LABEL_SIZE_DP + 3f) * dp else 3f * dp
        val lineTop = top + labelRoom
        val lineBottom = bottom - labelRoom
        val heights = ForecastSummary.temperatureShares(points.map { it.lineTemperature })
        val line = points.mapIndexed { index, point ->
            PointF(point.x * width, lineBottom - heights[index] * (lineBottom - lineTop))
        }
        stroke.color = colors.temperature
        stroke.strokeWidth = 2.5f * dp
        canvas.drawPath(
            Path().apply {
                moveTo(line.first().x, line.first().y)
                appendMonotoneCubicSegments(line)
            },
            stroke
        )
        if (hasLabels) drawExtremes(canvas, points, line, dividers, colors, formatTemperature, dp)
        return bitmap
    }

    /** Highs are written above the line and lows below it: one pair per day, or one for the whole hourly chart. */
    private fun drawExtremes(
        canvas: Canvas,
        points: List<OverlayPoint>,
        line: List<PointF>,
        dividers: Int,
        colors: OverlayChartColors,
        formatTemperature: (Int) -> String,
        dp: Float
    ) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = LABEL_SIZE_DP * dp
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val outline = Paint(text).apply {
            color = if (colors.isLight) 0xE6FFFFFF.toInt() else 0xB3001433.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * dp
            strokeJoin = Paint.Join.ROUND
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.temperature }
        val drawn = mutableListOf<RectF>()
        // The most extreme values go first, so they win when neighbouring days' labels would overlap.
        val temperatures = points.map { it.temperature }
        val extremes = ForecastSummary.extremes(temperatures) { points[it].group(dividers) }
            .sortedBy { (index, isHigh) -> if (isHigh) -temperatures[index] else temperatures[index] }
        val (highs, lows) = extremes.partition { it.second }
        for ((index, isHigh) in highs + lows) {
            val point = line[index]
            val label = formatTemperature(temperatures[index].roundToInt())
            val half = text.measureText(label) / 2f + dp
            val x = point.x.coerceIn(half, (canvas.width - half).coerceAtLeast(half))
            val baseline = if (isHigh) point.y - 5f * dp else point.y + (LABEL_SIZE_DP + 2f) * dp
            val bounds = RectF(x - half, baseline - LABEL_SIZE_DP * dp, x + half, baseline)
            if (drawn.any { RectF.intersects(it, bounds) }) continue
            drawn += bounds
            canvas.drawCircle(point.x, point.y, 3f * dp, dot)
            text.color = ForecastChartRenderer.temperatureLabelColor(temperatures[index].roundToInt(), colors.isLight)
            canvas.drawText(label, x, baseline, outline)
            canvas.drawText(label, x, baseline, text)
        }
    }
}
