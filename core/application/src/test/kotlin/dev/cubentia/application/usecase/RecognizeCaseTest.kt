package dev.cubentia.application.usecase

import dev.cubentia.domain.content.CaseId
import dev.cubentia.domain.content.CaseSet
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.lastlayer.CaseStateResult
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf
import kotlin.time.measureTime

class RecognizeCaseTest {
    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private val recognize = checkNotNull(RecognizeCase.of(bundle.cases, bundle.algorithms))

    @Test
    fun allYellowCasesMatchFromTheManualEditor() {
        bundle.algorithms.filter { it.isPrimary }.forEach { algorithm ->
            val state = (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state
            val expected = Recognition.Unique(algorithm.caseId)
            val elapsed = measureTime { assertEquals(expected, recognize.fromCube(state), algorithm.id.value) }
            assertTrue(elapsed.inWholeMilliseconds < 1_000)
        }
    }

    @Test
    fun aScannedCubeOfEveryPrimaryCaseUnderEveryUTurnNamesThatCaseAlone() {
        val turn = moves("U")
        val primaries = bundle.algorithms.filter { it.isPrimary }
        // Every primary Case, of both sets, has exactly one primary Algorithm here.
        assertEquals(bundle.cases.map { it.id }.toSet(), primaries.map { it.caseId }.toSet())
        assertEquals(setOf(CaseSet.OLL, CaseSet.PLL), bundle.cases.map { it.set }.toSet())
        primaries.forEach { algorithm ->
            val case = (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state
            generateSequence(case) { it.apply(turn) }.take(4).forEach { held ->
                assertEquals(Recognition.Unique(algorithm.caseId), recognize.fromCube(scanned(held)), algorithm.id.value)
            }
        }
    }

    @Test
    fun theOll26SequenceOnAYellowTopCubeScansAsOll26NeverOll27() {
        val cube = scanned(yellowUp().apply(moves("R U R' U R U2 R'")))
        assertEquals(Recognition.Unique(CaseId("case-oll-26")), recognize.fromCube(cube))
    }

    @Test
    fun aScannedCubeReportsASolvedLastLayerAndUnsolvedFirstTwoLayers() {
        assertEquals(Recognition.LastLayerSolved, recognize.fromCube(scanned(CubeState.SOLVED)))
        listOf("U", "U2", "U'").forEach {
            assertEquals(Recognition.LastLayerSolved, recognize.fromCube(scanned(yellowUp().apply(moves(it)))), it)
        }
        assertEquals(Recognition.NotAtLastLayer, recognize.fromCube(scanned(yellowUp().apply(moves("F")))))
    }

    @Test
    fun noPrimaryAlgorithmsBuildNoRecognizer() {
        assertNull(RecognizeCase.of(bundle.cases, emptyList()))
    }

    /** [state] as the Guided Scan returns it: its home-frame facelets (white on U), through [CubeValidator]. */
    private fun scanned(state: CubeState): CubeState {
        val facelets = state.reoriented(Orientation.HOME).toFacelets()
        return assertInstanceOf<ValidationResult.Valid>(CubeValidator.validate(facelets)).state
    }

    private fun yellowUp(): CubeState = CubeState.SOLVED.reoriented(Orientation.of(Face.D, Face.F))

    private fun moves(notation: String) = (Notation.parse(notation) as NotationResult.Parsed).moves
}
