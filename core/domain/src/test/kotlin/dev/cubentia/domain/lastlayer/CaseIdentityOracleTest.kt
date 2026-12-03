package dev.cubentia.domain.lastlayer

import dev.cubentia.domain.content.CaseId
import dev.cubentia.domain.cube.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Epic 9 retrospective: every shipped Case is the Case its id names. The matcher derives each pattern from the Case's own
 * primary Algorithm, so only an oracle written apart from the Notation can tell two swapped Algorithms from correct ones.
 * `lastlayer/case-identity.txt` states how its entries were sourced.
 */
class CaseIdentityOracleTest {
    private val bundle = AlgorithmVerification.shippedBundle()
    private val matcher = (LastLayerMatcher.of(bundle.cases, bundle.algorithms) as LastLayerMatcherResult.Built).matcher

    private val oracle: Map<CaseId, Picture> =
        checkNotNull(javaClass.getResource("/lastlayer/case-identity.txt"))
            .readText()
            .lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line ->
                val id = line.substringBefore(' ')
                val fields = line.substringAfter(' ').split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
                CaseId(id) to if ("U" in fields) yellowPicture(fields) else cyclePicture(fields)
            }

    @Test
    fun `the oracle covers exactly the shipped Cases`() {
        assertEquals(78, oracle.size)
        assertEquals(bundle.cases.map { it.id }.toSet(), oracle.keys)
    }

    @Test
    fun `each OLL picture shows one yellow sticker per piece`() {
        oracle.values.filterIsInstance<Picture.Yellow>().forEach { picture ->
            val view = picture.view()
            (0 until SIDES).forEach { side ->
                val base = side * LastLayerView.BLOCK
                val previous = ((side + SIDES - 1) % SIDES) * LastLayerView.BLOCK
                assertEquals(1, listOf(base, base + 3).count { view.stickers[it] == Color.YELLOW }, "$picture edge $side")
                assertEquals(
                    1,
                    listOf(base + 1, base + 2, previous + 4).count { view.stickers[it] == Color.YELLOW },
                    "$picture corner $side",
                )
            }
        }
    }

    @Test
    fun `the matcher names each pictured Case and no other`() {
        val wrong =
            oracle.mapNotNull { (id, picture) ->
                val found = matcher.candidates(picture.view())
                if (found == setOf(id)) null else "${id.value} matched ${found.map { it.value }}"
            }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a mirrored picture names the mirror Case, so swapped Algorithms cannot pass`() {
        listOf("case-oll-05" to "case-oll-06", "case-pll-aa" to "case-pll-ab", "case-pll-ua" to "case-pll-ub").forEach { (one, other) ->
            assertEquals(setOf(CaseId(other)), matcher.candidates(oracle.getValue(CaseId(one)).mirrored().view()), one)
            assertEquals(setOf(CaseId(one)), matcher.candidates(oracle.getValue(CaseId(other)).mirrored().view()), other)
        }
    }

    /** A sheet diagram, held yellow on top and green in front. */
    private sealed interface Picture {
        fun view(): LastLayerView

        /** The picture seen in a mirror standing to the right of the cube. */
        fun mirrored(): Picture

        /** The yellow stickers: [top] rows back to front, [back] and [front] left to right, [left] and [right] back to front. */
        data class Yellow(
            val top: List<String>,
            val back: String,
            val front: String,
            val left: String,
            val right: String,
        ) : Picture {
            override fun view(): LastLayerView {
                val marks =
                    listOf(
                        top[2][1],
                        top[2][0],
                        front[0],
                        front[1],
                        front[2],
                        top[1][2],
                        top[2][2],
                        right[2],
                        right[1],
                        right[0],
                        top[0][1],
                        top[0][2],
                        back[2],
                        back[1],
                        back[0],
                        top[1][0],
                        top[0][0],
                        left[0],
                        left[1],
                        left[2],
                    )
                // An OLL pattern only asks whether a sticker is yellow, so any other color stands for the grey.
                return viewOfColors(marks.map { if (it == '#') Color.YELLOW else Color.WHITE })
            }

            override fun mirrored(): Picture = Yellow(top.map { it.reversed() }, back.reversed(), front.reversed(), right, left)
        }

        /** The arrows: each cycle lists the slots a piece travels through. */
        data class Cycles(
            val cycles: List<List<String>>,
        ) : Picture {
            override fun view(): LastLayerView {
                val home = mutableMapOf<String, String>()
                cycles.forEach { cycle -> cycle.forEachIndexed { i, slot -> home[slot] = cycle[(i + 1) % cycle.size] } }
                val ring = viewOfColors(List(LastLayerView.STICKERS) { null }).ring
                assertEquals(listOf(Color.GREEN, Color.ORANGE, Color.BLUE, Color.RED), ring)

                fun colorsIn(slot: String): List<Color> = FACES.getValue(home[slot] ?: slot).map { ring[SIDE_ORDER.indexOf(it)] }
                val ubr = colorsIn("ubr")
                val ufr = colorsIn("ufr")
                val ufl = colorsIn("ufl")
                val ubl = colorsIn("ubl")
                // Each side block: edge top, corner top, then that side's row (see LastLayerView). A corner's two
                // side colors are listed in FACES order.
                return viewOfColors(
                    listOf(
                        listOf(Color.YELLOW, Color.YELLOW, ufl[0], colorsIn("uf")[0], ufr[1]),
                        listOf(Color.YELLOW, Color.YELLOW, ufr[0], colorsIn("ur")[0], ubr[1]),
                        listOf(Color.YELLOW, Color.YELLOW, ubr[0], colorsIn("ub")[0], ubl[1]),
                        listOf(Color.YELLOW, Color.YELLOW, ubl[0], colorsIn("ul")[0], ufl[1]),
                    ).flatten(),
                )
            }

            override fun mirrored(): Picture = Cycles(cycles.map { cycle -> cycle.map(::mirrorSlot) })
        }
    }

    private fun yellowPicture(fields: Map<String, String>): Picture =
        Picture.Yellow(
            fields.getValue("U").split('/'),
            fields.getValue("B"),
            fields.getValue("F"),
            fields.getValue("L"),
            fields.getValue("R"),
        )

    private fun cyclePicture(fields: Map<String, String>): Picture =
        Picture.Cycles(
            listOf(fields.getValue("corners"), fields.getValue("edges"))
                .filter { it != "-" }
                .flatMap { it.split(',') }
                .map { it.split('>') },
        )

    private companion object {
        const val SIDES = 4

        val SIDE_ORDER = listOf('f', 'r', 'b', 'l')

        /** The side faces of each slot; a corner's two are in the same turning sense for all four. */
        val FACES =
            mapOf(
                "ub" to listOf('b'),
                "ur" to listOf('r'),
                "uf" to listOf('f'),
                "ul" to listOf('l'),
                "ubr" to listOf('b', 'r'),
                "ufr" to listOf('r', 'f'),
                "ufl" to listOf('f', 'l'),
                "ubl" to listOf('l', 'b'),
            )

        val MIRROR = mapOf('r' to 'l', 'l' to 'r')

        fun mirrorSlot(slot: String): String {
            val letters = slot.map { MIRROR[it] ?: it }.sorted()
            return FACES.keys.single { it.toList().sorted() == letters }
        }

        fun viewOfColors(stickers: List<Color?>): LastLayerView = LastLayerView.partial(Color.YELLOW, Color.GREEN, stickers)
    }
}
