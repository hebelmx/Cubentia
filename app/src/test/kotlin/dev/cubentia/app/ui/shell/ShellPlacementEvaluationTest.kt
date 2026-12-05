package dev.cubentia.app.ui.shell

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.ui.OffMainHolder
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.app.ui.placement.PlacementPhase
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.lastlayer.LastLayerMatcherResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** GH #559: the shell builds the Placement matcher only once a cube waits, and never on the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ShellPlacementEvaluationTest {
    @get:Rule val rule = createComposeRule()

    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle

    @Test
    fun theMatcherIsBuiltOffTheMainThreadAndOnlyForAWaitingCube() {
        val flow = PlacementFlowViewModel()
        val builds = CopyOnWriteArrayList<Thread>()
        val matcher =
            OffMainHolder {
                builds += Thread.currentThread()
                (LastLayerMatcher.of(bundle.cases, bundle.algorithms) as? LastLayerMatcherResult.Built)?.matcher
            }
        var main: Thread? = null
        rule.setContent {
            main = Thread.currentThread()
            PlacementScanEvaluation(CatalogState.Ready(bundle), flow, rememberShellPlacementState(flow), matcher)
        }
        rule.waitForIdle()
        assertEquals(0, builds.size)

        rule.runOnIdle { flow.editorAccepted(CubeState.SOLVED) }
        rule.waitUntil(5_000) { flow.phase.value != PlacementPhase.Idle }
        assertNotSame(main, builds.single())
    }
}
