package dev.cubentia.domain.recognition.freeface

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Parity of the Kotlin back end with the PC spike on simulated cubes. `freeface/simulated-scans.jsonl` is one scan per
 * cube family (random scramble down to solved, so nearly solved and two-color cubes are covered; six of the eight hold
 * cubes that are unique only by the two-face votes), picked by `export_sim.py --sample` from a full export. The full comparison (at least 500 scans) is the on-demand task
 * `compareFreeFaceSimulation`; see `tools/quick-scan-freeface-spike/README.md`.
 */
class FreeFaceSimulationTest {
    private val lines: List<String> =
        checkNotNull(javaClass.getResourceAsStream("/freeface/simulated-scans.jsonl"))
            .bufferedReader()
            .readLines()
    private val scans: List<FreeFaceSimulation.Scan> = lines.map(FreeFaceSimulation::parse)

    @Test
    fun `every simulated scan decodes as the Python spike decodes it`() {
        val report =
            checkNotNull(javaClass.getResourceAsStream("/freeface/simulated-scans.jsonl"))
                .bufferedReader()
                .useLines { FreeFaceSimulation.compare(it) }
        assertEquals(emptyList<String>(), report.differences)
        assertEquals(FAMILIES.associateWith { 1 }, report.families)
        assertEquals(FAMILIES.size, report.accepted)
        assertEquals(scans.sumOf { it.expected.size }, report.decodes)
    }

    @Test
    fun `the sample has every kind of decode and ends each scan at its accepted decode`() {
        val rows = scans.flatMap { it.expected }
        assertEquals(setOf("few", "none", "legal"), rows.map { it.kind }.toSet())
        assertTrue(rows.any { it.kind == "legal" && !it.accepted })
        // Story 10.41 fix: cubes that are unique only by votes, held back and accepted (on the third decode in a row).
        assertTrue(rows.any { it.uniqueByVotes && !it.accepted } && rows.any { it.uniqueByVotes && it.accepted })
        assertTrue(rows.any { it.kind == "legal" && it.alternatives == 1 && !it.uniqueByVotes && it.accepted })
        for (scan in scans) {
            assertEquals(scan.expected.size, scan.decodeAt.size)
            assertEquals(scan.reads.size, scan.decodeAt.last())
            assertEquals(listOf(scan.expected.last()), scan.expected.filter { it.accepted })
            // The accepted cube is the cube the scan was simulated for.
            assertEquals(scan.target, scan.expected.last().net, scan.name)
        }
    }

    @Test
    fun `a decode that differs is reported`() {
        // The first scan with one more face fixed in its last expected decode.
        val json = Json.parseToJsonElement(lines.first()).jsonObject
        val decodes = json.getValue("decodes").jsonArray
        val row = decodes.last().jsonArray
        val altered = JsonArray(row.take(FIXED) + JsonPrimitive(row[FIXED].jsonPrimitive.int + 1) + row.drop(FIXED + 1))
        val line = JsonObject(json + ("decodes" to JsonArray(decodes.dropLast(1) + listOf(altered)))).toString()
        val report = FreeFaceSimulation.compare(sequenceOf(line) + lines.drop(1))
        assertEquals(scans.size, report.scans)
        val difference = report.differences.single()
        assertTrue(difference.startsWith("${scans.first().name} frame ${scans.first().expected.last().frameIndex}: "), difference)

        val scan = scans.first()
        val replayed = FreeFaceSimulation.replay(scan)
        val last = replayed.last()
        assertTrue(FreeFaceSimulation.same(last, last.copy(colorMargin = checkNotNull(last.colorMargin) + TINY)))
        for (other in listOf(last.copy(fixedFaces = last.fixedFaces + 1), last.copy(colorMargin = null), last.copy(accepted = false))) {
            assertTrue(!FreeFaceSimulation.same(last, other))
        }
    }

    private companion object {
        const val TINY = 1e-7
        const val FIXED = 2
        val FAMILIES =
            listOf(
                "random scramble",
                "1-3 moves from solved",
                "4-6 moves from solved",
                "last layer left",
                "bottom layer done",
                "U and D turns only",
                "half turns only",
                "solved",
            )
    }
}
