package dev.cubentia.application.usecase

import dev.cubentia.domain.content.Algorithm
import dev.cubentia.domain.content.Case
import dev.cubentia.domain.content.CaseId
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.lastlayer.LastLayerMatcherResult
import dev.cubentia.domain.lastlayer.LastLayerReading
import dev.cubentia.domain.lastlayer.LastLayerView

sealed interface Recognition {
    data class Unique(
        val caseId: CaseId,
    ) : Recognition

    data class Several(
        val caseIds: Set<CaseId>,
    ) : Recognition

    data object NoFit : Recognition

    data object LastLayerSolved : Recognition

    data object NotAtLastLayer : Recognition
}

class RecognizeCase private constructor(
    private val matcher: LastLayerMatcher,
) {
    fun fromCube(state: CubeState): Recognition =
        when (val reading = LastLayerView.of(state, Color.YELLOW)) {
            LastLayerReading.FirstTwoLayersUnsolved -> Recognition.NotAtLastLayer
            is LastLayerReading.View -> recognize(reading.view)
        }

    private fun recognize(view: LastLayerView): Recognition {
        if (matcher.isSolvedUpToAuf(view)) return Recognition.LastLayerSolved
        val fits = matcher.candidates(view)
        return when (fits.size) {
            0 -> Recognition.NoFit
            1 -> Recognition.Unique(fits.single())
            else -> Recognition.Several(fits)
        }
    }

    companion object {
        fun of(
            cases: List<Case>,
            algorithms: List<Algorithm>,
        ): RecognizeCase? = (LastLayerMatcher.of(cases, algorithms) as? LastLayerMatcherResult.Built)?.let { RecognizeCase(it.matcher) }
    }
}
