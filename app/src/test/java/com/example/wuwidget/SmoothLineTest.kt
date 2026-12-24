package com.example.wuwidget

import com.example.wuwidget.data.SmoothLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class SmoothLineTest {
    private val noisy = List(120) { 2 + 1.3 * sin((it - 9) / 24.0 * 2 * Math.PI) + 0.25 * sin(it * 1.9) + 0.15 * sin(it * 2.7) }

    private fun bending(line: List<Double>) = line.windowed(3).sumOf { (a, b, c) -> abs(a - 2 * b + c) }

    @Test
    fun lineIsMuchSmootherButKeepsEveryHighAndLow() {
        val line = SmoothLine.of(noisy) { it / 24 }
        assertTrue("${bending(line)} of ${bending(noisy)}", bending(line) < bending(noisy) / 3)
        for (day in noisy.indices.groupBy { it / 24 }.values) {
            val high = day.maxBy { noisy[it] }
            val low = day.minBy { noisy[it] }
            assertEquals(noisy[high], line[high], 0.0)
            assertEquals(noisy[low], line[low], 0.0)
            assertEquals(noisy[high], day.maxOf { line[it] }, 0.0)
            assertEquals(noisy[low], day.minOf { line[it] }, 0.0)
        }
    }

    @Test
    fun suddenColdFrontStaysVisible() {
        val front = List(24) { if (it < 12) 20.0 + it * 0.1 else 10.0 - it * 0.1 }
        SmoothLine.of(front).zip(front) { line, real -> assertEquals(real, line, 1.1) }
    }

    @Test
    fun straightAndShortLinesDoNotChange() {
        val straight = List(24) { it * 0.5 }
        SmoothLine.of(straight).zip(straight) { line, real -> assertEquals(real, line, 1e-6) }
        assertEquals(listOf(1.0, 5.0), SmoothLine.of(listOf(1.0, 5.0)))
        assertEquals(emptyList<Double>(), SmoothLine.of(emptyList()))
        assertEquals(List(24) { 3.0 }, SmoothLine.of(List(24) { 3.0 }))
    }
}
