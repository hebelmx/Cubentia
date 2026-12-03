package dev.cubentia.app

import android.os.Looper
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.robolectric.Shadows.shadowOf

/**
 * The one wait of the scan route tests: until [condition] holds. `ScanRouteWaitGuardTest` keeps them on it.
 *
 * What these tests wait for (the camera start, a phase, a result) often follows a state write made on the main looper
 * after background hops (calibration load, controller build). Under Robolectric that write is often never shown to
 * Compose: `waitUntil` only steps the test clock, so it neither runs the paused main looper nor applies pending snapshot
 * writes, and the wait hung for its full 10 s whenever the hops ended after the content had settled (GH #400, GH #497).
 * So every poll calls `waitForIdle`, which does both: it drains the main looper and applies pending snapshot writes. The
 * explicit looper pump before it is only a safeguard.
 */
internal fun ComposeTestRule.awaitSynced(condition: () -> Boolean) {
    waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        waitForIdle()
        condition()
    }
}
