package dev.cubentia.app.camera

import dev.cubentia.domain.text.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** GH #499: the pacing of the cue announcements. */
class CueAnnouncerTest {
    private val a = Text("a")
    private val b = Text("b")

    private fun CueAnnouncer.see(
        cue: Text,
        nowMs: Long,
        count: Int = 0,
        final: Boolean = false,
    ) = at(nowMs).observe(cue, count, final, nowMs)

    /** A announced at 1000. */
    private fun announcedA() = CueAnnouncer().see(a, 0).at(1000)

    @Test fun nothingIsOwedBeforeTheFirstObservation() {
        assertNull(CueAnnouncer().dueMs)
        assertNull(CueAnnouncer().at(10_000).announced)
    }

    @Test fun aStableCueIsAnnouncedAfterTheStableTime() {
        val seen = CueAnnouncer().see(a, 0).see(a, 600)
        assertEquals(1000L, seen.dueMs)
        assertNull(seen.at(999).announced)
        assertEquals(a, seen.at(1000).announced)
        assertNull(seen.at(1000).dueMs)
    }

    @Test fun aFlappingCueIsNotAnnounced() {
        var state = announcedA()
        for (i in 0 until 20) {
            val now = 1500L + i * 900
            state = state.see(if (i % 2 == 0) b else a, now)
            assertEquals(1000L, state.announcedMs)
            assertEquals(a, state.at(now + 899).announced)
            assertEquals(1000L, state.at(now + 899).announcedMs)
        }
        var fresh = CueAnnouncer()
        for (i in 0 until 20) {
            fresh = fresh.see(if (i % 2 == 0) a else b, i * 900L)
            assertNull(fresh.announced)
        }
    }

    @Test fun twoCueAnnouncementsAreAnIntervalApart() {
        val seen = announcedA().see(b, 1500)
        assertEquals(5000L, seen.dueMs)
        assertEquals(a, seen.at(4999).announced)
        assertEquals(b, seen.at(5000).announced)
    }

    @Test fun noCueIsAnnouncedRightAfterACountIncrease() {
        val seen = announcedA().see(b, 10_000, count = 1)
        assertEquals(13_000L, seen.dueMs)
        assertEquals(a, seen.at(12_999).announced)
        assertEquals(b, seen.at(13_000).announced)
        // The cue current when the quiet ends, once it is stable.
        val c = Text("c")
        val later = seen.see(c, 12_500, count = 1)
        assertEquals(13_500L, later.dueMs)
        assertEquals(c, later.at(13_500).announced)
    }

    @Test fun aFallingCountDoesNotQuietTheCue() {
        val seen = CueAnnouncer().see(a, 0, count = 3).at(1000).see(b, 10_000, count = 2)
        assertEquals(11_000L, seen.dueMs)
    }

    @Test fun theSameCueReturningIsNotAnnouncedAgain() {
        val back = announcedA().see(b, 6000).see(a, 6500)
        assertNull(back.dueMs)
        assertEquals(1000L, back.at(60_000).announcedMs)
    }

    @Test fun theFinalCueWaitsForNeitherStabilityNorTheInterval() {
        val seen = announcedA().see(b, 1500, final = true)
        assertEquals(1500L, seen.dueMs)
        assertEquals(b, seen.at(1500).announced)
    }

    @Test fun theFinalCueStillWaitsOutACountIncrease() {
        val seen = announcedA().see(b, 1500, count = 6, final = true)
        assertEquals(4500L, seen.dueMs)
        assertEquals(a, seen.at(4499).announced)
        assertEquals(b, seen.at(4500).announced)
    }
}
