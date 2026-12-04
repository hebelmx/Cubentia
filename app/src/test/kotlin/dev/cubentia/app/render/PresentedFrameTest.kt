package dev.cubentia.app.render

import dev.cubentia.app.session.whiteCrossLesson
import dev.cubentia.app.ui.lesson.DemonstrationPlayerState
import dev.cubentia.domain.cube.Axis
import dev.cubentia.domain.cube.CubeRotation
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.playback.DemonstrationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PresentedFrameTest {
    /** The solved cube with the two stickers of one edge swapped: a flipped edge. */
    private val illegal: Facelets =
        CubeState.SOLVED.toFacelets().colors.toMutableList().let { colors ->
            colors[5] = colors[10].also { colors[10] = colors[5] }
            Facelets(colors)
        }

    @Test fun faceletsThatAreNotALegalCubeHaveNoCubeState() {
        assertNull(PresentedFrame(illegal, null).cubeState)
    }

    @Test fun legalReorientedFaceletsGiveTheirCubeState() {
        val state = CubeState.SOLVED.apply(CubeRotation(Axis.Y, Turn.CLOCKWISE)).apply(FaceTurn(Face.R, Turn.CLOCKWISE))
        assertEquals(state, PresentedFrame(state.toFacelets(), null).cubeState)
    }

    @Test fun shownStateFallsBackToTheTransportPositionWhenTheFrameIsNotALegalCube() {
        val demonstration = (Demonstration.of(whiteCrossLesson()) as DemonstrationResult.Ready).demonstration
        val state = DemonstrationPlayerState(demonstration, reduceMotion = true)
        state.stepForward()
        state.renderer.snapNow(illegal)
        val atPosition = demonstration.start.apply(demonstration.moves.take(state.position))
        assertEquals(1, state.position)
        assertNotEquals(demonstration.start, atPosition)
        assertEquals(atPosition, state.shownState)
    }
}
