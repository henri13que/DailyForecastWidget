package com.example.wuwidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.wuwidget.data.DayForecastItem
import com.example.wuwidget.data.ForecastChartPoint
import com.example.wuwidget.data.HourForecastItem
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import java.util.Locale

enum class TemperatureChartStyle { DAILY_COURSE, DAY_AND_NIGHT }

object ForecastChartRenderer {

    private const val DEFAULT_BG_HEX = "#14191F"

    fun drawDashedComparisonLine(
        canvas: Canvas,
        points: List<PointF>,
        uiScale: Float
    ) {
        if (points.size < 2) return
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#70A0B0C0")
            strokeWidth = maxOf(1.5f, 2.5f * uiScale)
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(8f * uiScale, 6f * uiScale), 0f)
        }
        val path = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        canvas.drawPath(path, dashPaint)
    }

    fun renderChartBitmap(
        days: List<DayForecastItem>,
        chartPoints: List<ForecastChartPoint> = emptyList(),
        widthPx: Int = 900,
        heightPx: Int = 220,
        config: Bitmap.Config = Bitmap.Config.ARGB_8888,
        maxBitmapBytes: Int = 250 * 1024,
        backgroundColor: Int? = null,
        isLightBackground: Boolean = backgroundColor == Color.WHITE,
        temperatureChartStyle: TemperatureChartStyle = TemperatureChartStyle.DAILY_COURSE,
        isFahrenheit: Boolean = false
    ): Bitmap {
        val (targetW, targetH) = calculateTargetSize(
            widthPx = widthPx,
            heightPx = heightPx,
            config = config,
            maxBitmapBytes = maxBitmapBytes
        )

        val bitmap = Bitmap.createBitmap(targetW, targetH, config)
        val canvas = Canvas(bitmap)

        if (config == Bitmap.Config.RGB_565) {
            canvas.drawColor(backgroundColor ?: Color.parseColor(DEFAULT_BG_HEX))
        } else if (backgroundColor != null) {
            canvas.drawColor(backgroundColor)
        }

        if (days.isEmpty()) return bitmap

        val uiScale = minOf(targetW / 900f, targetH / 200f).coerceIn(0.4f, 1.5f)

        // Use nearly the full chart width; edge labels are clamped inside the plot.
        val padLeft = 8f * uiScale
        val padRight = 8f * uiScale
        val padTop = maxOf(10f, targetH * 0.12f)
        val padBottom = maxOf(22f, targetH * 0.28f)
        val chartW = (targetW - padLeft - padRight).coerceAtLeast(40f)
        val chartH = (targetH - padTop - padBottom).coerceAtLeast(24f)
        val bottomY = padTop + chartH
        val rightX = targetW - padRight

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#E2E8F0") else Color.parseColor("#2A3540")
            strokeWidth = maxOf(1f, 1.5f * uiScale)
        }
        val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#94A3B8") else Color.parseColor("#60717D")
            strokeWidth = maxOf(0.8f, uiScale)
            style = Paint.Style.STROKE
        }
        for (i in 0..3) {
            val y = padTop + (chartH / 3f) * i
            canvas.drawLine(padLeft, y, rightX, y, gridPaint)
        }

        val slots = days.flatMap { day ->
            listOf(
                day.daySlot ?: com.example.wuwidget.data.SlotForecast(
                    "ДН", day.tempMax, day.windSpeed, day.windDirDeg, day.precipChance, day.cloudCover, day.dayIconCode
                ),
                day.nightSlot ?: com.example.wuwidget.data.SlotForecast(
                    "НЧ", day.tempMin, day.windSpeed, day.windDirDeg, day.precipChance, day.cloudCover, day.nightIconCode
                )
            )
        }
        val plotPoints = if (chartPoints.isNotEmpty()) {
            chartPoints
        } else {
            slots.mapIndexed { index, slot ->
                ForecastChartPoint(
                    dayIndex = index / 2,
                    hour = if (index % 2 == 0) 7 else 19,
                    timeLabel = if (index % 2 == 0) "07:00" else "19:00",
                    temperature = slot.temp,
                    precipChance = slot.precipChance,
                    isNight = index % 2 == 1
                )
            }
        }

        val nightShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#14334155") else Color.parseColor("#2A334155")
            style = Paint.Style.FILL
        }
        val stepXDaily = chartW / plotPoints.size.toFloat()
        for (i in plotPoints.indices) {
            val point = plotPoints[i]
            if (point.isNight) {
                val left = padLeft + stepXDaily * i
                val right = left + stepXDaily
                canvas.drawRect(left, padTop, right, bottomY, nightShadowPaint)
            }
        }
        val rawMin = plotPoints.minOf { it.temperature }.toFloat()
        val rawMax = plotPoints.maxOf { it.temperature }.toFloat()
        val span = (rawMax - rawMin).coerceAtLeast(4f)
        // Keep the temperature curve tall; extremum labels are placed inside the plot.
        val margin = maxOf(1.5f, span * 0.10f)
        val minT = floor((rawMin - margin).toDouble()).toFloat()
        val maxT = ceil((rawMax + margin).toDouble()).toFloat()
        val tempRange = (maxT - minT).coerceAtLeast(1f)

        fun yForTemp(temp: Float): Float {
            val norm = (temp - minT) / tempRange
            return (bottomY - norm * chartH).coerceIn(padTop, bottomY)
        }

        if (minT < 0f && maxT > 0f) {
            val zeroY = yForTemp(0f)
            canvas.drawLine(padLeft, zeroY, rightX, zeroY, zeroLinePaint)
        }


        val dayStepX = chartW / days.size.toFloat()
        val dayDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#CBD5E1") else Color.parseColor("#455A64")
            strokeWidth = maxOf(1f, 1.5f * uiScale)
        }
        val slotDividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#E2E8F0") else Color.parseColor("#26323D")
            strokeWidth = maxOf(1f, uiScale)
            pathEffect = DashPathEffect(floatArrayOf(5f * uiScale, 5f * uiScale), 0f)
        }
        for (i in 0..days.size) {
            val x = padLeft + dayStepX * i
            canvas.drawLine(x, padTop, x, bottomY, dayDividerPaint)
            if (i < days.size) {
                canvas.drawLine(x + dayStepX / 2f, padTop, x + dayStepX / 2f, bottomY, slotDividerPaint)
            }
        }

        fun xForPoint(point: ForecastChartPoint): Float {
            val withinDay = (point.hour.coerceIn(0, 23) + 0.5f) / 24f
            return padLeft + dayStepX * point.dayIndex.coerceIn(0, days.lastIndex) +
                dayStepX * withinDay
        }

        val precipPoints = plotPoints.map { point ->
            val ratio = point.precipChance.coerceIn(0, 100) / 100f
            val y = (bottomY - ratio * chartH).coerceIn(padTop, bottomY)
            PointF(xForPoint(point), y)
        }

        val precipFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padTop, 0f, bottomY,
                if (isLightBackground) Color.parseColor("#3D0284C7") else Color.parseColor("#551E88E5"),
                if (isLightBackground) Color.parseColor("#0A0284C7") else Color.parseColor("#121E88E5"),
                Shader.TileMode.CLAMP
            )
        }
        val precipStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#0284C7") else Color.parseColor("#29B6F6")
            strokeWidth = maxOf(1.5f, 3f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val precipLinePath = Path().apply {
            moveTo(padLeft, precipPoints.first().y)
            lineTo(precipPoints.first().x, precipPoints.first().y)
            precipPoints.drop(1).forEach { lineTo(it.x, it.y) }
            lineTo(rightX, precipPoints.last().y)
        }

        val precipFillPath = Path(precipLinePath).apply {
            lineTo(rightX, bottomY)
            lineTo(padLeft, bottomY)
            close()
        }

        canvas.drawPath(precipFillPath, precipFillPaint)
        canvas.drawPath(precipLinePath, precipStrokePaint)

        val maxPoints: List<PointF>
        val minPoints: List<PointF>
        if (temperatureChartStyle == TemperatureChartStyle.DAY_AND_NIGHT) {
            maxPoints = plotPoints.filterNot { it.isNight }.map { point ->
                PointF(xForPoint(point), yForTemp(point.temperature.toFloat()))
            }
            minPoints = plotPoints.filter { it.isNight }.map { point ->
                PointF(xForPoint(point), yForTemp(point.temperature.toFloat()))
            }
        } else {
            maxPoints = plotPoints.map { point ->
                PointF(xForPoint(point), yForTemp(point.temperature.toFloat()))
            }
            minPoints = emptyList()
        }

        val tempBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padTop, 0f, bottomY,
                Color.parseColor("#24EF5350"),
                Color.parseColor("#2480CBC4"),
                Shader.TileMode.CLAMP
            )
        }
        val tempBandPath = if (temperatureChartStyle == TemperatureChartStyle.DAY_AND_NIGHT && maxPoints.isNotEmpty() && minPoints.isNotEmpty()) {
            Path().apply {
                moveTo(maxPoints.first().x, maxPoints.first().y)
                appendMonotoneCubicSegments(maxPoints)
                lineTo(minPoints.last().x, minPoints.last().y)
                appendMonotoneCubicSegments(minPoints.asReversed())
                close()
            }
        } else {
            Path()
        }
        if (temperatureChartStyle == TemperatureChartStyle.DAY_AND_NIGHT && maxPoints.isNotEmpty() && minPoints.isNotEmpty()) {
            canvas.drawPath(tempBandPath, tempBandPaint)
        }

        val minLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#80CBC4")
            strokeWidth = maxOf(2f, 4f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val minDotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#80CBC4")
            style = Paint.Style.FILL
        }
        val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        if (temperatureChartStyle == TemperatureChartStyle.DAY_AND_NIGHT && minPoints.isNotEmpty()) {
            val nightPath = Path().apply {
                moveTo(minPoints.first().x, minPoints.first().y)
                minPoints.drop(1).forEach { lineTo(it.x, it.y) }
            }
            canvas.drawPath(nightPath, minLinePaint)
            val nightOuterRadius = maxOf(4f, 7.5f * uiScale)
            for (point in minPoints) {
                canvas.drawCircle(point.x, point.y, nightOuterRadius, minDotOuterPaint)
                canvas.drawCircle(point.x, point.y, maxOf(2f, 3.5f * uiScale), dotInnerPaint)
            }
        }

        val maxLineColor = if (isLightBackground) Color.parseColor("#DC2626") else Color.parseColor("#EF5350")
        val maxLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = maxLineColor
            strokeWidth = maxOf(2f, 4.5f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val maxDotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = maxLineColor
            style = Paint.Style.FILL
        }

        if (maxPoints.isEmpty()) return bitmap

        val maxPath = Path().apply {
            moveTo(maxPoints.first().x, maxPoints.first().y)
            appendMonotoneCubicSegments(maxPoints)
        }
        canvas.drawPath(maxPath, maxLinePaint)
        val maxOuterR = maxOf(4.5f, 8.5f * uiScale)
        val maxInnerR = maxOf(2f, 4f * uiScale)
        if (temperatureChartStyle == TemperatureChartStyle.DAY_AND_NIGHT) {
            // Alternate day/night chart style keeps its separate phase markers.
            for (point in maxPoints) {
                canvas.drawCircle(point.x, point.y, maxOuterR, maxDotOuterPaint)
                canvas.drawCircle(point.x, point.y, maxInnerR, dotInnerPaint)
            }
        } else {
            // Five-day overview: keep the hourly curve, but mark and label only each day's high and low.
            val rawExtrema = plotPoints.indices.groupBy { plotPoints[it].dayIndex }
                .values
                .flatMap { indices ->
                    val highIndex = indices.maxByOrNull { plotPoints[it].temperature }
                    val lowIndex = indices.minByOrNull { plotPoints[it].temperature }
                    listOfNotNull(highIndex?.let { it to true }, lowIndex?.let { it to false })
                        .distinctBy { it.first }
                }
                .sortedBy { it.first }

            val extrema = mutableListOf<Pair<Int, Boolean>>()
            for (item in rawExtrema) {
                if (extrema.isEmpty() || item.first - extrema.last().first > 3) {
                    extrema.add(item)
                }
            }

            val valueLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightBackground) Color.parseColor("#0F172A") else Color.WHITE
                textSize = maxOf(15f, 24f * uiScale)
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                if (!isLightBackground) {
                    setShadowLayer(3.5f * uiScale, 0f, 1.5f * uiScale, Color.BLACK)
                }
            }
            val markerRadius = maxOf(4.5f, 8f * uiScale)
            for ((index, isHigh) in extrema) {
                val point = maxPoints[index]
                canvas.drawCircle(point.x, point.y, markerRadius, maxDotOuterPaint)
                canvas.drawCircle(point.x, point.y, maxOf(2f, 3.5f * uiScale), dotInnerPaint)
                val labelY = if (isHigh) {
                    (point.y + markerRadius + valueLabelPaint.textSize)
                        .coerceAtMost(bottomY - 2f * uiScale)
                } else {
                    (point.y - markerRadius - 4f * uiScale)
                        .coerceAtLeast(padTop + valueLabelPaint.textSize)
                }
                val temperature = plotPoints[index].temperature
                val displayTemp = if (isFahrenheit) (temperature * 9.0 / 5.0 + 32.0).roundToInt() else temperature
                valueLabelPaint.color = temperatureLabelColor(temperature, isLightBackground)
                val labelText = "${displayTemp}°"
                val labelX = point.x.coerceIn(
                    padLeft + valueLabelPaint.measureText(labelText) / 2f + 2f * uiScale,
                    rightX - valueLabelPaint.measureText(labelText) / 2f - 2f * uiScale
                )
                drawTemperatureLabel(
                    canvas = canvas,
                    text = labelText,
                    x = labelX,
                    y = labelY,
                    paint = valueLabelPaint,
                    temperature = temperature,
                    uiScale = uiScale,
                    isLightBackground = isLightBackground
                )
            }

            val precipitationLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightBackground) Color.parseColor("#0369A1") else Color.parseColor("#29B6F6")
                textSize = maxOf(11f, 17f * uiScale)
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                if (!isLightBackground) {
                    setShadowLayer(2f * uiScale, 0f, 1f * uiScale, Color.BLACK)
                }
            }
            val precipitationDayLabels = days.mapIndexedNotNull { dayIndex, day ->
                val rainMm = day.precipMm.coerceAtLeast(0.0)
                val snowCm = day.snowCm.coerceAtLeast(0.0)
                val rainScore = rainMm
                val snowScore = snowCm * 2.0
                val amountLabel = when {
                    snowCm > 0.5 && snowScore >= rainScore ->
                        String.format(Locale.getDefault(), "%.1f cm", snowCm)
                    rainMm > 1.0 ->
                        String.format(Locale.getDefault(), "%.1f mm", rainMm)
                    else -> null
                }
                amountLabel?.let {
                    val thunder = day.dayIconCode == 4 || day.nightIconCode == 4
                    dayIndex to precipitationMarker(
                        isSnow = snowCm > 0.5 && snowScore >= rainScore,
                        amount = if (snowCm > 0.5 && snowScore >= rainScore) snowCm else rainMm,
                        isThunder = thunder
                    ).plus(" $it")
                }
            }
            for ((dayIndex, amountLabel) in precipitationDayLabels) {
                val centerX = padLeft + dayStepX * dayIndex + dayStepX / 2f
                val labelY = bottomY + precipitationLabelPaint.textSize + 4f * uiScale
                val labelX = centerX.coerceIn(
                    padLeft + precipitationLabelPaint.measureText(amountLabel) / 2f + 2f * uiScale,
                    rightX - precipitationLabelPaint.measureText(amountLabel) / 2f - 2f * uiScale
                )
                canvas.drawText(amountLabel, labelX, labelY, precipitationLabelPaint)
            }
        }

        return bitmap
    }

    fun renderHourlyChartBitmap(
        hourlyItems: List<HourForecastItem>,
        widthPx: Int = 900,
        heightPx: Int = 220,
        config: Bitmap.Config = Bitmap.Config.ARGB_8888,
        maxBitmapBytes: Int = 250 * 1024,
        backgroundColor: Int? = null,
        isLightBackground: Boolean = backgroundColor == Color.WHITE,
        isFahrenheit: Boolean = false
    ): Bitmap {
        val (targetW, targetH) = calculateTargetSize(
            widthPx = widthPx,
            heightPx = heightPx,
            config = config,
            maxBitmapBytes = maxBitmapBytes
        )

        val bitmap = Bitmap.createBitmap(targetW, targetH, config)
        val canvas = Canvas(bitmap)

        if (config == Bitmap.Config.RGB_565) {
            canvas.drawColor(backgroundColor ?: Color.parseColor(DEFAULT_BG_HEX))
        } else if (backgroundColor != null) {
            canvas.drawColor(backgroundColor)
        }

        if (hourlyItems.isEmpty()) return bitmap

        val uiScale = minOf(targetW / 900f, targetH / 200f).coerceIn(0.4f, 1.5f)

        // Use nearly the full chart width; edge labels are clamped inside the plot.
        val padLeft = 8f * uiScale
        val padRight = 8f * uiScale
        val padTop = maxOf(10f, targetH * 0.12f)
        val padBottom = maxOf(20f, targetH * 0.25f)
        val chartW = (targetW - padLeft - padRight).coerceAtLeast(40f)
        val chartH = (targetH - padTop - padBottom).coerceAtLeast(24f)
        val bottomY = padTop + chartH
        val rightX = targetW - padRight

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#E2E8F0") else Color.parseColor("#2A3540")
            strokeWidth = maxOf(1f, 1.5f * uiScale)
        }
        for (i in 0..3) {
            val y = padTop + (chartH / 3f) * i
            canvas.drawLine(padLeft, y, rightX, y, gridPaint)
        }

        val nightShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#14334155") else Color.parseColor("#2A334155")
            style = Paint.Style.FILL
        }
        val stepXHourly = chartW / hourlyItems.size.toFloat()
        for (i in hourlyItems.indices) {
            val item = hourlyItems[i]
            val hour = item.timeLabel.substringBefore(":").toIntOrNull() ?: 0
            val isNight = item.isNight ?: (hour < 7 || hour >= 19)
            if (isNight) {
                val left = padLeft + stepXHourly * i
                val right = left + stepXHourly
                canvas.drawRect(left, padTop, right, bottomY, nightShadowPaint)
            }
        }

        val rawMin = hourlyItems.minOf { it.temp }.toFloat()
        val rawMax = hourlyItems.maxOf { it.temp }.toFloat()
        val span = (rawMax - rawMin).coerceAtLeast(4f)
        val margin = maxOf(2f, span * 0.15f)
        val minT = floor((rawMin - margin).toDouble()).toFloat()
        val maxT = ceil((rawMax + margin).toDouble()).toFloat()
        val tempRange = (maxT - minT).coerceAtLeast(1f)

        fun yForTemp(temp: Float): Float {
            val norm = (temp - minT) / tempRange
            return (bottomY - norm * chartH).coerceIn(padTop, bottomY)
        }

        if (minT < 0f && maxT > 0f) {
            val zeroY = yForTemp(0f)
            val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightBackground) Color.parseColor("#94A3B8") else Color.parseColor("#60717D")
                strokeWidth = maxOf(0.8f, uiScale)
                style = Paint.Style.STROKE
            }
            canvas.drawLine(padLeft, zeroY, rightX, zeroY, zeroLinePaint)
        }


        val stepX = chartW / hourlyItems.size.toFloat()
        fun xForIndex(i: Int): Float = padLeft + stepX * i + stepX / 2f

        val precipPoints = hourlyItems.mapIndexed { idx, item ->
            val x = xForIndex(idx)
            val ratio = item.precipChance.coerceIn(0, 100) / 100f
            val y = (bottomY - ratio * chartH).coerceIn(padTop, bottomY)
            PointF(x, y)
        }

        val precipFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padTop, 0f, bottomY,
                if (isLightBackground) Color.parseColor("#3D0284C7") else Color.parseColor("#551E88E5"),
                if (isLightBackground) Color.parseColor("#0A0284C7") else Color.parseColor("#121E88E5"),
                Shader.TileMode.CLAMP
            )
        }
        val precipStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#0284C7") else Color.parseColor("#29B6F6")
            strokeWidth = maxOf(1.5f, 3f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val precipLinePath = Path().apply {
            moveTo(padLeft, precipPoints.first().y)
            lineTo(precipPoints.first().x, precipPoints.first().y)
            precipPoints.drop(1).forEach { lineTo(it.x, it.y) }
            lineTo(rightX, precipPoints.last().y)
        }

        val precipFillPath = Path(precipLinePath).apply {
            lineTo(rightX, bottomY)
            lineTo(padLeft, bottomY)
            close()
        }

        canvas.drawPath(precipFillPath, precipFillPaint)
        canvas.drawPath(precipLinePath, precipStrokePaint)

        val tempPoints = hourlyItems.mapIndexed { idx, item ->
            PointF(xForIndex(idx), yForTemp(item.temp.toFloat()))
        }

        val tempLineColor = if (isLightBackground) Color.parseColor("#DC2626") else Color.parseColor("#EF5350")
        val tempLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tempLineColor
            strokeWidth = maxOf(2f, 4.5f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val tempDotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tempLineColor
            style = Paint.Style.FILL
        }
        val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        val tempPath = Path().apply {
            moveTo(tempPoints.first().x, tempPoints.first().y)
            appendMonotoneCubicSegments(tempPoints)
        }
        canvas.drawPath(tempPath, tempLinePaint)
        val outerR = maxOf(4f, 7.5f * uiScale)
        val innerR = maxOf(1.8f, 3.5f * uiScale)
        val maxIndex = hourlyItems.indices.maxByOrNull { hourlyItems[it].temp } ?: 0
        val minIndex = hourlyItems.indices.minByOrNull { hourlyItems[it].temp } ?: 0
        val indicesToLabel = if (kotlin.math.abs(maxIndex - minIndex) <= 3) {
            listOf(maxIndex)
        } else {
            listOf(maxIndex, minIndex).distinct()
        }
        val temperatureLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = maxOf(14f, 22f * uiScale)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            if (!isLightBackground) {
                setShadowLayer(3.5f * uiScale, 0f, 1.5f * uiScale, Color.BLACK)
            }
        }
        indicesToLabel.forEach { index ->
            val point = tempPoints[index]
            val temperature = hourlyItems[index].temp
            canvas.drawCircle(point.x, point.y, outerR, tempDotOuterPaint)
            canvas.drawCircle(point.x, point.y, innerR, dotInnerPaint)
            temperatureLabelPaint.color = temperatureLabelColor(temperature, isLightBackground)
            val belowY = point.y + temperatureLabelPaint.textSize + 8f * uiScale
            val labelY = if (belowY <= bottomY - 2f * uiScale) {
                belowY
            } else {
                (point.y - 8f * uiScale).coerceAtLeast(padTop + temperatureLabelPaint.textSize)
            }
            val displayTemp = if (isFahrenheit) (temperature * 9.0 / 5.0 + 32.0).roundToInt() else temperature
            val labelText = "${displayTemp}°"
            val labelX = point.x.coerceIn(
                padLeft + temperatureLabelPaint.measureText(labelText) / 2f + 2f * uiScale,
                rightX - temperatureLabelPaint.measureText(labelText) / 2f - 2f * uiScale
            )
            drawTemperatureLabel(
                canvas = canvas,
                text = labelText,
                x = labelX,
                y = labelY,
                paint = temperatureLabelPaint,
                temperature = temperature,
                uiScale = uiScale,
                isLightBackground = isLightBackground
            )
        }

        val totalRainMm = hourlyItems.sumOf { it.precipMm.coerceAtLeast(0.0) }
        val totalSnowCm = hourlyItems.sumOf { it.snowCm.coerceAtLeast(0.0) }
        val rainScore = totalRainMm
        val snowScore = totalSnowCm * 2.0
        val totalPrecipitationLabel = when {
            totalSnowCm > 0.5 && snowScore >= rainScore ->
                precipitationMarker(
                    isSnow = true,
                    amount = totalSnowCm,
                    isThunder = hourlyItems.any { it.iconCode == 4 }
                ) + " " + String.format(Locale.getDefault(), "%.1f cm", totalSnowCm)
            totalRainMm > 1.0 ->
                precipitationMarker(
                    isSnow = false,
                    amount = totalRainMm,
                    isThunder = hourlyItems.any { it.iconCode == 4 }
                ) + " " + String.format(Locale.getDefault(), "%.1f mm", totalRainMm)
            else -> null
        }
        if (totalPrecipitationLabel != null) {
            val precipitationLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightBackground) Color.parseColor("#0369A1") else Color.parseColor("#29B6F6")
                textSize = maxOf(10f, 15f * uiScale)
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                if (!isLightBackground) {
                    setShadowLayer(2f * uiScale, 0f, 1f * uiScale, Color.BLACK)
                }
            }
            val centerX = (padLeft + rightX) / 2f
            val labelY = bottomY + precipitationLabelPaint.textSize + 2f * uiScale
            canvas.drawText(totalPrecipitationLabel, centerX, labelY, precipitationLabelPaint)
        }

        val timeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#334155") else Color.parseColor("#B0BEC5")
            textSize = maxOf(12f, 18f * uiScale)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            if (!isLightBackground) {
                setShadowLayer(2.5f * uiScale, 0f, 1f * uiScale, Color.BLACK)
            }
        }
        val labelIndices = listOf(minIndex, maxIndex).distinct().sorted()
        labelIndices.forEach { index ->
            val timeText = hourlyItems[index].timeLabel
            val textWidth = timeLabelPaint.measureText(timeText)
            val rawX = xForIndex(index)
            val x = rawX.coerceIn(
                padLeft + textWidth / 2f + 2f * uiScale,
                rightX - textWidth / 2f - 2f * uiScale
            )
            canvas.drawText(timeText, x, targetH - 6f * uiScale, timeLabelPaint)
        }

        return bitmap
    }

    fun renderMini6hChartBitmap(
        hourlyItems: List<HourForecastItem>,
        widthPx: Int = 360,
        heightPx: Int = 110,
        config: Bitmap.Config = Bitmap.Config.ARGB_8888,
        maxBitmapBytes: Int = 80 * 1024,
        backgroundColor: Int? = null,
        isLightBackground: Boolean = backgroundColor == Color.WHITE,
        isFahrenheit: Boolean = false
    ): Bitmap {
        val items = hourlyItems.take(6)
        val (targetW, targetH) = calculateTargetSize(
            widthPx = widthPx,
            heightPx = heightPx,
            config = config,
            maxBitmapBytes = maxBitmapBytes
        )
        val bitmap = Bitmap.createBitmap(targetW, targetH, config)
        val canvas = Canvas(bitmap)

        if (config == Bitmap.Config.RGB_565) {
            canvas.drawColor(backgroundColor ?: Color.parseColor(DEFAULT_BG_HEX))
        } else if (backgroundColor != null) {
            canvas.drawColor(backgroundColor)
        }
        if (items.isEmpty()) return bitmap

        val uiScale = minOf(targetW / 360f, targetH / 110f).coerceIn(0.6f, 1.4f)
        val padLeft = 6f * uiScale
        val padRight = 6f * uiScale
        val padTop = 10f * uiScale
        val padBottom = 18f * uiScale
        val chartW = (targetW - padLeft - padRight).coerceAtLeast(30f)
        val chartH = (targetH - padTop - padBottom).coerceAtLeast(18f)
        val bottomY = padTop + chartH
        val rightX = targetW - padRight

        val nightShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#18334155") else Color.parseColor("#2A334155")
            style = Paint.Style.FILL
        }
        val stepX = chartW / items.size.toFloat()
        for (i in items.indices) {
            val item = items[i]
            val hour = item.timeLabel.substringBefore(":").toIntOrNull() ?: 0
            val isNight = item.isNight ?: (hour < 7 || hour >= 19)
            if (isNight) {
                val left = padLeft + stepX * i
                canvas.drawRect(left, padTop, left + stepX, bottomY, nightShadowPaint)
            }
        }

        fun xForIndex(i: Int): Float = padLeft + stepX * i + stepX / 2f

        val precipPoints = items.mapIndexed { idx, item ->
            val ratio = item.precipChance.coerceIn(0, 100) / 100f
            val y = (bottomY - ratio * chartH).coerceIn(padTop, bottomY)
            PointF(xForIndex(idx), y)
        }
        val precipFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f, padTop, 0f, bottomY,
                if (isLightBackground) Color.parseColor("#3D0284C7") else Color.parseColor("#551E88E5"),
                if (isLightBackground) Color.parseColor("#0A0284C7") else Color.parseColor("#101E88E5"),
                Shader.TileMode.CLAMP
            )
        }
        val precipStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#0284C7") else Color.parseColor("#29B6F6")
            strokeWidth = maxOf(1.2f, 2f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val precipLinePath = Path().apply {
            moveTo(padLeft, precipPoints.first().y)
            lineTo(precipPoints.first().x, precipPoints.first().y)
            precipPoints.drop(1).forEach { lineTo(it.x, it.y) }
            lineTo(rightX, precipPoints.last().y)
        }
        val precipFillPath = Path(precipLinePath).apply {
            lineTo(rightX, bottomY)
            lineTo(padLeft, bottomY)
            close()
        }
        canvas.drawPath(precipFillPath, precipFillPaint)
        canvas.drawPath(precipLinePath, precipStrokePaint)

        val rawMin = items.minOf { it.temp }.toFloat()
        val rawMax = items.maxOf { it.temp }.toFloat()
        val span = (rawMax - rawMin).coerceAtLeast(3f)
        val margin = maxOf(1.2f, span * 0.18f)
        val minT = floor((rawMin - margin).toDouble()).toFloat()
        val maxT = ceil((rawMax + margin).toDouble()).toFloat()
        val tempRange = (maxT - minT).coerceAtLeast(1f)
        fun yForTemp(temp: Float): Float {
            val norm = (temp - minT) / tempRange
            return (bottomY - norm * chartH).coerceIn(padTop, bottomY)
        }

        val tempPoints = items.mapIndexed { idx, item ->
            PointF(xForIndex(idx), yForTemp(item.temp.toFloat()))
        }
        val miniTempColor = if (isLightBackground) Color.parseColor("#DC2626") else Color.parseColor("#EF5350")
        val tempLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = miniTempColor
            strokeWidth = maxOf(1.8f, 3.2f * uiScale)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val tempPath = Path().apply {
            moveTo(tempPoints.first().x, tempPoints.first().y)
            appendMonotoneCubicSegments(tempPoints)
        }
        canvas.drawPath(tempPath, tempLinePaint)

        val maxIndex = items.indices.maxByOrNull { items[it].temp } ?: 0
        val minIndex = items.indices.minByOrNull { items[it].temp } ?: 0
        val dotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = miniTempColor
            style = Paint.Style.FILL
        }
        val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val tempLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = maxOf(11f, 16f * uiScale)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val outerR = maxOf(3f, 5f * uiScale)
        val innerR = maxOf(1.5f, 2.3f * uiScale)
        listOf(maxIndex, minIndex).distinct().forEach { idx ->
            val point = tempPoints[idx]
            val temperature = items[idx].temp
            canvas.drawCircle(point.x, point.y, outerR, dotOuterPaint)
            canvas.drawCircle(point.x, point.y, innerR, dotInnerPaint)
            tempLabelPaint.color = temperatureLabelColor(temperature, isLightBackground)
            val displayTemp = if (isFahrenheit) (temperature * 9.0 / 5.0 + 32.0).roundToInt() else temperature
            val labelText = "${displayTemp}°"
            val belowY = point.y + tempLabelPaint.textSize + 4f * uiScale
            val labelY = if (belowY <= bottomY - 1f * uiScale) {
                belowY
            } else {
                (point.y - 5f * uiScale).coerceAtLeast(padTop + tempLabelPaint.textSize)
            }
            val labelX = point.x.coerceIn(
                padLeft + tempLabelPaint.measureText(labelText) / 2f + 2f * uiScale,
                rightX - tempLabelPaint.measureText(labelText) / 2f - 2f * uiScale
            )
            drawTemperatureLabel(
                canvas = canvas,
                text = labelText,
                x = labelX,
                y = labelY,
                paint = tempLabelPaint,
                temperature = temperature,
                uiScale = uiScale,
                isLightBackground = isLightBackground
            )
        }

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#475569") else Color.parseColor("#94A3B8")
            textSize = maxOf(9f, 12.5f * uiScale)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        timePaint.textAlign = Paint.Align.LEFT
        canvas.drawText(items.first().timeLabel, padLeft, targetH - 3f * uiScale, timePaint)
        if (items.size > 1) {
            timePaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(items.last().timeLabel, rightX, targetH - 3f * uiScale, timePaint)
        }

        return bitmap
    }

    fun renderWindRoseBitmap(
        hourlyItems: List<HourForecastItem>,
        currentWindDirDeg: Int? = null,
        widthPx: Int = 240,
        heightPx: Int = 240,
        config: Bitmap.Config = Bitmap.Config.ARGB_8888,
        maxBitmapBytes: Int = 90 * 1024,
        backgroundColor: Int? = null,
        isLightBackground: Boolean = backgroundColor == Color.WHITE,
        isEn: Boolean = false
    ): Bitmap {
        val (targetW, targetH) = calculateTargetSize(
            widthPx = widthPx,
            heightPx = heightPx,
            config = config,
            maxBitmapBytes = maxBitmapBytes
        )
        val bitmap = Bitmap.createBitmap(targetW, targetH, config)
        val canvas = Canvas(bitmap)

        if (config == Bitmap.Config.RGB_565) {
            canvas.drawColor(backgroundColor ?: Color.parseColor(DEFAULT_BG_HEX))
        } else if (backgroundColor != null) {
            canvas.drawColor(backgroundColor)
        }

        val size = minOf(targetW, targetH).toFloat()
        val cx = targetW / 2f
        val cy = targetH / 2f
        val uiScale = (size / 240f).coerceIn(0.55f, 1.5f)
        val labelPad = 18f * uiScale
        val maxR = (size / 2f - labelPad).coerceAtLeast(24f)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#CBD5E1") else Color.parseColor("#334155")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, 1.5f * uiScale)
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#E2E8F0") else Color.parseColor("#26323D")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(0.8f, 1f * uiScale)
        }

        canvas.drawCircle(cx, cy, maxR, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.66f, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.33f, ringPaint)

        for (i in 0 until 8) {
            val angleRad = Math.toRadians((i * 45.0) - 90.0)
            val ex = cx + (maxR * kotlin.math.cos(angleRad)).toFloat()
            val ey = cy + (maxR * kotlin.math.sin(angleRad)).toFloat()
            canvas.drawLine(cx, cy, ex, ey, axisPaint)
        }

        val sectorWeights = FloatArray(8)
        val sectorMaxGust = FloatArray(8)
        hourlyItems.forEach { item ->
            val sector = Math.floorMod(item.windDirDeg + 22, 360) / 45
            val speed = item.windSpeed.coerceAtLeast(1).toFloat()
            sectorWeights[sector] += speed
            val gust = (item.windGusts ?: item.windSpeed).toFloat()
            if (gust > sectorMaxGust[sector]) sectorMaxGust[sector] = gust
        }
        val maxWeight = sectorWeights.maxOrNull()?.coerceAtLeast(1f) ?: 1f

        val petalFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#440284C7") else Color.parseColor("#6629B6F6")
            style = Paint.Style.FILL
        }
        val petalStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#0284C7") else Color.parseColor("#29B6F6")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.2f, 2f * uiScale)
            strokeJoin = Paint.Join.ROUND
        }
        val gustDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#EA580C") else Color.parseColor("#FF9800")
            style = Paint.Style.FILL
        }

        val petalPath = Path()
        for (sector in 0 until 8) {
            val ratio = (sectorWeights[sector] / maxWeight).coerceIn(0f, 1f)
            if (ratio <= 0.02f) continue
            val r = (maxR * (0.22f + 0.78f * ratio)).coerceAtMost(maxR)
            val centerDeg = sector * 45.0 - 90.0
            val a1 = Math.toRadians(centerDeg - 16.0)
            val a2 = Math.toRadians(centerDeg + 16.0)
            val aMid = Math.toRadians(centerDeg)

            petalPath.reset()
            petalPath.moveTo(cx, cy)
            petalPath.lineTo(cx + (r * 0.85f * kotlin.math.cos(a1)).toFloat(), cy + (r * 0.85f * kotlin.math.sin(a1)).toFloat())
            petalPath.lineTo(cx + (r * kotlin.math.cos(aMid)).toFloat(), cy + (r * kotlin.math.sin(aMid)).toFloat())
            petalPath.lineTo(cx + (r * 0.85f * kotlin.math.cos(a2)).toFloat(), cy + (r * 0.85f * kotlin.math.sin(a2)).toFloat())
            petalPath.close()

            canvas.drawPath(petalPath, petalFillPaint)
            canvas.drawPath(petalPath, petalStrokePaint)

            if (sectorMaxGust[sector] >= 45f) {
                val gx = cx + (r * kotlin.math.cos(aMid)).toFloat()
                val gy = cy + (r * kotlin.math.sin(aMid)).toFloat()
                canvas.drawCircle(gx, gy, maxOf(2.5f, 3.5f * uiScale), gustDotPaint)
            }
        }

        val activeDirDeg = currentWindDirDeg ?: hourlyItems.firstOrNull()?.windDirDeg
        if (activeDirDeg != null) {
            val dirRad = Math.toRadians(activeDirDeg.toDouble() - 90.0)
            val arrowR = maxR * 0.88f
            val ax = cx + (arrowR * kotlin.math.cos(dirRad)).toFloat()
            val ay = cy + (arrowR * kotlin.math.sin(dirRad)).toFloat()
            val dirPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightBackground) Color.parseColor("#DC2626") else Color.parseColor("#EF5350")
                strokeWidth = maxOf(2f, 3f * uiScale)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(cx, cy, ax, ay, dirPaint)
            canvas.drawCircle(ax, ay, maxOf(3f, 4.5f * uiScale), dirPaint)
        }
        canvas.drawCircle(cx, cy, maxOf(2.5f, 3.5f * uiScale), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#0F172A") else Color.WHITE
        })

        val dirs = if (isEn) listOf("N", "E", "S", "W") else listOf("С", "В", "Ю", "З")
        val dirAngles = listOf(-90.0, 0.0, 90.0, 180.0)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#334155") else Color.parseColor("#CBD5E1")
            textSize = maxOf(10f, 14f * uiScale)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textMetrics = labelPaint.fontMetrics
        val vOffset = -(textMetrics.ascent + textMetrics.descent) / 2f
        for (idx in dirs.indices) {
            val rad = Math.toRadians(dirAngles[idx])
            val lr = maxR + labelPad * 0.55f
            val lx = cx + (lr * kotlin.math.cos(rad)).toFloat()
            val ly = cy + (lr * kotlin.math.sin(rad)).toFloat() + vOffset
            canvas.drawText(dirs[idx], lx, ly, labelPaint)
        }

        return bitmap
    }

    private fun drawTemperatureLabel(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: Paint,
        @Suppress("UNUSED_PARAMETER") temperature: Int,
        uiScale: Float,
        isLightBackground: Boolean = false
    ) {
        val strokePaint = Paint(paint).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(2f, 3.5f * uiScale)
            color = if (isLightBackground) Color.WHITE else Color.BLACK
            clearShadowLayer()
        }
        canvas.drawText(text, x, y, strokePaint)
        canvas.drawText(text, x, y, paint)
    }

    private fun precipitationMarker(isSnow: Boolean, amount: Double, isThunder: Boolean): String {
        val count = if (isSnow) {
            when {
                amount > 5.0 -> 3
                amount > 2.0 -> 2
                else -> 1
            }
        } else {
            when {
                amount > 10.0 -> 3
                amount > 3.0 -> 2
                else -> 1
            }
        }
        val symbol = if (isSnow) "❄" else "💧"
        return symbol.repeat(count) + if (isThunder) "⚡" else ""
    }

    internal fun temperatureLabelColor(temperature: Int, isLightBackground: Boolean = false): Int {
        if (!isLightBackground) {
            return when {
                temperature == 0 -> Color.WHITE
                temperature in 1..10 -> Color.rgb(165, 214, 167) // светло-зелёный
                temperature in 11..19 -> Color.rgb(129, 199, 132) // яркий светло-зелёный
                temperature in 20..30 -> Color.rgb(255, 183, 77) // яркий оранжевый
                temperature in 31..35 -> Color.rgb(229, 115, 115) // кораллово-красный
                temperature in 36..50 -> Color.rgb(188, 170, 164) // светлый бежево-коричневый
                temperature <= -31 -> Color.rgb(206, 147, 216) // сиреневый
                temperature in -30..-21 -> Color.rgb(186, 104, 200) // ярко-фиолетовый
                temperature in -20..-11 -> Color.rgb(79, 195, 247) // светло-голубой/синий
                temperature in -10..-6 -> Color.rgb(100, 181, 246) // голубой
                else -> Color.rgb(128, 222, 234) // светло-голубой: от -5 до -1
            }
        } else {
            return when {
                temperature == 0 -> Color.rgb(30, 41, 59)
                temperature in 1..10 -> Color.rgb(46, 125, 50)
                temperature in 11..19 -> Color.rgb(27, 94, 32)
                temperature in 20..30 -> Color.rgb(230, 81, 0)
                temperature in 31..35 -> Color.rgb(198, 40, 40)
                temperature in 36..50 -> Color.rgb(109, 76, 65)
                temperature <= -31 -> Color.rgb(123, 31, 162)
                temperature in -30..-21 -> Color.rgb(106, 27, 154)
                temperature in -20..-11 -> Color.rgb(1, 87, 155)
                temperature in -10..-6 -> Color.rgb(2, 136, 209)
                else -> Color.rgb(0, 131, 143)
            }
        }
    }

    internal fun calculateTargetSize(
        widthPx: Int,
        heightPx: Int,
        config: Bitmap.Config,
        maxBitmapBytes: Int,
        minWidthPx: Int = 60,
        minHeightPx: Int = 48
    ): Pair<Int, Int> {
        val bytesPerPixel = if (config == Bitmap.Config.RGB_565) 2 else 4
        return calculateTargetSizeForBytesPerPixel(
            widthPx = widthPx,
            heightPx = heightPx,
            bytesPerPixel = bytesPerPixel,
            maxBitmapBytes = maxBitmapBytes,
            minWidthPx = minWidthPx,
            minHeightPx = minHeightPx
        )
    }

    internal fun calculateTargetSizeForBytesPerPixel(
        widthPx: Int,
        heightPx: Int,
        bytesPerPixel: Int,
        maxBitmapBytes: Int,
        minWidthPx: Int = 60,
        minHeightPx: Int = 48
    ): Pair<Int, Int> {
        val safeW = widthPx.coerceAtLeast(minWidthPx)
        val safeH = heightPx.coerceAtLeast(minHeightPx)
        val safeBpp = bytesPerPixel.coerceAtLeast(2)
        val requestedBytes = safeW.toLong() * safeH.toLong() * safeBpp
        if (requestedBytes <= maxBitmapBytes) return safeW to safeH

        val ratio = sqrt(maxBitmapBytes.toDouble() / requestedBytes.toDouble())
        val scaledW = (safeW * ratio).toInt().coerceAtLeast(minWidthPx.coerceAtMost(safeW))
        val scaledH = (safeH * ratio).toInt().coerceAtLeast(minHeightPx.coerceAtMost(safeH))
        return scaledW to scaledH
    }

    internal fun Path.appendMonotoneCubicSegments(points: List<PointF>) {
        val n = points.size
        if (n < 2) return
        if (n == 2) {
            lineTo(points[1].x, points[1].y)
            return
        }

        val d = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            val dx = points[i + 1].x - points[i].x
            d[i] = if (abs(dx) > 1e-6f) (points[i + 1].y - points[i].y) / dx else 0f
        }

        val m = FloatArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) {
            m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) * 0.5f
        }

        for (i in 0 until n - 1) {
            if (abs(d[i]) < 1e-6f) {
                m[i] = 0f
                m[i + 1] = 0f
            } else {
                val alpha = m[i] / d[i]
                val beta = m[i + 1] / d[i]
                val h = hypot(alpha, beta)
                if (h > 3f) {
                    val tau = 3f / h
                    m[i] = tau * alpha * d[i]
                    m[i + 1] = tau * beta * d[i]
                }
            }
        }

        for (i in 0 until n - 1) {
            val p0 = points[i]
            val p1 = points[i + 1]
            val dx = (p1.x - p0.x) / 3f
            cubicTo(
                p0.x + dx, p0.y + m[i] * dx,
                p1.x - dx, p1.y - m[i + 1] * dx,
                p1.x, p1.y
            )
        }
    }
}
