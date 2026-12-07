package dev.cubentia.domain.recognition.freeface

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

class FreeFaceMathTest {
    @Test
    fun `the assignment has the lowest total cost of all permutations`() {
        val random = Random(SEED)
        repeat(ROUNDS) {
            val cost = Array(SIZE) { DoubleArray(SIZE) { random.nextDouble() } }
            val columns = FreeFaceMath.assign(cost)
            assertEquals((0 until SIZE).toList(), columns.sorted())
            assertEquals(cheapest(cost, 0, BooleanArray(SIZE)), columns.withIndex().sumOf { (row, column) -> cost[row][column] }, TOLERANCE)
        }
    }

    @Test
    fun `median of odd and even counts, over the first values only`() {
        assertEquals(3.0, FreeFaceMath.median(doubleArrayOf(5.0, 1.0, 3.0)))
        assertEquals(2.5, FreeFaceMath.median(doubleArrayOf(4.0, 1.0, 3.0, 2.0)))
        assertEquals(1.5, FreeFaceMath.median(doubleArrayOf(2.0, 1.0, 99.0), 2))
    }

    @Test
    fun `white is light and colorless, and lightness counts a quarter in the distance`() {
        val white = FreeFaceMath.rgbToLab(255.0, 255.0, 255.0)
        assertEquals(100.0, white[0], LAB_TOLERANCE)
        assertEquals(0.0, white[1], LAB_TOLERANCE)
        assertEquals(0.0, white[2], LAB_TOLERANCE)
        assertEquals(0.0, FreeFaceMath.rgbToLab(0.0, 0.0, 0.0)[0], LAB_TOLERANCE)
        assertEquals(5.0, FreeFaceMath.distance(doubleArrayOf(10.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0)), TOLERANCE)
        assertEquals(5.0, FreeFaceMath.distance(doubleArrayOf(0.0, 3.0, 4.0), doubleArrayOf(0.0, 0.0, 0.0)), TOLERANCE)
        val palette = arrayOf(doubleArrayOf(50.0, 0.0, 0.0), doubleArrayOf(50.0, 40.0, 0.0), doubleArrayOf(50.0, 40.0, 0.0))
        assertEquals(1, FreeFaceMath.nearest(doubleArrayOf(90.0, 30.0, 0.0), palette))
    }

    private fun cheapest(
        cost: Array<DoubleArray>,
        row: Int,
        used: BooleanArray,
    ): Double {
        if (row == cost.size) return 0.0
        var best = Double.MAX_VALUE
        for (column in cost.indices) {
            if (used[column]) continue
            used[column] = true
            best = minOf(best, cost[row][column] + cheapest(cost, row + 1, used))
            used[column] = false
        }
        return best
    }

    private companion object {
        const val SEED = 7
        const val ROUNDS = 50
        const val SIZE = 6
        const val TOLERANCE = 1e-9
        const val LAB_TOLERANCE = 0.05
    }
}
