package dev.cubentia.app.camera

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** GH #477: the pure cube-metering policy, one test or more per row of the spec's I/O matrix, and its region and point. */
class CubeMeteringTest {
    private val policy = CubeMetering(enabled = true)

    /** A square region of side [side] centred on ([x], [y]). */
    private fun cube(
        x: Double = 500.0,
        y: Double = 400.0,
        side: Double = 200.0,
    ) = CubeRegion(x - side / 2, y - side / 2, x + side / 2, y + side / 2)

    private fun read(
        atMs: Long,
        region: CubeRegion? = cube(),
    ) = policy.onFrame(CubeFrame.Read(region), atMs)

    private fun empty(atMs: Long) = read(atMs, null)

    private fun meter(command: CubeCommand?) = command as CubeCommand.Meter

    private fun cancel(command: CubeCommand?) = command as CubeCommand.Cancel

    /** The cube appears at [atMs] and its metering completes at once. */
    private fun metered(atMs: Long = 0L): CubeCommand.Meter =
        meter(read(atMs)).also { assertTrue(policy.onResult(it.id, true, atMs + 100)) }

    @Test
    fun `cube appears - meters once on it with colour held`() {
        assertTrue(policy.holdColor, "armed before the cube appears, so its first frame is held too")
        val command = meter(read(0))
        assertEquals(cube(), command.region)
        assertTrue(policy.holdColor)
        assertNull(read(33))
        assertNull(read(66))
    }

    @Test
    fun `colour hold ends when the first metering completes`() {
        val command = meter(read(0))
        assertTrue(policy.onResult(command.id, true, 200))
        assertFalse(policy.holdColor)
    }

    @Test
    fun `colour hold ends when the first metering fails`() {
        val command = meter(read(0))
        assertTrue(policy.onResult(command.id, false, 200))
        assertFalse(policy.holdColor)
    }

    @Test
    fun `colour hold ends after one second without a result, on any frame`() {
        for (frame in listOf(CubeFrame.Read(cube()), CubeFrame.Read(null), CubeFrame.Unread)) {
            val fresh = CubeMetering(enabled = true)
            fresh.onFrame(CubeFrame.Read(cube()), 0)
            fresh.onFrame(frame, 999)
            assertTrue(fresh.holdColor, "$frame")
            fresh.onFrame(frame, 1_000)
            assertFalse(fresh.holdColor, "$frame")
        }
    }

    @Test
    fun `cube steady - nothing within the limits under ten seconds`() {
        metered()
        // Exactly 0.5 L of movement, and exactly a ratio of 1.5 up and down, are still steady.
        // Each is read on three consecutive frames, as many as a change over a limit needs to re-meter.
        val limits = listOf(cube(x = 600.0), cube(side = 300.0), cube(side = 200.0 / 1.5 + 0.001))
        limits.forEachIndexed { i, region ->
            val atMs = 3_000L + i * 1_000L
            assertNull(read(atMs, region), "$region")
            assertNull(read(atMs + 33, region), "$region")
            assertNull(read(atMs + 66, region), "$region")
        }
        assertNull(read(9_999))
        assertFalse(policy.holdColor)
    }

    @Test
    fun `cube moved or resized - meters the new region with no hold`() {
        val changes = listOf(cube(x = 601.0), cube(x = 572.0, y = 472.0), cube(side = 301.0), cube(side = 132.0))
        for (changed in changes) {
            val fresh = CubeMetering(enabled = true)
            val first = meter(fresh.onFrame(CubeFrame.Read(cube()), 0))
            fresh.onResult(first.id, true, 100)
            assertNull(fresh.onFrame(CubeFrame.Read(changed), 3_000))
            assertNull(fresh.onFrame(CubeFrame.Read(changed), 3_033))
            val again = meter(fresh.onFrame(CubeFrame.Read(changed), 3_066))
            assertEquals(changed, again.region)
            assertFalse(fresh.holdColor, "$changed")
        }
    }

    @Test
    fun `a single oversized fit does not re-meter and a steady read resets the run`() {
        metered()
        val outlier = cube(side = 330.0)
        assertNull(read(3_000, outlier))
        assertNull(read(3_033))
        assertNull(read(3_066, outlier))
        assertNull(read(3_099, outlier))
        assertNull(read(3_132))
    }

    @Test
    fun `a read without a face resets the change run and unread frames leave it alone`() {
        metered()
        val moved = cube(x = 900.0)
        assertNull(read(3_000, moved))
        assertNull(read(3_033, moved))
        assertNull(empty(3_066))
        assertNull(read(3_099, moved))
        assertNull(policy.onFrame(CubeFrame.Unread, 3_132))
        assertNull(read(3_165, moved))
        assertNull(policy.onFrame(CubeFrame.Unread, 3_198))
        val latest = cube(x = 910.0)
        assertEquals(latest, meter(read(3_231, latest)).region)
    }

    @Test
    fun `the limits are measured from the metered region, not the previous frame`() {
        metered()
        assertNull(read(3_000, cube(x = 560.0)))
        val moved = cube(x = 620.0)
        assertNull(read(3_100, moved))
        assertNull(read(3_200, moved))
        assertEquals(moved, meter(read(3_300, moved)).region)
    }

    @Test
    fun `moved too soon - waits for three seconds since the last metering`() {
        metered()
        val moved = cube(x = 900.0)
        assertNull(read(200, moved))
        assertNull(read(2_999, moved))
        val second = meter(read(3_000, moved))
        policy.onResult(second.id, true, 3_100)
        // The interval counts from the latest metering.
        assertNull(read(5_900, cube()))
        assertNull(read(5_950, cube()))
        assertNull(read(5_999, cube()))
        meter(read(6_000, cube()))
    }

    @Test
    fun `refresh - a present cube is metered again ten seconds after the last metering`() {
        metered()
        assertNull(read(9_999))
        val refresh = meter(read(10_000))
        assertFalse(policy.holdColor)
        policy.onResult(refresh.id, true, 10_100)
        assertNull(read(19_999))
        meter(read(20_000))
    }

    @Test
    fun `refresh waits for a frame with the cube`() {
        metered()
        assertNull(empty(10_000))
        meter(read(10_100))
    }

    @Test
    fun `brief loss - under two seconds keeps the metering`() {
        metered()
        assertNull(empty(1_000))
        assertNull(empty(2_999))
        assertNull(read(3_000))
        // A new loss starts its own two seconds.
        assertNull(empty(4_000))
        assertNull(empty(5_999))
        assertNull(read(6_000))
        assertFalse(policy.holdColor)
    }

    @Test
    fun `cube gone - cancels after two seconds and arms the hold for its return`() {
        val first = metered()
        assertNull(empty(1_000))
        val command = cancel(empty(3_000))
        assertEquals(first.region, command.region)
        assertTrue(policy.holdColor)
        assertTrue(policy.onResult(command.id, true, 3_100))
        assertFalse(policy.cancelPending)
        assertNull(empty(6_000))
        assertNull(empty(9_000))
        // Back: metered at once, as a first appearance.
        meter(read(9_100))
        assertTrue(policy.holdColor)
    }

    @Test
    fun `a cube never seen is never cancelled`() {
        assertNull(empty(0))
        assertNull(empty(10_000))
        assertNull(policy.onFrame(CubeFrame.Held, 11_000))
        assertFalse(policy.cancelPending)
    }

    @Test
    fun `released while metering - cancels at once and clears the state`() {
        val first = meter(read(0))
        val command = cancel(policy.onFrame(CubeFrame.Held, 10))
        assertEquals(first.region, command.region)
        assertTrue(policy.holdColor)
        // Further held frames ask nothing while the cancel runs, nor after it succeeded.
        assertNull(policy.onFrame(CubeFrame.Held, 2_000))
        assertTrue(policy.onResult(command.id, true, 2_100))
        assertNull(policy.onFrame(CubeFrame.Held, 4_000))
        // State cleared: the next cube is a first appearance, metered at once.
        meter(read(4_001))
        assertTrue(policy.holdColor)
    }

    @Test
    fun `released after a refused first metering - nothing to cancel, and no retry delay is kept`() {
        val first = meter(read(0))
        policy.onResult(first.id, false, 100)
        assertNull(policy.onFrame(CubeFrame.Held, 200))
        meter(read(300))
        assertTrue(policy.holdColor)
    }

    @Test
    fun `unread frames - neither lose the cube nor meter`() {
        assertNull(policy.onFrame(CubeFrame.Unread, 0))
        metered(100)
        assertNull(policy.onFrame(CubeFrame.Unread, 20_000))
        // The unread stretch started no loss: the first empty read starts the two seconds.
        assertNull(empty(20_100))
        assertNull(policy.onFrame(CubeFrame.Unread, 30_000))
        cancel(empty(30_100))
    }

    @Test
    fun `partly off frame - the region is clamped to the frame`() {
        val region = CubeRegion.of(listOf(-50.0 to 100.0, 200.0 to 1_000.0, 120.0 to -3.0), 0, 0, 1280, 960)
        assertEquals(CubeRegion(0.0, 0.0, 200.0, 960.0), region)
        val offRight = CubeRegion.of(listOf(1_200.0 to 800.0, 1_500.0 to 900.0), 0, 0, 1280, 960)
        assertEquals(CubeRegion(1_200.0, 800.0, 1_280.0, 900.0), offRight)
    }

    @Test
    fun `an empty region means no cube`() {
        assertNull(CubeRegion.of(emptyList(), 0, 0, 1280, 960))
        assertNull(CubeRegion.of(listOf(1_300.0 to 100.0, 1_400.0 to 200.0), 0, 0, 1280, 960))
        assertNull(CubeRegion.of(listOf(10.0 to -90.0, 300.0 to -1.0), 0, 0, 1280, 960))
        assertNull(CubeRegion.of(listOf(10.0 to 10.0, 10.0 to 200.0), 0, 0, 1280, 960))
        assertNull(CubeRegion.of(listOf(Double.NaN to 10.0, 10.0 to Double.POSITIVE_INFINITY), 0, 0, 1280, 960))
    }

    @Test
    fun `non-finite points are left out of the box`() {
        val region = CubeRegion.of(listOf(10.0 to 20.0, Double.NaN to 500.0, 30.0 to 60.0), 0, 0, 1280, 960)
        assertEquals(CubeRegion(10.0, 20.0, 30.0, 60.0), region)
    }

    @Test
    fun `the metering point is the region centre, 0_8 of its longer side over the frame's longer side`() {
        val point = cubeMeteringPoint(CubeRegion(100.0, 200.0, 420.0, 400.0), 1280, 960)
        assertEquals(MeteringRegion(260.0, 300.0, 0.8 * 320.0 / 1280.0), point)
        // A tall frame and a tall region: still the longer sides.
        val tall = cubeMeteringPoint(CubeRegion(0.0, 0.0, 100.0, 300.0), 960, 1280)
        assertEquals(0.8 * 300.0 / 1280.0, tall.size, 1e-12)
    }

    @Test
    fun `start fails - not metering, no hold, retried after three seconds`() {
        val first = meter(read(0))
        policy.onResult(first.id, false, 100)
        assertFalse(policy.holdColor)
        assertNull(read(200))
        assertNull(read(3_099))
        val retry = meter(read(3_100))
        assertFalse(policy.holdColor, "only the first metering since the cube appeared holds colour")
        policy.onResult(retry.id, true, 3_200)
        assertNull(read(3_300))
    }

    @Test
    fun `start fails on a refresh - the earlier metering is still cancelled when the cube goes`() {
        metered()
        val refresh = meter(read(10_000))
        policy.onResult(refresh.id, false, 10_100)
        assertNull(empty(10_200))
        cancel(empty(12_200))
    }

    @Test
    fun `cancel fails - tried again on a later frame, one second apart`() {
        metered()
        val first = cancel(policy.onFrame(CubeFrame.Held, 1_000))
        assertTrue(policy.onResult(first.id, false, 1_050))
        assertTrue(policy.cancelPending)
        assertNull(policy.onFrame(CubeFrame.Held, 1_999))
        val second = cancel(policy.onFrame(CubeFrame.Unread, 2_000))
        policy.onResult(second.id, false, 2_050)
        val third = cancel(empty(3_000))
        policy.onResult(third.id, true, 3_050)
        assertFalse(policy.cancelPending)
        assertNull(policy.onFrame(CubeFrame.Held, 10_000))
    }

    @Test
    fun `a cancel without a result blocks metering for only one second and the colour hold expires`() {
        metered()
        val command = cancel(policy.onFrame(CubeFrame.Held, 1_000))
        assertNull(read(1_001))
        assertNull(read(1_999))
        meter(read(2_000))
        assertFalse(policy.cancelPending)
        assertFalse(policy.onResult(command.id, true, 2_001))
        assertTrue(policy.holdColor)
        assertNull(read(2_999))
        assertTrue(policy.holdColor)
        assertNull(read(3_000))
        assertFalse(policy.holdColor)
    }

    @Test
    fun `a new metering replaces a cancel still owed`() {
        metered()
        val failed = cancel(policy.onFrame(CubeFrame.Held, 1_000))
        policy.onResult(failed.id, false, 1_050)
        meter(read(1_100))
        assertFalse(policy.cancelPending)
        // Released again within the second: cancelled at once all the same.
        cancel(policy.onFrame(CubeFrame.Held, 1_200))
    }

    @Test
    fun `superseded - an older metering's result is ignored`() {
        val first = meter(read(0))
        val moved = cube(x = 900.0)
        assertNull(read(2_900, moved))
        assertNull(read(2_950, moved))
        val second = meter(read(3_000, moved))
        assertFalse(policy.onResult(first.id, false, 3_100))
        // Still metering the newer region: no retry, no second metering.
        assertNull(read(4_000, cube(x = 900.0)))
        assertTrue(policy.onResult(second.id, true, 4_100))
    }

    @Test
    fun `superseded - a released metering's late failure starts no retry delay`() {
        val first = meter(read(0))
        val cancelled = cancel(policy.onFrame(CubeFrame.Held, 10))
        assertFalse(policy.onResult(first.id, false, 20))
        policy.onResult(cancelled.id, true, 30)
        meter(read(40))
    }

    @Test
    fun `superseded - after a rebind every older result is ignored and nothing is owed`() {
        val first = meter(read(0))
        val cancelled = cancel(policy.onFrame(CubeFrame.Held, 10))
        policy.rebound()
        assertFalse(policy.onResult(first.id, true, 20))
        assertFalse(policy.onResult(cancelled.id, false, 30))
        assertFalse(policy.cancelPending)
        assertTrue(policy.holdColor)
        val next = meter(read(40))
        assertTrue(next.id > cancelled.id)
    }

    @Test
    fun `switched off - no command and no hold`() {
        val off = CubeMetering(enabled = false)
        assertFalse(off.holdColor)
        for (frame in listOf(CubeFrame.Read(cube()), CubeFrame.Read(null), CubeFrame.Unread, CubeFrame.Held)) {
            assertNull(off.onFrame(frame, 0))
            assertNull(off.onFrame(frame, 20_000))
            assertFalse(off.holdColor)
        }
    }
}
