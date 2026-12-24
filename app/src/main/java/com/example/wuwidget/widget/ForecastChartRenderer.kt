package com.example.wuwidget.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Typeface
import com.example.wuwidget.data.HourForecastItem
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

object ForecastChartRenderer {

    private const val DEFAULT_BG_HEX = "#14191F"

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
            color = if (isLightBackground) Color.parseColor("#CBD5E1") else Color.parseColor("#73FFFFFF")
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1f, 1.5f * uiScale)
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLightBackground) Color.parseColor("#E2E8F0") else Color.parseColor("#33FFFFFF")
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
