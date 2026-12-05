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
import dev.cubentia.domain.recognition.CornerView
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
    fun allYellowCasesMatchFromAnOppositePairAndFromTheManualEditor() {
        bundle.algorithms.filter { it.isPrimary }.forEach { algorithm ->
            val state = (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state
            val views = corners(state)
            val expected = Recognition.Unique(algorithm.caseId)
            val elapsed = measureTime { assertEquals(expected, recognize.fromCorners(views), algorithm.id.value) }
            assertTrue(elapsed.inWholeMilliseconds < 1_000)
            assertEquals(expected, recognize.fromCube(state))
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
    fun extraViewIntersectsTheEarlierCandidatesAndCanReturnNoFit() {
        val id = CaseId("case-oll-45")
        val algorithm = bundle.algorithms.single { it.caseId == id && it.isPrimary }
        val state = (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state
        val views = corners(state)
        val masked =
            views.map {
                it.copy(top = mask(it.top), left = mask(it.left), right = mask(it.right))
            }
        val several = assertInstanceOf<Recognition.Several>(recognize.fromCorners(masked))
        assertTrue(id in several.caseIds)
        val additional = assertInstanceOf<Recognition.Several>(recognize.fromCorners(masked.take(1), several.caseIds))
        assertEquals(several, additional)
        val narrowed = recognize.fromCorners(views.take(1), several.caseIds)
        val narrowedIds =
            when (narrowed) {
                is Recognition.Unique -> setOf(narrowed.caseId)
                is Recognition.Several -> narrowed.caseIds
                else -> error("Expected the captured case to remain a candidate: $narrowed")
            }
        assertTrue(id in narrowedIds && narrowedIds.size < several.caseIds.size)
        assertEquals(Recognition.Unique(id), recognize.fromCorners(views.take(1), setOf(id)))
        assertEquals(Recognition.NoFit, recognize.fromCorners(views.take(1), emptySet()))
        assertEquals(Recognition.NoFit, recognize.fromCorners(listOf(views.first(), views.first())))
    }

    @Test
    fun solvedUpToAufAndUnsolvedFirstTwoLayersAreRecognizedBeforeMatching() {
        val yellowUp = CubeState.SOLVED.reoriented(Orientation.of(Face.D, Face.F))
        val auf = yellowUp.apply((Notation.parse("U") as NotationResult.Parsed).moves)
        assertEquals(Recognition.LastLayerSolved, recognize.fromCorners(corners(auf), emptySet()))
        assertEquals(Recognition.LastLayerSolved, recognize.fromCube(auf))

        val disturbed = yellowUp.apply((Notation.parse("F") as NotationResult.Parsed).moves)
        assertEquals(Recognition.NotAtLastLayer, recognize.fromCorners(corners(disturbed)))
        assertEquals(Recognition.NotAtLastLayer, recognize.fromCube(disturbed))
        assertNull(RecognizeCase.of(bundle.cases, emptyList()))
    }

    @Test
    fun aStickerTheCornersReadDifferentlyNeverBringsBackACaseOneCornerRulesOut() {
        val algorithm = bundle.algorithms.single { it.id.value == "alg-oll-45-a" }
        val state = (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state
        val (first, opposite) = corners(state)
        // The opposite corner's U-F edge is the first corner's U-B edge: read it the other way.
        val flipped = if (opposite.top[7] == Color.YELLOW) Color.GREEN else Color.YELLOW
        val conflicted = opposite.copy(top = opposite.top.toMutableList().apply { this[7] = flipped })
        val pair = ids(recognize.fromCorners(listOf(first, conflicted)))
        assertTrue(pair.all { it in ids(recognize.fromCorners(listOf(first))) })
        assertTrue(pair.all { it in ids(recognize.fromCorners(listOf(conflicted))) })
    }

    @Test
    fun aSolvedLastLayerWithAnyOneStickerUnreadIsSolved() {
        solvedUpToAuf().forEach { state ->
            val views = corners(state)
            views.indices.forEach { corner ->
                (0 until 3).forEach { face ->
                    // Every non-center sticker of the top face; the top row of each side face.
                    val indices = if (face == 0) (0 until 9) - 4 else (0 until 3).toList()
                    indices.forEach { index ->
                        val read = views.mapIndexed { i, view -> if (i == corner) unread(view, face, index) else view }
                        assertEquals(Recognition.LastLayerSolved, recognize.fromCorners(read), "$corner/$face/$index")
                    }
                }
            }
        }
    }

    @Test
    fun aTopStickerNeitherCornerReadsAndSeveralUnreadSidesAreStillSolved() {
        val (first, opposite) = corners(solvedUpToAuf().first())
        // The first corner's U-B edge is the opposite corner's U-F edge.
        val top = listOf(unread(first, 0, 1), unread(opposite, 0, 7))
        assertEquals(Recognition.LastLayerSolved, recognize.fromCorners(top))
        val sides = listOf(unread(unread(first, 1, 0), 2, 2), unread(opposite, 1, 1))
        assertEquals(Recognition.LastLayerSolved, recognize.fromCorners(sides))
    }

    @Test
    fun aCornerThatCannotBeSolvedNeverLetsThePairReadAsSolved() {
        val (first, opposite) = corners(solvedUpToAuf().first())
        // The shared U-B / U-F edge, read as not yellow by one corner only: unseen in the merged view.
        val conflicted = opposite.copy(top = opposite.top.toMutableList().apply { this[7] = Color.GREEN })
        assertEquals(Recognition.NoFit, recognize.fromCorners(listOf(unread(first, 1, 0), conflicted)))
        // Each corner alone fits solved, but under different U-layer turns.
        val turned = corners(solvedUpToAuf()[1])[1]
        assertEquals(Recognition.NoFit, recognize.fromCorners(listOf(unread(first, 1, 0), turned)))
    }

    @Test
    fun solvedIsNeverDeducedWhileACaseFitsOrFromOneCorner() {
        val views = corners(solvedUpToAuf().first())
        val noSides = views.map { it.copy(left = mask(it.left), right = mask(it.right)) }
        assertInstanceOf<Recognition.Several>(recognize.fromCorners(noSides))
        val one = listOf(unread(views.first(), 1, 0))
        // PLL Jb also shows these five side stickers, so the one corner reads as today: that Case, never solved.
        assertEquals(Recognition.Unique(CaseId("case-pll-jb")), recognize.fromCorners(one))
        assertEquals(Recognition.NoFit, recognize.fromCorners(one, emptySet()))
    }

    /** [state] as the Guided Scan returns it: its home-frame facelets (white on U), through [CubeValidator]. */
    private fun scanned(state: CubeState): CubeState {
        val facelets = state.reoriented(Orientation.HOME).toFacelets()
        return assertInstanceOf<ValidationResult.Valid>(CubeValidator.validate(facelets)).state
    }

    private fun yellowUp(): CubeState = CubeState.SOLVED.reoriented(Orientation.of(Face.D, Face.F))

    private fun moves(notation: String) = (Notation.parse(notation) as NotationResult.Parsed).moves

    /** The yellow-up solved cube under each U-layer turn. */
    private fun solvedUpToAuf(): List<CubeState> {
        val yellowUp = CubeState.SOLVED.reoriented(Orientation.of(Face.D, Face.F))
        val turn = (Notation.parse("U") as NotationResult.Parsed).moves
        return generateSequence(yellowUp) { it.apply(turn) }.take(4).toList()
    }

    /** [view] with sticker [index] of face [face] (0 top, 1 left, 2 right) unread. */
    private fun unread(
        view: CornerView,
        face: Int,
        index: Int,
    ): CornerView {
        fun drop(stickers: List<Color?>) = stickers.toMutableList().apply { this[index] = null }
        return when (face) {
            0 -> view.copy(top = drop(view.top))
            1 -> view.copy(left = drop(view.left))
            else -> view.copy(right = drop(view.right))
        }
    }

    private fun ids(recognition: Recognition): Set<CaseId> =
        when (recognition) {
            is Recognition.Unique -> setOf(recognition.caseId)
            is Recognition.Several -> recognition.caseIds
            else -> emptySet()
        }

    private fun mask(face: List<Color?>): List<Color?> = face.mapIndexed { index, color -> color.takeIf { index == 4 } }

    private fun corners(state: CubeState): List<CornerView> =
        listOf(Face.F, Face.B).map { front ->
            val stickers =
                state
                    .reoriented(Orientation.of(Face.D, front))
                    .toFacelets()
                    .colors
                    .chunked(9)
            CornerView(stickers[Face.U.ordinal], stickers[Face.F.ordinal], stickers[Face.R.ordinal])
        }
}
