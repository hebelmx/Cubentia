package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.recognition.continuous.session.SessionDecode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.abs
import kotlin.system.exitProcess

/**
 * Replays simulated scans written by `tools/quick-scan-freeface-spike/export_sim.py` through the Kotlin back end and
 * compares every decode with the Python's. A scan is the reads fed to the assembler (already CIELAB), the read counts
 * at which the Python decoded, and its decode rows in the format of `export_golden.py`. It lives with the tests
 * because it feeds Lab reads through `FreeFaceAssembler.addLab` and uses [FreeFaceAcceptance], both internal.
 */
object FreeFaceSimulation {
    class Read(
        val frameIndex: Int,
        val colorOk: Boolean,
        val quad: DoubleArray,
        val lab: Array<DoubleArray>,
    )

    class Scan(
        val name: String,
        val family: String,
        val target: String,
        val reads: List<Read>,
        val decodeAt: List<Int>,
        val expected: List<SessionDecode>,
    )

    /** [families]: scans per cube family; [differences]: one line per decode that is not the Python's. */
    data class Report(
        val scans: Int,
        val decodes: Int,
        val accepted: Int,
        val families: Map<String, Int>,
        val differences: List<String>,
    )

    fun parse(line: String): Scan {
        val json = Json.parseToJsonElement(line).jsonObject
        val reads =
            json.getValue("reads").jsonArray.map { element ->
                val read = element.jsonArray
                Read(
                    frameIndex = read[0].jsonPrimitive.int,
                    colorOk = read[1].jsonPrimitive.int == 1,
                    quad = DoubleArray(QUAD) { read[QUAD_AT + it].jsonPrimitive.double },
                    lab = Array(FreeFaceTables.CELLS) { cell -> DoubleArray(LAB) { read[LAB_AT + cell * LAB + it].jsonPrimitive.double } },
                )
            }
        return Scan(
            name =
                listOf("scan", "source", "family", "moves").joinToString(" ") { json.getValue(it).jsonPrimitive.content },
            family = json.getValue("family").jsonPrimitive.content,
            target = json.getValue("target").jsonPrimitive.content,
            reads = reads,
            decodeAt = json.getValue("at").jsonArray.map { it.jsonPrimitive.int },
            expected = rows(json.getValue("decodes").jsonArray),
        )
    }

    /** Decode rows as `export_golden.py` writes them: a net of `=` repeats the previous net. */
    fun rows(decodes: JsonArray): List<SessionDecode> {
        var previous = ""
        return decodes.map { element ->
            val row = element.jsonArray
            val written = row[NET].jsonPrimitive.content
            val net = if (written == "=") previous else written
            if (net.isNotEmpty()) previous = net
            SessionDecode(
                frameIndex = row[FRAME].jsonPrimitive.int,
                kind = row[KIND].jsonPrimitive.content,
                fixedFaces = row[FIXED].jsonPrimitive.int,
                alternatives = row[ALTERNATIVES].jsonPrimitive.int,
                accepted = row[ACCEPTED].jsonPrimitive.int == 1,
                net = net,
                colorMargin = row[MARGIN].takeUnless { it is JsonNull }?.jsonPrimitive?.double,
                uniqueByVotes = row[BY_VOTES].jsonPrimitive.int == 1,
            )
        }
    }

    /** The Kotlin's decodes of [scan], taken after the same reads as the Python's. */
    fun replay(scan: Scan): List<SessionDecode> {
        val assembler = FreeFaceAssembler()
        val acceptance = FreeFaceAcceptance()
        val rows = ArrayList<SessionDecode>()
        for ((index, read) in scan.reads.withIndex()) {
            assembler.addLab(read.frameIndex, read.quad, read.lab, read.colorOk)
            while (rows.size < scan.decodeAt.size && scan.decodeAt[rows.size] == index + 1) {
                val decode = assembler.decode()
                val accepted = acceptance.accept(decode) != null
                rows +=
                    when (decode) {
                        is FreeFaceDecode.NotEnoughFaces -> {
                            SessionDecode(read.frameIndex, "few", 0, 0, false, "", null)
                        }

                        is FreeFaceDecode.NoLegalCube -> {
                            SessionDecode(read.frameIndex, "none", decode.fixedFaces, 0, false, "", decode.colorMargin)
                        }

                        is FreeFaceDecode.Legal -> {
                            SessionDecode(
                                read.frameIndex,
                                "legal",
                                decode.fixedFaces,
                                decode.alternatives,
                                accepted,
                                decode.net,
                                decode.colorMargin,
                                decode.uniqueByVotes,
                            )
                        }
                    }
            }
        }
        return rows
    }

    fun same(
        a: SessionDecode,
        b: SessionDecode,
    ): Boolean {
        val marginA = a.colorMargin
        val marginB = b.colorMargin
        val margins = if (marginA == null || marginB == null) marginA == marginB else abs(marginA - marginB) < MARGIN_TOLERANCE
        return margins && a.copy(colorMargin = null) == b.copy(colorMargin = null)
    }

    fun compare(lines: Sequence<String>): Report {
        var scans = 0
        var decodes = 0
        var accepted = 0
        val families = LinkedHashMap<String, Int>()
        val differences = ArrayList<String>()
        for (line in lines) {
            if (line.isBlank()) continue
            val scan = parse(line)
            val actual = replay(scan)
            scans++
            decodes += scan.expected.size
            if (scan.expected.any { it.accepted }) accepted++
            families.merge(scan.family, 1, Int::plus)
            if (actual.size != scan.expected.size) differences += "${scan.name}: ${actual.size} decodes, Python has ${scan.expected.size}"
            for ((expected, row) in scan.expected.zip(actual)) {
                if (!same(expected, row)) differences += "${scan.name} frame ${expected.frameIndex}: Kotlin $row, Python $expected"
            }
        }
        return Report(scans, decodes, accepted, families, differences)
    }

    private const val FRAME = 0
    private const val KIND = 1
    private const val FIXED = 2
    private const val ALTERNATIVES = 3
    private const val ACCEPTED = 4
    private const val NET = 5
    private const val MARGIN = 6
    private const val BY_VOTES = 7
    private const val MARGIN_TOLERANCE = 1e-5
    private const val QUAD = 8
    private const val QUAD_AT = 2
    private const val LAB = 3
    private const val LAB_AT = QUAD_AT + QUAD
}

/**
 * `./gradlew :core:domain:compareFreeFaceSimulation --args='SCANS.jsonl'` (a file of `export_sim.py`):
 * prints the number of scans, decodes and differing decodes, and fails when a decode differs or the file has no scan.
 */
fun main(args: Array<String>) {
    if (args.size != 1) {
        System.err.println("usage: compareFreeFaceSimulation SCANS.jsonl")
        exitProcess(2)
    }
    val report = File(args[0]).absoluteFile.useLines { FreeFaceSimulation.compare(it) }
    report.differences.forEach(::println)
    for ((family, scans) in report.families) println("$family: $scans scans")
    println(
        "scans ${report.scans}, cube families ${report.families.size}, decodes ${report.decodes}, " +
            "accepted ${report.accepted}, differing decodes ${report.differences.size}",
    )
    if (report.scans == 0 || report.differences.isNotEmpty()) exitProcess(1)
}
