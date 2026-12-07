package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FreeFaceTilesTest {
    private fun side(colors: String) = FreeFaceSide(colors.map { Color.home(Face.entries[FreeFaceTables.COLOR_CHARS.indexOf(it)]) })

    private fun turned(
        side: FreeFaceSide,
        turns: Int,
    ) = FreeFaceSide(List(FreeFaceTables.CELLS) { side.colors[FreeFaceTables.ROT[turns][it]] })

    private val a = side("WRGWWYOBW")
    private val b = side("RRGYRBOOR")
    private val c = side("GGBWGYRRO")
    private val d = side("YOOBYBGWY")

    @Test
    fun `sides are shown in the order they come, and new ones are added at the end`() {
        val tiles = FreeFaceTiles()
        assertEquals(emptyList<FreeFaceSide>(), tiles.sides)
        tiles.update(listOf(a, b))
        tiles.update(listOf(c, a, b))
        assertEquals(listOf(a, b, c), tiles.sides)
    }

    @Test
    fun `a side that comes back turned and with a sticker read differently keeps its tile and its rotation`() {
        val tiles = FreeFaceTiles()
        tiles.update(listOf(a, b, c))
        val reread = side("WRGWWYOBB")
        tiles.update(listOf(turned(c, 1), b, turned(reread, 3)))
        assertEquals(listOf(reread, b, c), tiles.sides)
    }

    @Test
    fun `the number of tiles never goes down, and a tile without a side keeps what it showed`() {
        val tiles = FreeFaceTiles()
        tiles.update(listOf(a, b, c))
        tiles.update(listOf(c))
        assertEquals(listOf(a, b, c), tiles.sides)
        tiles.update(emptyList())
        assertEquals(listOf(a, b, c), tiles.sides)
    }

    @Test
    fun `a side unlike every tile takes the tile no other side went to`() {
        val tiles = FreeFaceTiles()
        tiles.update(listOf(a, b, c))
        tiles.update(listOf(a, d, c))
        assertEquals(listOf(a, d, c), tiles.sides)
    }

    @Test
    fun `there are never more than six tiles, and reset removes them`() {
        val tiles = FreeFaceTiles()
        val six = listOf(a, b, c, d, side("OOOOOOOOO"), side("BBBBBBBBB"))
        tiles.update(listOf(a, b, c))
        tiles.update(six.reversed())
        assertEquals(listOf(a, b, c) + six.reversed().take(3), tiles.sides)
        tiles.reset()
        tiles.update(listOf(d))
        assertEquals(listOf(d), tiles.sides)
    }
}
