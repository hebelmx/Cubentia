package dev.cubentia.domain.recognition.freeface

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Numeric helpers of the free-order face scan, written to give the same numbers as the PC spike
 * (`tools/quick-scan-freeface-spike/freeface.py`): its CIELAB conversion and lightness-discounted distance, the
 * median, and a min-cost assignment. The operation order is the spike's, so do not "simplify" the arithmetic.
 */
internal object FreeFaceMath {
    private const val INF = Double.MAX_VALUE
    private const val SRGB_MAX = 255.0
    private const val LIGHTNESS_WEIGHT = 0.25

    /** sRGB in `0..255` to CIELAB `[L, a, b]`, not clamped (the spike's `rgb2lab`). */
    fun rgbToLab(
        r: Double,
        g: Double,
        b: Double,
    ): DoubleArray {
        val lr = linear(r / SRGB_MAX)
        val lg = linear(g / SRGB_MAX)
        val lb = linear(b / SRGB_MAX)
        val fx = labF((0.4124 * lr + 0.3576 * lg + 0.1805 * lb) / 0.9505)
        val fy = labF((0.2126 * lr + 0.7152 * lg + 0.0722 * lb) / 1.0)
        val fz = labF((0.0193 * lr + 0.1192 * lg + 0.9505 * lb) / 1.089)
        return doubleArrayOf(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
    }

    private fun linear(c: Double): Double = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun labF(t: Double): Double = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116

    /** Color distance with lightness counted a quarter: lighting changes lightness far more than hue. */
    fun distance(
        x: DoubleArray,
        y: DoubleArray,
    ): Double {
        val dl = x[0] - y[0]
        val da = x[1] - y[1]
        val db = x[2] - y[2]
        return sqrt(LIGHTNESS_WEIGHT * (dl * dl) + da * da + db * db)
    }

    /** Index of the entry of [palette] nearest to [lab] (the first one on a tie). */
    fun nearest(
        lab: DoubleArray,
        palette: Array<DoubleArray>,
    ): Int {
        var best = 0
        var bestDistance = distance(lab, palette[0])
        for (j in 1 until palette.size) {
            val d = distance(lab, palette[j])
            if (d < bestDistance) {
                bestDistance = d
                best = j
            }
        }
        return best
    }

    /** Median of the first [count] values of [values]; sorts that part of the array in place. */
    fun median(
        values: DoubleArray,
        count: Int = values.size,
    ): Double {
        values.sort(0, count)
        val mid = count / 2
        return if (count % 2 == 1) values[mid] else (values[mid - 1] + values[mid]) / 2
    }

    /** Min-cost assignment of every row of the square [cost] to its own column (Hungarian method): column per row. */
    fun assign(cost: Array<DoubleArray>): IntArray {
        val n = cost.size
        val rowPotential = DoubleArray(n + 1)
        val columnPotential = DoubleArray(n + 1)
        val rowOfColumn = IntArray(n + 1)
        val previous = IntArray(n + 1)
        for (row in 1..n) {
            rowOfColumn[0] = row
            var column = 0
            val slack = DoubleArray(n + 1) { INF }
            val used = BooleanArray(n + 1)
            do {
                used[column] = true
                val current = rowOfColumn[column]
                var delta = INF
                var next = 0
                for (j in 1..n) {
                    if (used[j]) continue
                    val reduced = cost[current - 1][j - 1] - rowPotential[current] - columnPotential[j]
                    if (reduced < slack[j]) {
                        slack[j] = reduced
                        previous[j] = column
                    }
                    if (slack[j] < delta) {
                        delta = slack[j]
                        next = j
                    }
                }
                for (j in 0..n) {
                    if (used[j]) {
                        rowPotential[rowOfColumn[j]] += delta
                        columnPotential[j] -= delta
                    } else {
                        slack[j] -= delta
                    }
                }
                column = next
            } while (rowOfColumn[column] != 0)
            do {
                val back = previous[column]
                rowOfColumn[column] = rowOfColumn[back]
                column = back
            } while (column != 0)
        }
        val result = IntArray(n)
        for (j in 1..n) result[rowOfColumn[j] - 1] = j - 1
        return result
    }
}
