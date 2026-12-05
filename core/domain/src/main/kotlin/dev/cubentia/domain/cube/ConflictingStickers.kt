package dev.cubentia.domain.cube

/** Chooses which sticker of a conflict to correct (GH #545). */
object ConflictingStickers {
    private const val PER_COLOR = 9

    /**
     * Of the conflicting sticker indices [positions], the one to correct first: the first whose color in [colors] is on
     * more than nine stickers, since changing it can only help the counts; else the first (right counts, such as two
     * swapped stickers, tell nothing apart). Null when [positions] is empty.
     */
    fun firstToCorrect(
        positions: List<Int>,
        colors: List<Color?>,
    ): Int? =
        positions.firstOrNull { index -> colors[index]?.let { color -> colors.count { it == color } > PER_COLOR } == true }
            ?: positions.firstOrNull()
}
