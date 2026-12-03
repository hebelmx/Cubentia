package dev.cubentia.app.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class TuningStillsPolicyTest {
    @Test
    fun allStillsPresentRunEverywhere() {
        for (emulator in BOTH) {
            for (optOut in BOTH) assertEquals(TuningStillsPolicy.RUN, TuningStillsPolicy.decide(0, 3, emulator, optOut))
        }
    }

    @Test
    fun allStillsAbsentFailOnAPhysicalDeviceWithoutTheOptOut() {
        assertEquals(TuningStillsPolicy.FAIL, TuningStillsPolicy.decide(3, 3, isEmulator = false, allowMissing = false))
    }

    @Test
    fun allStillsAbsentSkipOnAnEmulatorOrWithTheOptOut() {
        assertEquals(TuningStillsPolicy.SKIP, TuningStillsPolicy.decide(3, 3, isEmulator = true, allowMissing = false))
        assertEquals(TuningStillsPolicy.SKIP, TuningStillsPolicy.decide(3, 3, isEmulator = false, allowMissing = true))
    }

    @Test
    fun aPartlyPushedSetFailsEverywhere() {
        for (missing in 1..2) {
            for (emulator in BOTH) {
                for (optOut in BOTH) {
                    assertEquals(TuningStillsPolicy.FAIL, TuningStillsPolicy.decide(missing, 3, emulator, optOut))
                }
            }
        }
    }

    private companion object {
        val BOTH = listOf(false, true)
    }
}
