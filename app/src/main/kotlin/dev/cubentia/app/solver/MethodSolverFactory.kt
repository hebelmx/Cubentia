package dev.cubentia.app.solver

import dev.cubentia.application.usecase.SolveByMethod
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.content.ContentBundle
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.method.MethodSegment
import dev.cubentia.domain.method.SolveMethod
import javax.inject.Inject
import javax.inject.Singleton

/** Builds the method-shaped solve (FR-30, AD-21) for a loaded [ContentBundle]; the app's one reads the real Algorithm Statuses. */
fun interface MethodSolverFactory {
    fun create(bundle: ContentBundle): SolveByMethod
}

/**
 * Method solutions already built in this app process, by input cube, method and, for the faster methods, the set of
 * preferred (*Learning* or *Learned*) Algorithms (Story 15.3, GH #503), so choosing a style again rebuilds it only
 * once that set differs. In memory only: a `SOLVE_PLAYBACK` is never resumed after the app closes (AD-3). Use from the
 * main thread.
 */
@Singleton
class MethodSolutionCache
    @Inject
    constructor() {
        private val built = HashMap<Key, List<MethodSegment>>()

        operator fun get(
            input: Facelets,
            method: SolveMethod,
            statuses: Map<AlgorithmId, AlgorithmStatus>,
        ): List<MethodSegment>? = built[key(input, method, statuses)]

        operator fun set(
            input: Facelets,
            method: SolveMethod,
            statuses: Map<AlgorithmId, AlgorithmStatus>,
            segments: List<MethodSegment>,
        ) {
            built[key(input, method, statuses)] = segments
        }

        private fun key(
            input: Facelets,
            method: SolveMethod,
            statuses: Map<AlgorithmId, AlgorithmStatus>,
        ): Key {
            // The beginner method uses no Library Algorithm.
            val preferred =
                if (method == SolveMethod.BEGINNER) {
                    emptySet()
                } else {
                    statuses.filterValues { it == AlgorithmStatus.LEARNING || it == AlgorithmStatus.LEARNED }.keys.toSet()
                }
            return Key(input, method, preferred)
        }

        private data class Key(
            val input: Facelets,
            val method: SolveMethod,
            val preferred: Set<AlgorithmId>,
        )
    }
