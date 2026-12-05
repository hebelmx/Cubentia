package dev.cubentia.app.ui.editor

import androidx.compose.runtime.saveable.SaverScope
import dev.cubentia.app.ui.editor.EditorFixtures.centers
import dev.cubentia.app.ui.editor.EditorFixtures.scrambled
import dev.cubentia.app.ui.editor.EditorFixtures.solved
import dev.cubentia.app.ui.editor.EditorFixtures.swappedEdges
import dev.cubentia.app.ui.editor.EditorFixtures.twistedAndFlipped
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.PieceKind
import dev.cubentia.domain.cube.ValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor's I/O matrix on the plain state holder. */
class ManualCubeEditorStateTest {
    @Test
    fun `a selected sticker takes the painted color and selection advances within the face`() {
        val state = ManualCubeEditorState()
        state.select(0)
        state.paint(Color.RED)
        assertEquals(Color.RED, state.facelets.colors[0])
        assertEquals(1, state.selected)
        assertEquals(0, state.face)
        assertEquals(solved.drop(1), state.facelets.colors.drop(1))
    }

    @Test
    fun `advance skips the center`() {
        val state = ManualCubeEditorState()
        state.select(3)
        state.paint(Color.BLUE)
        assertEquals(5, state.selected)
    }

    @Test
    fun `advance crosses into the next face and the shown face follows`() {
        val state = ManualCubeEditorState()
        state.select(8)
        state.paint(Color.RED)
        assertEquals(9, state.selected)
        assertEquals(1, state.face)
    }

    @Test
    fun `painting the color a sticker already holds still advances`() {
        val state = ManualCubeEditorState()
        state.select(0)
        state.paint(Color.WHITE)
        assertEquals(CubeState.SOLVED.toFacelets(), state.facelets)
        assertEquals(1, state.selected)
    }

    @Test
    fun `the last sticker keeps the selection without wrapping`() {
        val state = ManualCubeEditorState()
        state.select(52)
        state.paint(Color.RED)
        assertEquals(53, state.selected)
        state.paint(Color.GREEN)
        assertEquals(Color.RED, state.facelets.colors[52])
        assertEquals(Color.GREEN, state.facelets.colors[53])
        assertEquals(53, state.selected)
        assertEquals(5, state.face)
        assertEquals(solved.take(52), state.facelets.colors.take(52))
    }

    @Test
    fun `tapping an earlier sticker fixes it and advances from it`() {
        val state = ManualCubeEditorState()
        state.select(8)
        state.paint(Color.RED)
        state.paint(Color.RED)
        assertEquals(10, state.selected)
        state.select(2)
        state.paint(Color.GREEN)
        assertEquals(Color.GREEN, state.facelets.colors[2])
        assertEquals(3, state.selected)
        assertEquals(0, state.face)
    }

    @Test
    fun `centers are not selectable and are forced to home colors`() {
        val initial = Facelets(List(Facelets.SIZE) { Color.BLUE })
        val state = ManualCubeEditorState(initial)
        centers.forEach { assertEquals(solved[it], state.facelets.colors[it]) }
        centers.forEach {
            state.select(it)
            assertNull(state.selected)
        }
        state.select(-1)
        state.select(Facelets.SIZE)
        assertNull(state.selected)
        state.select(3)
        state.select(4)
        assertEquals(3, state.selected)
    }

    @Test
    fun `painting with nothing selected changes nothing`() {
        val state = ManualCubeEditorState()
        state.paint(Color.RED)
        assertEquals(CubeState.SOLVED.toFacelets(), state.facelets)
        assertNull(state.selected)
    }

    @Test
    fun `wrong counts give one counts line naming each color that is off, in palette order`() {
        val state = ManualCubeEditorState()
        state.select(18)
        state.paint(Color.RED)
        assertTrue(state.problems.single() is ValidationResult.WrongColorCounts)
        assertEquals(EditorProblem.Counts(listOf(Color.RED to 10, Color.GREEN to 8)), state.lines.first())
        // The counts line marks no sticker; the UFL corner it made (white, red, orange) is named on its own line.
        assertEquals(
            EditorProblem.Piece("msg.editor.piece-opposite", PieceKind.CORNER, listOf(0, 2, 4), 0, listOf(18, 38), listOf(6, 18, 38)),
            state.lines[1],
        )
        assertEquals(setOf(6, 18, 38), state.outlined)
        assertNull(state.validState)
    }

    @Test
    fun `an impossible corner outlines exactly its stickers`() {
        val state = ManualCubeEditorState()
        state.select(18)
        state.paint(Color.WHITE)
        state.select(8)
        state.paint(Color.GREEN)
        state.settle()
        val problem = state.problems.single() as ValidationResult.ImpossiblePiece
        assertEquals(setOf(6, 8, 9, 18, 20, 38), state.outlined)
        assertEquals(problem.positions.toSet(), state.outlined)
        assertNull(state.validState)
        // Each piece is named by its faces (U/D, then F/B, then R/L) and numbered, with markers on its stickers.
        assertEquals(
            listOf(
                EditorProblem.Piece(
                    "msg.editor.piece-repeats.green",
                    PieceKind.CORNER,
                    listOf(0, 2, 1),
                    2,
                    listOf(8, 20),
                    listOf(8, 9, 20),
                ),
                EditorProblem.Piece(
                    "msg.editor.piece-repeats.white",
                    PieceKind.CORNER,
                    listOf(0, 2, 4),
                    2,
                    listOf(6, 18),
                    listOf(6, 18, 38),
                ),
            ),
            state.lines,
        )
        assertEquals(StickerProblemMark(listOf(1), listOf(1), null), state.marks[8])
        assertEquals(StickerProblemMark(listOf(1), emptyList(), null), state.marks[9])
        assertEquals(StickerProblemMark(listOf(2), emptyList(), null), state.marks[38])
    }

    @Test
    fun `outlines are the union of every positioned problem`() {
        val entry = Facelets(EditorFixtures.swap(EditorFixtures.swap(solved, 9, 20), 10, 7))
        val state = ManualCubeEditorState(entry)
        assertEquals(2, state.problems.size)
        assertEquals(setOf(5, 7, 8, 9, 10, 12, 19, 20, 23), state.outlined)
        // The UR edge shows two whites; the other bad pieces are named as impossible, each once.
        assertEquals(
            listOf(
                "msg.editor.piece-repeats.white",
                "msg.editor.piece-impossible",
                "msg.editor.piece-impossible",
                "msg.editor.piece-impossible",
            ),
            state.lines.map { (it as EditorProblem.Piece).key },
        )
    }

    @Test
    fun `the saver round-trips painted stickers and the selection`() {
        val state = ManualCubeEditorState()
        state.select(18)
        state.paint(Color.WHITE)
        state.select(7)
        val saved = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(state) }
        val restored = ManualCubeEditorState.Saver.restore(saved!!)!!
        assertEquals(state.facelets, restored.facelets)
        assertEquals(7, restored.selected)

        val unselected = ManualCubeEditorState()
        val savedNone = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(unselected) }
        assertNull(ManualCubeEditorState.Saver.restore(savedNone!!)!!.selected)
    }

    @Test
    fun `the shown face follows the selection and switching faces clears a selection elsewhere`() {
        val state = ManualCubeEditorState()
        assertEquals(0, state.face)
        state.select(20)
        assertEquals(2, state.face)
        state.showFace(2)
        assertEquals(20, state.selected)
        state.showFace(5)
        assertEquals(5, state.face)
        assertNull(state.selected)
        state.showFace(6)
        state.showFace(-1)
        assertEquals(5, state.face)

        val saved = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(state) }
        assertEquals(5, ManualCubeEditorState.Saver.restore(saved!!)!!.face)
    }

    @Test
    fun `faces with problems are the faces of outlined stickers`() {
        val state = ManualCubeEditorState()
        state.select(18)
        state.paint(Color.WHITE)
        state.select(8)
        state.paint(Color.GREEN)
        state.settle()
        // The faces of the outlined pieces, plus the face to check (Up), which fits no turning.
        assertEquals(0, state.checkFace)
        assertEquals(setOf(0, 1, 2, 4), state.facesWithProblems)
    }

    @Test
    fun `a twisted corner and a flipped edge give two lines and no outlines`() {
        val state = ManualCubeEditorState(twistedAndFlipped)
        assertEquals(listOf(ValidationResult.TwistedCorner, ValidationResult.FlippedEdge), state.problems)
        assertEquals(state.problems.map { EditorProblem.Global(it.reason) }, state.lines)
        assertEquals(emptySet<Int>(), state.outlined)
        assertNull(state.validState)
        // Counts right and every piece legal: no face turn can fix it, so no face is named; its own lines explain.
        assertNull(state.checkFace)
        assertEquals(emptySet<Int>(), state.facesWithProblems)
    }

    @Test
    fun `swapped pieces give the parity line`() {
        val state = ManualCubeEditorState(swappedEdges)
        assertEquals(listOf(ValidationResult.ParityViolation), state.problems)
        assertNull(state.validState)
    }

    @Test
    fun `a valid entry has no problems and yields the exact validated state`() {
        listOf(CubeState.SOLVED.toFacelets(), scrambled).forEach { entry ->
            val state = ManualCubeEditorState(entry)
            assertEquals(emptyList<ValidationResult.Invalid>(), state.problems)
            val valid = state.validState
            assertNotNull(valid)
            assertEquals(entry, valid!!.toFacelets())
        }
    }

    @Test
    fun `repainting back to valid re-enables the valid state`() {
        val state = ManualCubeEditorState()
        state.select(0)
        state.paint(Color.RED)
        assertNull(state.validState)
        state.select(0)
        state.paint(Color.WHITE)
        assertEquals(CubeState.SOLVED.toFacelets(), state.validState?.toFacelets())
    }

    private val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable)

    /** A fresh editor on [initial] with every editable sticker set but [unset], selecting [last] to paint next. */
    private fun almostEntered(
        initial: Facelets,
        last: Int = 53,
        unset: Set<Int> = emptySet(),
    ): ManualCubeEditorState =
        ManualCubeEditorState(initial, fresh = true, initialSet = editable.toSet() - unset - last).also { it.select(last) }

    @Test
    fun `a fresh entry selects the first sticker and shows no problem until every face is entered`() {
        val state = ManualCubeEditorState(fresh = true)
        assertEquals(0, state.selected)
        assertEquals(listOf(0, 2, 1, 5, 4, 3), state.unentered)
        assertEquals(emptyList<EditorProblem>(), state.lines)
        assertEquals(emptyList<ValidationResult.Invalid>(), state.problems)
        assertEquals(emptyMap<Int, StickerProblemMark>(), state.marks)
        assertEquals(emptySet<Int>(), state.facesWithProblems)
        assertNull(state.validState)
        // A different color on Up and same-color taps on Front and Left: no face is complete, so none counts (GH #352).
        state.paint(Color.RED)
        state.select(18)
        state.paint(Color.GREEN)
        state.select(36)
        state.paint(Color.ORANGE)
        assertEquals(listOf(0, 2, 1, 5, 4, 3), state.unentered)
        assertEquals(emptyList<EditorProblem>(), state.lines)
        // Up's other seven stickers complete it: now only Up counts as entered, still with no error.
        state.select(1)
        repeat(7) { state.paint(Color.WHITE) }
        assertTrue(state.complete(0))
        assertEquals(listOf(2, 1, 5, 4, 3), state.unentered)
        assertEquals(emptyList<EditorProblem>(), state.lines)
        assertNull(state.validState)
    }

    @Test
    fun `a caller's cube counts every face as entered and selects nothing`() {
        val state = ManualCubeEditorState(twistedAndFlipped)
        assertNull(state.selected)
        assertEquals(emptyList<Int>(), state.unentered)
        assertEquals(2, state.lines.size)
        assertNull(state.checkFace)
    }

    @Test
    fun `a face entered at 180 degrees is turned to the only valid cube and its set stickers turn with it`() {
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        val state = almostEntered(entered)
        assertNull(state.validState)
        state.paint(scrambled.colors[53])
        state.settle()
        assertEquals(scrambled, state.facelets)
        assertEquals(listOf(0), state.turned)
        assertEquals(scrambled, state.validState?.toFacelets())
        assertNull(state.checkFace)
        // A turn only runs once every face is complete (GH #352), so every sticker is still set after it.
        assertEquals(editable.toSet(), state.set)
        // The next paint clears the note.
        state.select(1)
        state.paint(state.facelets.colors[1])
        assertEquals(emptyList<Int>(), state.turned)
    }

    @Test
    fun `a partly entered last face shows no problem and is not turned until its last sticker is set`() {
        // GH #352/#353: five faces complete, Up entered at 270 degrees with 7 of its 8 stickers set.
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 3))
        val state = almostEntered(entered, last = 3)
        assertEquals(listOf(0), state.unentered)
        assertTrue(state.lines.isEmpty())
        assertTrue(state.problems.isEmpty())
        assertNull(state.checkFace)
        assertNull(state.validState)
        assertEquals(entered, state.facelets)
        // Painting another Up sticker first leaves Up incomplete: still no turn.
        state.select(0)
        state.paint(entered.colors[0])
        assertEquals(emptyList<Int>(), state.turned)
        assertEquals(entered, state.facelets)
        // The 8th Up sticker completes it: the turn fit runs once, turning Up back.
        state.select(3)
        state.paint(entered.colors[3])
        state.settle()
        assertEquals(listOf(0), state.turned)
        assertEquals(scrambled, state.facelets)
        assertEquals(scrambled, state.validState?.toFacelets())
    }

    @Test
    fun `a valid entry as entered is kept even when another turning is also valid`() {
        val r2 = CubeState.SOLVED.apply((Notation.parse("R2") as NotationResult.Parsed).moves).toFacelets()
        val state = almostEntered(r2)
        state.paint(r2.colors[53])
        assertEquals(r2, state.facelets)
        assertEquals(emptyList<Int>(), state.turned)
        assertEquals(r2, state.validState?.toFacelets())
    }

    @Test
    fun `several valid turnings name the first involved face to check and mark its tab`() {
        val r2 = CubeState.SOLVED.apply((Notation.parse("R2") as NotationResult.Parsed).moves).toFacelets()
        val entered = EditorFixtures.turned(r2, mapOf(0 to 1))
        val state = almostEntered(entered)
        state.paint(entered.colors[53])
        state.settle()
        assertEquals(entered, state.facelets)
        assertEquals(0, state.checkFace)
        assertTrue(0 in state.facesWithProblems)
        assertNull(state.validState)
    }

    @Test
    fun `an entry no turning fits names a face to check`() {
        val other = (9 until Facelets.SIZE).first { it % 9 != 4 && scrambled.colors[it] != scrambled.colors[0] }
        val entered = Facelets(EditorFixtures.swap(scrambled.colors, 0, other))
        val state = almostEntered(entered)
        state.paint(entered.colors[53])
        state.settle()
        assertEquals(entered, state.facelets)
        assertNotNull(state.checkFace)
        assertNull(state.validState)
        assertTrue(state.lines.isNotEmpty())
    }

    @Test
    fun `a turn moves the selection and the update cue with their face`() {
        // Up entered at 180 degrees, its sticker 6 painted last: the fix turns Up by a half turn.
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        val state = almostEntered(entered, last = 6)
        state.paint(entered.colors[6])
        state.settle()
        assertEquals(scrambled, state.facelets)
        // Painted 6 lands on 2, and so does the selection, which stayed on it with nothing left unset.
        assertEquals(2, state.cueIndex)
        assertEquals(2, state.selected)
        assertEquals(0, state.face)
    }

    @Test
    fun `a half-turn-symmetric face entered at 270 degrees turns by the fit's quarter turn`() {
        // After F' B, Up reads the same after a half turn; entered 270 degrees, one clockwise quarter turn fits.
        val cube = CubeState.SOLVED.apply((Notation.parse("F' B") as NotationResult.Parsed).moves).toFacelets()
        val entered = EditorFixtures.turned(cube, mapOf(0 to 3))
        val state = almostEntered(entered, last = 3)
        state.paint(entered.colors[3])
        state.settle()
        assertEquals(cube, state.facelets)
        assertEquals(listOf(0), state.turned)
        // One clockwise quarter turn: 3 -> 1, the selection with it; every sticker stays set.
        assertEquals(1, state.cueIndex)
        assertEquals(1, state.selected)
        assertEquals(editable.toSet(), state.set)
    }

    @Test
    fun `wrong counts never name a face to check`() {
        val entered = Facelets(solved.toMutableList().also { it[18] = Color.RED })
        val state = almostEntered(entered)
        state.paint(entered.colors[53])
        state.settle()
        assertTrue(state.lines.first() is EditorProblem.Counts)
        assertNull(state.checkFace)
        assertEquals(emptyList<Int>(), state.turned)
        assertEquals(entered, state.facelets)
        // Non-fresh too: a caller's cube with wrong counts.
        assertNull(ManualCubeEditorState(entered).checkFace)
    }

    @Test
    fun `a restored invalid draft names its face to check at once`() {
        val r2 = CubeState.SOLVED.apply((Notation.parse("R2") as NotationResult.Parsed).moves).toFacelets()
        val state = ManualCubeEditorState(EditorFixtures.turned(r2, mapOf(0 to 1)), fresh = true, initialSet = editable.toSet())
        state.settle()
        assertEquals(0, state.checkFace)
        assertTrue(0 in state.facesWithProblems)
        // Every sticker is set, so nothing is preselected.
        assertNull(state.selected)
    }

    @Test
    fun `a restored fresh draft selects its first unset sticker`() {
        val state = ManualCubeEditorState(fresh = true, initialSet = setOf(0, 1, 2, 3, 5, 6, 7, 8, 9, 10))
        assertEquals(11, state.selected)
        assertEquals(1, state.face)
        assertEquals(0, ManualCubeEditorState(fresh = true).selected)
    }

    @Test
    fun `set stickers and complete faces are tracked, a same-color tap included`() {
        val state = ManualCubeEditorState(fresh = true)
        assertFalse(state.complete(0))
        repeat(7) { state.paint(Color.WHITE) }
        assertEquals(setOf(0, 1, 2, 3, 5, 6, 7), state.set)
        assertFalse(state.complete(0))
        state.paint(Color.WHITE)
        assertTrue(state.complete(0))
        assertFalse(state.complete(1))
    }

    @Test
    fun `completing a face while auto-advance moves on records a face-done event`() {
        val state = ManualCubeEditorState(fresh = true)
        repeat(7) { state.paint(Color.WHITE) }
        assertNull(state.faceDone)
        state.paint(Color.WHITE)
        assertEquals(FaceDone(0, 1, 1), state.faceDone)
        // Completing Front with its first sticker last moves on to Down, past Front's set stickers (GH #545).
        state.select(19)
        repeat(7) { state.paint(Color.GREEN) }
        state.select(18)
        state.paint(Color.GREEN)
        assertTrue(state.complete(2))
        assertEquals(FaceDone(2, 3, 2), state.faceDone)
        // Right's last sticker skips the complete Front: the next event names Down.
        state.select(9)
        repeat(8) { state.paint(Color.RED) }
        assertEquals(FaceDone(1, 3, 3), state.faceDone)
    }

    @Test
    fun `the saver round-trips fresh, set stickers, turned faces and the face to check`() {
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        val turned = almostEntered(entered)
        turned.paint(scrambled.colors[53])
        turned.settle()
        val restored = roundTrip(turned)
        assertEquals(turned.facelets, restored.facelets)
        assertTrue(restored.fresh)
        assertEquals(turned.set, restored.set)
        assertEquals(listOf(0), restored.turned)
        assertEquals(turned.selected, restored.selected)

        val r2 = CubeState.SOLVED.apply((Notation.parse("R2") as NotationResult.Parsed).moves).toFacelets()
        val ambiguous = almostEntered(EditorFixtures.turned(r2, mapOf(0 to 1)))
        ambiguous.paint(ambiguous.facelets.colors[53])
        ambiguous.settle()
        assertEquals(0, roundTrip(ambiguous).also { it.settle() }.checkFace)

        val caller = roundTrip(ManualCubeEditorState(scrambled))
        assertFalse(caller.fresh)
        assertNull(caller.selected)
        assertNull(caller.checkFace)
    }

    @Test
    fun `selecting a face of an entry with unset stickers selects its first unset one, else nothing (GH #545)`() {
        val state = seeded()
        state.selectFace(2)
        assertEquals(20, state.selected)
        state.selectFace(0)
        assertNull(state.selected)
        assertEquals(0, state.face)
        state.paint(Color.RED)
        assertEquals(Color.WHITE, state.facelets.colors[0])
    }

    @Test
    fun `selecting a face of an invalid entry selects its first conflicting sticker, else nothing (GH #545)`() {
        // U1 and R1 swapped: right counts, impossible pieces.
        val state = ManualCubeEditorState(swappedCorners)
        val conflicting = state.numbered.flatMap { it.positions }
        state.selectFace(1)
        assertEquals(conflicting.first { it / 9 == 1 }, state.selected)
        assertTrue(conflicting.none { it / 9 == 3 })
        state.selectFace(3)
        assertNull(state.selected)
        assertEquals(3, state.face)
    }

    @Test
    fun `a one-face tab selects the sticker needing correction only on an entry that is not valid (GH #545)`() {
        val state = ManualCubeEditorState(swappedCorners)
        val onRight = state.numbered.flatMap { it.positions }.first { it / 9 == 1 }
        state.openFace(1)
        assertEquals(onRight, state.selected)
        // A selection already on the face stays.
        state.select(10)
        state.openFace(1)
        assertEquals(10, state.selected)
        state.openFace(3)
        assertNull(state.selected)
        assertEquals(3, state.face)
        val unset = seeded()
        unset.openFace(2)
        assertEquals(20, unset.selected)
        val valid = ManualCubeEditorState()
        valid.openFace(1)
        assertNull(valid.selected)
        assertEquals(1, valid.face)
    }

    @Test
    fun `a seeded editor with every sticker set but invalid opens on the first conflicting one (GH #545)`() {
        val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable).toSet()
        val state = ManualCubeEditorState(swappedCorners, initialSet = editable, seeded = true)
        assertEquals(8, state.selected)
        assertEquals(0, state.face)
        val right =
            ManualCubeEditorState(
                Facelets(
                    solved.toMutableList().also {
                        it[9] = Color.BLUE
                        it[45] = Color.RED
                    },
                ),
                initialSet = editable,
                seeded = true,
            )
        val first = right.numbered.flatMap { it.positions }.first()
        assertEquals(first, right.selected)
        assertEquals(first / 9, right.face)
        // Twist and flip name no sticker: nothing is selected, on Up.
        val global = ManualCubeEditorState(twistedAndFlipped, initialSet = editable, seeded = true)
        assertNull(global.selected)
        assertEquals(0, global.face)
    }

    @Test
    fun `a seeded editor opens on the conflicting sticker whose color is on more than nine (GH #545)`() {
        val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable).toSet()
        val cube = CubeState.SOLVED.apply((Notation.parse("R U F' L2 D") as NotationResult.Parsed).moves).toFacelets()
        // Front's sixth sticker (green) read as white: Right 4, the other half of the bad edge, is right.
        val entered = Facelets(cube.colors.toMutableList().also { it[23] = Color.WHITE })
        val state = ManualCubeEditorState(entered, initialSet = editable, seeded = true)
        assertEquals(listOf(12, 23), state.numbered.flatMap { it.positions })
        assertEquals(23, state.selected)
        assertEquals(2, state.face)
        state.selectFace(1)
        assertEquals(12, state.selected)
    }

    @Test
    fun `a later piece's sticker of a color on more than nine comes before the first piece's (GH #545)`() {
        val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable).toSet()
        val colors = swappedCorners.colors.toMutableList().also { it[34] = Color.GREEN }
        val state = ManualCubeEditorState(Facelets(colors), initialSet = editable, seeded = true)
        assertTrue(34 !in state.numbered.first().positions)
        assertEquals(34, state.selected)
    }

    private val swappedCorners =
        Facelets(
            solved.toMutableList().also {
                it[0] = Color.RED
                it[9] = Color.WHITE
            },
        )

    @Test
    fun `selecting a face selects its first sticker and ignores out-of-range faces`() {
        val state = ManualCubeEditorState()
        assertNull(state.selected)
        state.selectFace(5)
        assertEquals(45, state.selected)
        assertEquals(5, state.face)
        state.selectFace(1)
        assertEquals(9, state.selected)
        assertEquals(1, state.face)
        state.selectFace(6)
        state.selectFace(-1)
        assertEquals(9, state.selected)
    }

    /** Up entered at 180 degrees, every sticker set but 6, which is selected to paint. */
    private fun halfTurnedUp(): Pair<ManualCubeEditorState, Facelets> {
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        return almostEntered(entered, last = 6) to entered
    }

    @Test
    fun `a pending turn search turns nothing, shows no problem and keeps the entry invalid`() =
        runBlocking {
            val (state, entered) = halfTurnedUp()
            val held = HeldDispatcher()
            state.paint(entered.colors[6])
            val search = async(Dispatchers.Unconfined) { state.search(held) }
            // The search waits on its dispatcher: the caller's thread went on.
            assertEquals(1, held.pending)
            assertEquals(entered, state.facelets)
            assertEquals(emptyList<Int>(), state.turned)
            assertEquals(emptyList<ValidationResult.Invalid>(), state.problems)
            assertEquals(emptyList<EditorProblem>(), state.lines)
            assertEquals(emptySet<Int>(), state.facesWithProblems)
            assertNull(state.checkFace)
            assertNull(state.validState)
            assertNull(state.cue)
            assertEquals(6, state.resume.pendingPaint)
            held.release()
            assertTrue(search.await())
            assertEquals(scrambled, state.facelets)
            assertEquals(listOf(0), state.turned)
            assertEquals(2, state.cue?.index)
            assertNull(state.resume.pendingPaint)
            assertNull(state.searchInput)
        }

    @Test
    fun `a search the stickers have moved past is discarded`() =
        runBlocking {
            val (state, entered) = halfTurnedUp()
            val held = HeldDispatcher()
            state.paint(entered.colors[6])
            val search = async(Dispatchers.Unconfined) { state.search(held) }
            // Another paint breaks the color counts before the result arrives.
            val other = Color.entries.first { it != entered.colors[0] }
            state.paintAt(0, other)
            held.release()
            assertFalse(search.await())
            assertEquals(Facelets(entered.colors.toMutableList().also { it[0] = other }), state.facelets)
            assertEquals(emptyList<Int>(), state.turned)
            assertNull(state.resume.pendingPaint)
            assertTrue(state.lines.first() is EditorProblem.Counts)
        }

    @Test
    fun `a restored editor with a waiting paint searches again and applies the turn`() {
        val (state, entered) = halfTurnedUp()
        state.paint(entered.colors[6])
        val restored = roundTrip(state)
        assertEquals(6, restored.resume.pendingPaint)
        assertEquals(entered, restored.facelets)
        assertEquals(emptyList<EditorProblem>(), restored.lines)
        assertTrue(restored.settle())
        assertEquals(scrambled, restored.facelets)
        assertEquals(listOf(0), restored.turned)
        assertEquals(2, restored.selected)
        assertEquals(2, restored.cue?.index)
    }

    @Test
    fun `a caller's cube shows its lines before its search, which turns nothing until a paint`() {
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        val state = ManualCubeEditorState(entered)
        val lines = state.lines
        assertTrue(lines.isNotEmpty())
        assertFalse(state.settle())
        assertEquals(entered, state.facelets)
        assertEquals(lines, state.lines)
        assertNull(state.checkFace)
        // A paint of the searched stickers settles at once and applies the fit.
        state.paintAt(0, entered.colors[0])
        assertEquals(scrambled, state.facelets)
        assertEquals(listOf(0), state.turned)
    }

    @Test
    fun `update cue serials never restart, even in a new editor`() {
        val first = ManualCubeEditorState()
        first.paintAt(0, Color.RED)
        val serial = first.cue!!.serial
        first.dropCue()
        assertNull(first.cue)
        val second = ManualCubeEditorState()
        second.paintAt(0, Color.RED)
        assertTrue(second.cue!!.serial > serial)
    }

    @Test
    fun `a resume puts the selection, the shown face and the turned note back`() {
        val (state, entered) = halfTurnedUp()
        state.paint(entered.colors[6])
        state.settle()
        state.showFace(4)
        val reopened = ManualCubeEditorState(state.facelets, fresh = true, initialSet = state.set)
        reopened.restore(state.resume)
        assertNull(reopened.selected)
        assertEquals(4, reopened.face)
        assertEquals(listOf(0), reopened.turned)
    }

    /** Runs a pending turn search inline. */
    private fun ManualCubeEditorState.settle(): Boolean = runBlocking { search(Dispatchers.Unconfined) }

    private fun roundTrip(state: ManualCubeEditorState): ManualCubeEditorState {
        val saved = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(state) }
        return ManualCubeEditorState.Saver.restore(saved!!)!!
    }

    @Test
    fun `paint mode paints a sticker directly, keeps the selection and records no face-done event`() {
        val state = ManualCubeEditorState(fresh = true)
        listOf(0, 1, 2, 3, 5, 6, 7, 8).forEach { state.paintAt(it, Color.RED) }
        assertTrue((0 until 9).filter { it != 4 }.all { state.facelets.colors[it] == Color.RED })
        assertTrue(state.complete(0))
        assertEquals(0, state.selected)
        assertEquals(0, state.face)
        assertEquals(8, state.cueIndex)
        assertNull(state.faceDone)
        // A same-color paint still marks the sticker set; a center is ignored.
        state.paintAt(9, Color.RED)
        assertTrue(9 in state.set)
        state.paintAt(13, Color.BLUE)
        assertEquals(Color.RED, state.facelets.colors[13])
        assertFalse(13 in state.set)
        assertEquals(9, state.cueIndex)
    }

    @Test
    fun `paint mode applies the unique turn fit and moves the selection and the cue with the face`() {
        val entered = EditorFixtures.turned(scrambled, mapOf(0 to 2))
        val state = almostEntered(entered, last = 6)
        state.paintAt(6, entered.colors[6])
        state.settle()
        assertEquals(scrambled, state.facelets)
        assertEquals(listOf(0), state.turned)
        // Painted 6 lands on 2, and so does the paused selection on 6.
        assertEquals(2, state.cueIndex)
        assertEquals(2, state.selected)
        assertEquals(scrambled, state.validState?.toFacelets())
    }

    /** GH #321: a seeded editor with U read whole, two F stickers read, every other non-center sticker unset. */
    private val seededSet = ((0 until 9).filter { it != 4 } + listOf(18, 19)).toSet()

    private fun seeded() = ManualCubeEditorState(CubeState.SOLVED.toFacelets(), initialSet = seededSet, seeded = true)

    @Test
    fun `a seeded editor counts a face entered only once all its stickers are set`() {
        val state = seeded()
        assertTrue(state.entered(0))
        assertFalse(state.entered(2))
        assertEquals(listOf(2, 1, 5, 4, 3), state.unentered)
        assertTrue(state.isUnset(9))
        assertFalse(state.isUnset(18))
        assertFalse(state.isUnset(13))
        assertFalse(state.isUnset(0))
        // While any face is unentered: no problem, no line, no valid state.
        assertTrue(state.problems.isEmpty())
        assertTrue(state.lines.isEmpty())
        assertNull(state.validState)
        assertNull(state.checkFace)
        // It opens on the first unset sticker.
        assertEquals(9, state.selected)
    }

    @Test
    fun `painting or paint mode sets an unset sticker of a seeded editor`() {
        val state = seeded()
        state.paint(Color.BLUE)
        assertFalse(state.isUnset(9))
        assertEquals(Color.BLUE, state.facelets.colors[9])
        assertEquals(10, state.selected)
        state.paintAt(20, Color.GREEN)
        assertFalse(state.isUnset(20))
        assertEquals(10, state.selected)
    }

    @Test
    fun `auto-advance in a seeded editor goes only to a sticker not yet set, wrapping around (GH #545)`() {
        val state = seeded()
        // 18 and 19 were read by the scan: 17 moves on past them.
        state.select(17)
        state.paint(Color.RED)
        assertEquals(20, state.selected)
        // Fixing a sticker that has its color goes to the next unset one, not to its neighbor.
        state.select(0)
        state.paint(Color.WHITE)
        assertEquals(9, state.selected)
        // The last sticker wraps back to the first unset one.
        state.select(53)
        state.paint(Color.BLUE)
        assertEquals(9, state.selected)
        assertEquals(1, state.face)
    }

    @Test
    fun `auto-advance stays on the painted sticker once none is left unset (GH #545)`() {
        val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable).toSet()
        val state = ManualCubeEditorState(initialSet = editable - 20, seeded = true)
        assertEquals(20, state.selected)
        state.paint(Color.GREEN)
        assertEquals(20, state.selected)
        assertEquals(CubeState.SOLVED, state.validState)
        assertNull(state.faceDone)
        // Fixing any sticker now keeps the selection on it.
        state.select(0)
        state.paint(Color.RED)
        assertEquals(0, state.selected)
        state.paint(Color.WHITE)
        assertEquals(CubeState.SOLVED, state.validState)
    }

    @Test
    fun `auto-advance in a fresh editor skips the stickers already entered (GH #545)`() {
        val state = ManualCubeEditorState(fresh = true, initialSet = (9 until 18).toSet())
        state.select(8)
        state.paint(Color.WHITE)
        assertEquals(18, state.selected)
        assertEquals(2, state.face)
    }

    @Test
    fun `an editor opened on a caller's cube still advances in order over its set stickers`() {
        val state = ManualCubeEditorState(initialSet = (9 until 18).toSet())
        state.select(8)
        state.paint(Color.WHITE)
        assertEquals(9, state.selected)
    }

    @Test
    fun `a selection moved while a turn search is pending turns with its own face`() {
        val (state, entered) = halfTurnedUp()
        state.paint(entered.colors[6])
        state.select(0)
        state.settle()
        // Up turns by a half turn: the painted 6 lands on 2, the selected 0 on 8.
        assertEquals(2, state.cueIndex)
        assertEquals(8, state.selected)
    }

    @Test
    fun `a seeded editor validates normally once every sticker is set`() {
        val state = seeded()
        val editable = (0 until Facelets.SIZE).filter(ManualCubeEditorState::isEditable)
        for (index in editable - seededSet) state.paintAt(index, solved[index])
        assertTrue(state.unentered.isEmpty())
        assertEquals(CubeState.SOLVED, state.validState)
        state.paintAt(0, Color.YELLOW)
        assertNull(state.validState)
        assertTrue(state.lines.isNotEmpty())
    }

    @Test
    fun `a seeded editor survives recreation with its unset stickers`() {
        val state = seeded()
        val saved = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(state) }
        val restored = ManualCubeEditorState.Saver.restore(saved!!)!!
        assertTrue(restored.seeded)
        assertEquals(seededSet, restored.set)
        assertTrue(restored.isUnset(9))
        assertEquals(state.selected, restored.selected)
        val plain = ManualCubeEditorState()
        val savedPlain = with(ManualCubeEditorState.Saver) { SaverScope { true }.save(plain) }
        assertFalse(ManualCubeEditorState.Saver.restore(savedPlain!!)!!.seeded)
    }
}
