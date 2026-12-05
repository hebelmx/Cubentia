package dev.cubentia.app.render

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.ValidationResult

/**
 * The drawn stickers and the presented turn of a [Cube3DRenderer] at one moment, published as one
 * value so what is read from them (the cube's summary and face reading, a Demonstration's arrow,
 * emphasis and Move label) never mixes two moments. It holds no emphasis or arrow of its own; the
 * Learner stage's hint arrow and emphasis come from the session.
 */
data class PresentedFrame(
    /** The stickers of the drawn cube: while a turn is presenting, those from before it commits. */
    val facelets: Facelets,
    /**
     * The item the queue is presenting: the animating one, kept across the gap to the next waiting
     * item, or, after a Snap in that gap, the turn waiting next (GH #557); null once the queue is idle.
     */
    val turn: PresentationItem.Animate?,
) {
    /** The presented turn's Move (the inverse during Undo or Step Back); null once the queue is idle. */
    val move: Move? get() = turn?.move

    /** The presented turn's [PresentationItem.revision]; null once the queue is idle. */
    val revision: Long? get() = turn?.revision

    /** The drawn cube as a Cube State; null when [facelets] are not a legal cube. */
    val cubeState: CubeState? by lazy { (CubeValidator.validate(facelets) as? ValidationResult.Valid)?.state }
}
