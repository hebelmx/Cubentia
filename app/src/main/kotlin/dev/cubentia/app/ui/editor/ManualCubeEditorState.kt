package dev.cubentia.app.ui.editor

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.ConflictingStickers
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.StickerOrder
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.recognition.FaceTurnFit
import dev.cubentia.domain.recognition.ScanAssembler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * A face just completed by a paint while auto-advance moved on to [next] (URFDLB indices); [serial] tells one event
 * from the next, so the face-done line shows once per event.
 */
data class FaceDone(
    val face: Int,
    val next: Int,
    val serial: Int,
)

/**
 * Where an editor was, beyond its stickers and set stickers, so a caller keeping a draft can reopen it there: the
 * [selected] sticker, the shown [face], the [turned] faces and [pendingPaint], the painted sticker still waiting for its
 * turn search (null when none is).
 */
data class EditorResume(
    val selected: Int?,
    val face: Int,
    val turned: List<Int>,
    val pendingPaint: Int?,
)

/**
 * The Manual Cube Editor's state (FR-14): the entered [facelets], the [selected] sticker and the
 * [face] shown when a compact window edits one face at a time. Painting auto-advances the selection
 * along the review net's order (EXPERIENCE.md "Sticker review net"), so a face takes about one touch
 * per sticker. Centers are always the home-frame colors (WHITE U, GREEN F) and cannot be selected.
 * Validation is derived live through [CubeValidator]; this is not a session (AD-3/AD-20), so nothing
 * here is persisted or goes through a reducer.
 *
 * A [fresh] editor (opened on the default solved cube with no caller cube, #253) counts a face as entered only once all
 * its stickers are [set] ([complete], GH #352/#353), shows no problem until every face is entered ([unentered]) and opens with the first sticker
 * selected. Once every face is entered, the stickers are invalid and every color count is right, the faces' quarter turns
 * are tried through [ScanAssembler.orient] (AD-9) by [search], off the caller's thread ([searchInput]). After a paint, a
 * unique fit replaces the stickers ([turned]), turning the set flags, the selection and [cueIndex] with them; otherwise
 * [checkFace] names the face to check. While a paint waits for its search no problem is shown.
 *
 * A [seeded] editor (GH #321: a Solve-tab scan fell back to it) holds the scanned stickers as [set] and every other
 * non-center sticker [isUnset] (its color in [facelets] is only a placeholder, drawn as a blank well); a face counts as
 * entered only once all its stickers are set ([complete]), and it opens on the first unset sticker, else (all set but
 * invalid) the conflicting one to correct first (GH #545, [conflicting]).
 */
class ManualCubeEditorState(
    initial: Facelets = CubeState.SOLVED.toFacelets(),
    val fresh: Boolean = false,
    initialSet: Set<Int> = emptySet(),
    val seeded: Boolean = false,
) {
    /** The stickers as entered, centers forced to home colors. */
    var facelets: Facelets by mutableStateOf(withHomeCenters(initial))
        private set

    /** Stickers painted in this editor (a same-color tap included), carried over from [initialSet]. */
    var set: Set<Int> by mutableStateOf(initialSet.filterTo(mutableSetOf(), ::isEditable))
        private set

    /**
     * The sticker the next palette color paints (moved on by [paint]). A [fresh] or [seeded] editor is created on the
     * first sticker in [StickerOrder] not yet [set] (when every sticker is set: on a [seeded] one the conflicting one to
     * correct first, else null), so reopening a draft does not start on an entered one; [restore] then puts back a saved
     * selection.
     */
    var selected: Int? by mutableStateOf(if (fresh || seeded) StickerOrder.next(Facelets.SIZE - 1, wrap = true) { it !in set } else null)
        private set

    /** The face (URFDLB index) shown in one-face mode; follows the selected sticker. */
    var face: Int by mutableIntStateOf(selected?.let { it / PER_FACE } ?: 0)
        private set

    /** The sticker the last paint set, moved with its face when that paint turned it: where the update cue plays. */
    var cueIndex: Int? by mutableStateOf(null)
        private set

    /**
     * The update cue to play: set when a paint settles (at once, or when its turn search returns), null before, and
     * after [dropCue].
     */
    var cue: StickerCue? by mutableStateOf(null)
        private set

    /** The sticker of a paint still waiting for the turn search of the stickers it left; null when none is. */
    private var pendingPaint: Int? by mutableStateOf(null)

    /** The stickers of the last turn search that returned, with its result. */
    private var searched: Pair<Facelets, FaceTurnFit>? by mutableStateOf(null)

    /** Faces (URFDLB indices) the last paint turned to fit the only valid cube; cleared by the next paint. */
    var turned: List<Int> by mutableStateOf(emptyList())
        private set

    /** The last face-done event, or null before any. */
    var faceDone: FaceDone? by mutableStateOf(null)
        private set

    /**
     * Whether [face] counts as entered: when [fresh] or [seeded], once it is [complete] (GH #352/#353: a partly entered
     * face is never turned or checked); else always.
     */
    fun entered(face: Int): Boolean = if (fresh || seeded) complete(face) else true

    /** Whether sticker [index] of a [seeded] editor has no color yet (a blank well); never a center. */
    fun isUnset(index: Int): Boolean = seeded && isEditable(index) && index !in set

    /** Whether all 8 non-center stickers of [face] are [set]. */
    fun complete(face: Int): Boolean = stickersOf(face).filter(::isEditable).all { it in set }

    /** Faces not yet entered, in Learner order U, F, R, B, L, D; empty unless [fresh] or [seeded]. */
    val unentered: List<Int> by derivedStateOf { LEARNER_ORDER.filter { !entered(it) } }

    /**
     * Whether [facelets] call for a turn search: every face is entered, the stickers are invalid and every color appears
     * exactly 9 times (a turn never changes counts).
     */
    private val turnable: Boolean by derivedStateOf {
        val colors = facelets.colors
        unentered.isEmpty() &&
            Color.entries.all { color -> colors.count { it == color } == PER_COLOR } &&
            CubeValidator.validate(facelets) !is ValidationResult.Valid
    }

    /** The stickers [search] has still to try the faces' turns on; null when there is nothing to search. */
    val searchInput: Facelets? by derivedStateOf { facelets.takeIf { turnable && searched?.first != it } }

    /** The quarter-turn fit of [facelets] once searched; null while unsearched or when no search applies. */
    private val fit: FaceTurnFit? by derivedStateOf { searched?.takeIf { turnable && it.first == facelets }?.second }

    /**
     * Whether a paint is waiting for its turn search: its stickers may still turn, so no problem is shown yet and the
     * editor ignores palette and paint-mode paints (GH #556).
     */
    val awaitingTurn: Boolean by derivedStateOf { pendingPaint != null && searchInput != null }

    /**
     * The first face to check (Learner order) when the counts are right but no turning, or several, fit; null
     * otherwise. Derived from the stickers, so it survives recreation and a Solve tab switch.
     */
    val checkFace: Int? by derivedStateOf {
        (fit as? FaceTurnFit.Unresolved)?.let { unresolved ->
            val involved = unresolved.involved.map { it.ordinal }
            LEARNER_ORDER.firstOrNull { it in involved }
        }
    }

    /** Every reported failure of [facelets], in validator order; empty while faces are [unentered] or a paint waits. */
    val problems: List<ValidationResult.Invalid> by derivedStateOf {
        if (unentered.isNotEmpty() || awaitingTurn) emptyList() else CubeValidator.problems(facelets)
    }

    /** The problem lines to show (counts, named pieces, global rules), empty while faces are [unentered] or a paint waits. */
    val lines: List<EditorProblem> by derivedStateOf {
        if (unentered.isNotEmpty() || awaitingTurn) emptyList() else EditorProblems.of(facelets, problems)
    }

    /** The numbered problems (those naming a piece), in line order; problem number = position + 1. */
    val numbered: List<EditorProblem.Piece> by derivedStateOf { lines.filterIsInstance<EditorProblem.Piece>() }

    /** Numbered markers for every sticker of a numbered problem's piece (Scan review's markers, nothing focused). */
    val marks: Map<Int, StickerProblemMark> by derivedStateOf {
        numbered.flatMap { it.piece }.distinct().associateWith { sticker ->
            StickerProblemMark(
                numbers = numbered.indices.filter { sticker in numbered[it].piece }.map { it + 1 },
                conflicts = numbered.indices.filter { sticker in numbered[it].positions }.map { it + 1 },
                focusedNumber = null,
            )
        }
    }

    // A seeded entry with every sticker set opens on what needs correction (GH #545).
    init {
        if (seeded && selected == null) conflicting()?.let(::select)
    }

    /** Sticker indices of the numbered problems' pieces, to outline with the cube-highlight rule. */
    val outlined: Set<Int> by derivedStateOf { marks.keys }

    /** Faces (URFDLB indices) whose tab carries the warning dot: holding an [outlined] sticker, or [checkFace]. */
    val facesWithProblems: Set<Int> by derivedStateOf {
        outlined.mapTo(mutableSetOf()) { it / PER_FACE }.also { faces -> checkFace?.let(faces::add) }
    }

    /** The validated state of exactly [facelets], or null while they are invalid or faces are [unentered]. */
    val validState: CubeState? by derivedStateOf {
        if (unentered.isNotEmpty()) null else (CubeValidator.validate(facelets) as? ValidationResult.Valid)?.state
    }

    /** Selects sticker [index] for painting; centers and out-of-range indices are ignored. */
    fun select(index: Int) {
        if (!isEditable(index)) return
        selected = index
        face = index / PER_FACE
    }

    /**
     * Shows face [face] in one-face mode; a selection on another face is cleared so the palette never
     * paints a hidden sticker. Out-of-range faces are ignored.
     */
    fun showFace(face: Int) {
        if (face !in 0 until FACES) return
        this.face = face
        if (selected?.let { it / PER_FACE } != face) selected = null
    }

    /**
     * Moves to face [face] (the full-net status strip's tab tap). While the entry is valid its first editable sticker is
     * selected; else only a sticker needing correction (GH #545): its first unset one, else its conflicting one to
     * correct first, else nothing. Out-of-range faces are ignored.
     */
    fun selectFace(face: Int) {
        if (face !in 0 until FACES) return
        this.face = face
        selected = if (validState != null) face * PER_FACE else needingCorrection(face)
    }

    /**
     * The one-face tab tap: [showFace], and when that leaves nothing selected on an entry that is not valid, selects the
     * face's sticker needing correction, as [selectFace] does (GH #545).
     */
    fun openFace(face: Int) {
        if (face !in 0 until FACES) return
        showFace(face)
        if (selected == null && validState == null) selected = needingCorrection(face)
    }

    /** The first unset sticker of [face], else its [conflicting] one; null when it needs no correction. */
    private fun needingCorrection(face: Int): Int? =
        stickersOf(face).firstOrNull { (fresh || seeded) && isEditable(it) && it !in set } ?: conflicting(face)

    /**
     * The conflicting sticker of the numbered problems to correct first ([ConflictingStickers.firstToCorrect]), on
     * [face] when given; null when none names one.
     */
    private fun conflicting(face: Int? = null): Int? =
        ConflictingStickers.firstToCorrect(
            numbered.flatMap { it.positions }.filter { isEditable(it) && (face == null || it / PER_FACE == face) },
            facelets.colors,
        )

    /**
     * Paints the selected sticker [color] and marks it [set], then advances the selection along [StickerOrder]
     * (URFDLB row-major, centers skipped, crossing faces), so [face] follows it. On a [fresh] or [seeded] entry it goes
     * to the next sticker not yet [set], wrapping around, so it never moves onto one that has its color (GH #545); once
     * none is left the selection stays put. Else it goes to the next sticker, and stays put after sticker 53 (no
     * wrap). A tap of the color the sticker already holds still advances. Ignored while nothing is selected. Completing a face while the selection moves to another face records
     * a [faceDone]. The paint settles at once unless the stickers it leaves have still to be searched ([searchInput]).
     */
    fun paint(color: Color) {
        val index = selected ?: return
        val painted = index / PER_FACE
        val wasComplete = complete(painted)
        setSticker(index, color)
        val next = advanceFrom(index)
        select(next)
        if (!wasComplete && complete(painted) && next / PER_FACE != painted) {
            faceDone = FaceDone(painted, next / PER_FACE, (faceDone?.serial ?: 0) + 1)
        }
        settle(index)
    }

    /** Where auto-advance goes from the just-painted sticker [index]; [index] itself when there is nowhere to go. */
    private fun advanceFrom(index: Int): Int =
        if (fresh || seeded) {
            StickerOrder.next(index, wrap = true) { it !in set } ?: index
        } else {
            StickerOrder.next(index) ?: index
        }

    /**
     * Paint mode (#249): paints sticker [index] [color] and marks it [set] (a same-color tap included), with the same
     * update cue and turn fit as [paint], but leaves the selection where it is and records no [faceDone]. Centers and
     * out-of-range indices are ignored.
     */
    fun paintAt(
        index: Int,
        color: Color,
    ) {
        if (!isEditable(index)) return
        setSticker(index, color)
        settle(index)
    }

    /**
     * Searches [searchInput] on [dispatcher] and, back on the caller's, keeps the result unless the stickers changed
     * meanwhile. A waiting paint then settles; true when that turned faces, so the caller has new stickers to keep.
     */
    suspend fun search(dispatcher: CoroutineDispatcher): Boolean {
        val input = searchInput ?: return false
        val found = withContext(dispatcher) { ScanAssembler.orient(input) }
        if (facelets != input) return false
        searched = input to found
        return finishPaint()
    }

    /** Forgets the update cue, so a sticker that was not shown when it was set never plays it later. */
    fun dropCue() {
        cue = null
    }

    /** What [restore] needs to put an editor on the same stickers back here. */
    val resume: EditorResume
        get() = EditorResume(selected, face, turned, pendingPaint)

    /** Puts the selection, the shown face, the turned note and a waiting paint back as [resume] left them. */
    fun restore(resume: EditorResume) {
        selected = null
        resume.selected?.let(::select)
        showFace(resume.face)
        turned = resume.turned
        pendingPaint = resume.pendingPaint?.takeIf(::isEditable)
    }

    /** Sets sticker [index] to [color], marks it [set], clears [turned] and puts the update cue on it. */
    private fun setSticker(
        index: Int,
        color: Color,
    ) {
        if (facelets.colors[index] != color) {
            facelets = Facelets(facelets.colors.toMutableList().also { it[index] = color })
        }
        set = set + index
        turned = emptyList()
        cueIndex = index
        cue = null
    }

    /** Settles the paint of sticker [index] at once, or leaves it waiting for its turn search. */
    private fun settle(index: Int) {
        pendingPaint = index
        if (searchInput == null) finishPaint()
    }

    /** Applies the fit to the waiting paint, if any, and sets its update cue; true when that turned faces. */
    private fun finishPaint(): Boolean {
        val index = pendingPaint ?: return false
        pendingPaint = null
        cueIndex = index
        val turnedFaces = applyFit(index)
        cue = StickerCue(cueIndex ?: index, ++lastCueSerial)
        return turnedFaces
    }

    /**
     * With a unique quarter-turn fit, replaces the stickers by it and turns the set flags, the selection and the update
     * cue of the just-painted sticker [index] with their faces; true when it did.
     */
    private fun applyFit(index: Int): Boolean {
        val resolved = fit as? FaceTurnFit.Resolved ?: return false
        if (resolved.turns.isEmpty()) return false
        val turns = resolved.turns.mapKeys { it.key.ordinal }

        fun moved(sticker: Int): Int = turnedIndex(sticker, turns[sticker / PER_FACE] ?: 0)
        set = set.mapTo(mutableSetOf(), ::moved)
        selected = selected?.let(::moved)
        cueIndex = moved(index)
        facelets = resolved.facelets
        turned = resolved.turned.map { it.ordinal }
        return true
    }

    companion object {
        /** The last update cue's serial: never reset, since a net that outlives a state remembers the serials it played. */
        private var lastCueSerial = 0

        private const val PER_FACE = 9
        private const val PER_COLOR = 9
        private const val CENTER_CELL = 4
        private const val FACES = 6

        /** The Learner's face order (URFDLB indices): U, F, R, B, L, D. */
        val LEARNER_ORDER = listOf(0, 2, 1, 5, 4, 3)

        /** Whether sticker [index] is a center (fixed to its home color). */
        fun isCenter(index: Int): Boolean = index % PER_FACE == CENTER_CELL

        /** Whether the Learner may select and paint sticker [index]. */
        fun isEditable(index: Int): Boolean = index in 0 until Facelets.SIZE && !isCenter(index)

        private fun stickersOf(face: Int): IntRange = face * PER_FACE until (face + 1) * PER_FACE

        /** Where sticker [index] lands when its face is turned [turns] clockwise quarter turns (centers stay). */
        internal fun turnedIndex(
            index: Int,
            turns: Int,
        ): Int {
            val face = index / PER_FACE
            val cells = ScanAssembler.rotateClockwise((0 until PER_FACE).toList(), turns)
            return face * PER_FACE + cells.indexOf(index % PER_FACE)
        }

        /**
         * Persists, across recreation: the 54 color ordinals, the selected index (-1 for none), the shown face, fresh
         * (1 or 0), the set stickers and the turned faces (each as a count then the indices), seeded (1 or 0) and the
         * painted sticker waiting for its turn search (-1 for none). The face to check comes from searching the stickers
         * again, so it is not saved.
         */
        internal val Saver: Saver<ManualCubeEditorState, Any> =
            listSaver(
                save = { state ->
                    buildList {
                        addAll(state.facelets.colors.map { it.ordinal })
                        add(state.selected ?: -1)
                        add(state.face)
                        add(if (state.fresh) 1 else 0)
                        add(state.set.size)
                        addAll(state.set.sorted())
                        add(state.turned.size)
                        addAll(state.turned)
                        add(if (state.seeded) 1 else 0)
                        add(state.pendingPaint ?: -1)
                    }
                },
                restore = { saved ->
                    var at = Facelets.SIZE
                    val colors = Facelets(saved.take(Facelets.SIZE).map { Color.entries[it] })
                    val selected = saved[at++]
                    val face = saved[at++]
                    val fresh = saved[at++] == 1
                    val set = saved.subList(at + 1, at + 1 + saved[at]).toSet().also { at += 1 + it.size }
                    val turned = saved.subList(at + 1, at + 1 + saved[at]).toList().also { at += 1 + it.size }
                    val seeded = saved.getOrNull(at) == 1
                    val pendingPaint = saved.getOrNull(at + 1)?.takeIf { it >= 0 }
                    ManualCubeEditorState(colors, fresh, set, seeded).also { state ->
                        state.restore(EditorResume(selected.takeIf { it >= 0 }, face, turned, pendingPaint))
                    }
                },
            )

        private fun withHomeCenters(facelets: Facelets): Facelets =
            Facelets(
                facelets.colors.mapIndexed { index, color ->
                    if (isCenter(index)) Color.home(Face.entries[index / PER_FACE]) else color
                },
            )
    }
}
