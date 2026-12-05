package dev.cubentia.domain.cube

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ConflictingStickersTest {
    private val solved: List<Color?> = CubeState.SOLVED.toFacelets().colors

    @Test
    fun `the sticker whose color is on more than nine stickers comes first`() {
        val colors = solved.toMutableList().also { it[23] = Color.WHITE }
        assertEquals(23, ConflictingStickers.firstToCorrect(listOf(12, 23), colors))
    }

    @Test
    fun `of several stickers of a color on more than nine, the first listed wins`() {
        val colors = solved.toMutableList().also { it[23] = Color.WHITE }
        assertEquals(8, ConflictingStickers.firstToCorrect(listOf(12, 8, 23), colors))
    }

    @Test
    fun `with two stickers swapped the first conflicting sticker is kept`() {
        val swapped = solved.toMutableList().also { it[12] = it[23].also { _ -> it[23] = it[12] } }
        assertEquals(12, ConflictingStickers.firstToCorrect(listOf(12, 23), swapped))
        assertEquals(23, ConflictingStickers.firstToCorrect(listOf(23, 12), swapped))
    }

    @Test
    fun `with no color over nine the first is kept, and no position gives null`() {
        assertEquals(23, ConflictingStickers.firstToCorrect(listOf(23, 12), solved.toMutableList().also { it[0] = null }))
        assertNull(ConflictingStickers.firstToCorrect(emptyList(), solved))
    }
}
