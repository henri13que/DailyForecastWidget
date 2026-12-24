package com.example.wuwidget.data

import kotlin.math.abs

/** Smooths an hourly temperature line for drawing without moving its highs and lows. */
internal object SmoothLine {
    /** Changes shorter than about a third of a day fade; the daily rise and fall stays. */
    private const val STIFFNESS = 4.0
    private const val PINNED = 1e6
    private const val PEAK_HOURS = 3

    /** The line may differ from the forecast by this much, so a sudden cold front is not hidden. */
    private const val MAX_DIFFERENCE = 1.0
    private const val MAX_ROUNDS = 10

    /**
     * The line passes exactly through the highest and lowest value of every [group] and never leaves that group's range.
     * Between them it is the smoothest curve near the values (a Whittaker smoother).
     */
    fun of(values: List<Double>, group: (Int) -> Int = { 0 }): List<Double> {
        val n = values.size
        if (n < 3) return values
        val groups = values.indices.groupBy(group).values
        val pinned = groups.flatMap { indices -> listOf(indices.maxBy { values[it] }, indices.minBy { values[it] }) }.toSet()
        val weights = DoubleArray(n) { i ->
            when {
                i in pinned -> PINNED
                // One hour is often a little above its neighbours; they give way, so the peak is round and not a spike.
                pinned.any { abs(it - i) <= PEAK_HOURS } -> 0.1
                else -> 1.0
            }
        }
        // A pinned peak or valley must also be level, or the curve would go on past it.
        val level = pinned.filter { i ->
            i in 1 until n - 1 && (values[i] - values[i - 1]) * (values[i + 1] - values[i]) <= 0
        }
        var line = solve(values, weights, level)
        for (round in 0 until MAX_ROUNDS) {
            val far = values.indices.filter { it !in pinned && abs(line[it] - values[it]) > MAX_DIFFERENCE }
            if (far.isEmpty()) break
            far.forEach { weights[it] *= 3.0 }
            line = solve(values, weights, level)
        }
        for (indices in groups) {
            val lowest = indices.minOf { values[it] }
            val highest = indices.maxOf { values[it] }
            for (i in indices) line[i] = if (i in pinned) values[i] else line[i].coerceIn(lowest, highest)
        }
        return line.toList()
    }

    /** Minimises the weighted distance to the values plus the bending; the matrix has two diagonals on each side. */
    private fun solve(values: List<Double>, weights: DoubleArray, level: List<Int>): DoubleArray {
        val n = values.size
        // rows[d][i] is the element at row i + d, column i.
        val rows = Array(3) { DoubleArray(n) }
        fun add(first: Int, factors: DoubleArray, weight: Double) {
            for (a in factors.indices) for (b in 0..a) rows[a - b][first + b] += weight * factors[a] * factors[b]
        }
        for (i in 0 until n) rows[0][i] += weights[i]
        for (i in 0..n - 3) add(i, doubleArrayOf(1.0, -2.0, 1.0), STIFFNESS)
        for (i in level) add(i - 1, doubleArrayOf(-1.0, 0.0, 1.0), STIFFNESS * 10)

        val result = DoubleArray(n) { weights[it] * values[it] }
        for (i in 0 until n) {
            for (d in 1..2) {
                if (i + d >= n) break
                val factor = rows[d][i] / rows[0][i]
                for (e in d..2) if (i + e < n) rows[e - d][i + d] -= factor * rows[e][i]
                result[i + d] -= factor * result[i]
            }
        }
        for (i in n - 1 downTo 0) {
            for (d in 1..2) if (i + d < n) result[i] -= rows[d][i] * result[i + d]
            result[i] /= rows[0][i]
        }
        return result
    }
}
