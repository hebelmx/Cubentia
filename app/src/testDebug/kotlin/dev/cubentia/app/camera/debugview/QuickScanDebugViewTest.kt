package dev.cubentia.app.camera.debugview

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** GH #409: the debug views' process toggle is off by default and set at run time (GH #498: debug source set only). */
class QuickScanDebugViewTest {
    @AfterEach fun off() = QuickScanDebugView.set(false)

    @Test
    fun `off by default, set and toggled at run time`() {
        assertFalse(QuickScanDebugView.enabled)
        QuickScanDebugView.set(true)
        assertTrue(QuickScanDebugView.enabled)
        assertEquals(false, QuickScanDebugView.toggle())
        assertFalse(QuickScanDebugView.enabled)
        assertEquals(true, QuickScanDebugView.toggle())
        assertTrue(QuickScanDebugView.enabled)
    }
}
