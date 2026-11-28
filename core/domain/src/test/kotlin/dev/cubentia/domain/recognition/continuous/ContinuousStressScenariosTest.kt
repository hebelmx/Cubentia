package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.recognition.ScanReview
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * Pure-JVM port of the 7 end-to-end continuous-scan stress scenarios (`pc_spike/run_spike.py`).
 */
class ContinuousStressScenariosTest {
    private data class ScenarioScore(
        val committed: Int,
        val correct: Int,
        val wrong: Int,
        val maxTransientWrong: Int,
        val lastSnapshot: ContinuousScanSnapshot,
        val sawGlareCue: Boolean,
        val sawPendingOnSymmetricFace: Boolean,
        val mapper: ContinuousFaceletMapper,
    )

    private fun runScenario(cfg: SyntheticCubeStream.ScenarioConfig): ScenarioScore {
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val truth = SyntheticCubeStream.stateToNet(cfg.state)
        val mapper = ContinuousFaceletMapper()

        var maxTransientWrong = 0
        var sawGlareCue = false
        var sawPendingOnSymmetricFace = false
        var lastSnap: ContinuousScanSnapshot? = null

        for (fr in frames) {
            val snap = mapper.processFrame(fr.frameIndex, fr.detections)
            lastSnap = snap
            if (snap.cue is ContinuousScanCue.TiltAwayLight || snap.cue is ContinuousScanCue.TiltAwayLightRemaining) {
                sawGlareCue = true
            }
            if (snap.pendingFragmentFaces == 1 && snap.cue is ContinuousScanCue.TiltAdjacent) {
                sawPendingOnSymmetricFace = true
            }
            val (_, _, wrong) = scoreNet(snap.net, truth)
            if (wrong > maxTransientWrong) {
                maxTransientWrong = wrong
            }
        }

        val finalSnap = requireNotNull(lastSnap)
        val (committed, correct, wrong) = scoreNet(finalSnap.net, truth)
        return ScenarioScore(
            committed = committed,
            correct = correct,
            wrong = wrong,
            maxTransientWrong = maxTransientWrong,
            lastSnapshot = finalSnap,
            sawGlareCue = sawGlareCue,
            sawPendingOnSymmetricFace = sawPendingOnSymmetricFace,
            mapper = mapper,
        )
    }

    private fun scoreNet(
        pred: Map<Face, List<Color?>>,
        truth: Map<Face, List<Color>>,
    ): Triple<Int, Int, Int> {
        var committed = 0
        var correct = 0
        var wrong = 0
        for (f in Face.entries) {
            val pList = pred.getValue(f)
            val tList = truth.getValue(f)
            for (i in 0 until 9) {
                val p = pList[i]
                if (p != null) {
                    committed++
                    if (p == tList[i]) correct++ else wrong++
                }
            }
        }
        return Triple(committed, correct, wrong)
    }

    @Test
    fun `S1 scrambled stickered with regrip reaches 54 of 54 with 0 wrong and 0 transient wrong`() {
        val cfg = SyntheticCubeStream.buildScenarios()[0]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        assertTrue(score.mapper.reappearanceMergeCount >= 1)
        val complete = assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, score.lastSnapshot)
        assertEquals(Orientation.HOME, complete.state.orientation)
        assertEquals(cfg.state.toFacelets(), complete.state.toFacelets())
    }

    @Test
    fun `S2 pastel stickerless with AWB drift reaches 54 of 54 with bounded zero-mean logAwb`() {
        val cfg = SyntheticCubeStream.buildScenarios()[1]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        val awb = score.mapper.masterLogAwb
        assertTrue(awb.all { it in -0.36..0.36 }, "logAwb out of bounds: ${awb.toList()}")
        assertTrue(abs(awb.average()) < 1e-6, "logAwb must be zero-mean: ${awb.toList()}")
        assertTrue(awb.maxOf { abs(it) } > 0.05, "Expected non-trivial AWB adaptation under S2 drift: ${awb.toList()}")
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, score.lastSnapshot)
    }

    @Test
    fun `S3 logo center with overhead glare reaches 54 of 54 and emits glare cue`() {
        val cfg = SyntheticCubeStream.buildScenarios()[2]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        assertTrue(score.sawGlareCue, "Expected glare guidance cue during overhead glare")
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, score.lastSnapshot)
    }

    @Test
    fun `S4 mid-solve F2L symmetric regrip holds pending on solid yellow D and merges cleanly`() {
        val cfg = SyntheticCubeStream.buildScenarios()[3]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        assertTrue(score.sawPendingOnSymmetricFace, "Expected pending hold with TiltAdjacent on symmetric D face")
        assertTrue(score.mapper.reappearanceMergeCount >= 1)
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, score.lastSnapshot)
    }

    @Test
    fun `S5 finger occlusion jitter clutter drops and blur reaches 54 of 54 with 0 wrong`() {
        val cfg = SyntheticCubeStream.buildScenarios()[4]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, score.lastSnapshot)
    }

    @Test
    fun `large finger over one edge row latches no layer twist and the scan completes across 20 seeds`() {
        // Issue #401: a ~90x40 px finger (about one edge row of a ~194 px face) on 10 of every 24 frames.
        val template = SyntheticCubeStream.buildScenarios()[0]
        val falseTwistSeeds = ArrayList<Long>()
        val incompleteSeeds = ArrayList<Long>()
        for (seed in 1L..20L) {
            val cfg =
                template.copy(
                    fingerOcclusion = true,
                    fingerRadiiPx = 90.0 to 40.0,
                    dropProb = 0.0,
                    falseQuadProb = 0.0,
                    motionBlurProb = 0.0,
                    twistAtFrame = null,
                    seed = seed,
                    nFrames = 160,
                )
            val mapper = ContinuousFaceletMapper()
            var last: ContinuousScanSnapshot? = null
            var twisted = false
            for (fr in SyntheticCubeStream.generateSequence(cfg)) {
                last = mapper.processFrame(fr.frameIndex, fr.detections)
                if (last.twistDetected) twisted = true
            }
            if (twisted) falseTwistSeeds.add(seed)
            val complete = last as? ContinuousScanSnapshot.Complete
            if (complete == null || complete.state.toFacelets() != cfg.state.toFacelets()) incompleteSeeds.add(seed)
        }
        assertEquals(emptyList<Long>(), falseTwistSeeds, "False layer twist latched under a large finger")
        assertEquals(emptyList<Long>(), incompleteSeeds, "Scan did not complete correctly under a large finger")
    }

    @Test
    fun `light skin near WHITE and brown skin near ORANGE over an edge row latch no twist across 20 seeds`() {
        // Issue #401 (structural neighbour-edge guard): skin tones within STICKER_COLOUR_MAX_DE (14) of WHITE or ORANGE
        // pass the colour-only check, so the structural guard must reject them across 20 seeds.
        val lightSkin = RgbColor(235.0, 212.0, 198.0)
        val brownSkin = RgbColor(160.0, 92.0, 40.0)
        val whiteRef = ContinuousColorModel.REF_CENTER_LAB.getValue(Color.WHITE)
        val orangeRef = ContinuousColorModel.REF_CENTER_LAB.getValue(Color.ORANGE)
        assertTrue(
            ContinuousColorModel.labDistance(ContinuousColorModel.shadingInvariantLab(lightSkin), whiteRef) < 14.0,
            "Test fixture lightSkin must sit within dE 14 of WHITE",
        )
        assertTrue(
            ContinuousColorModel.labDistance(ContinuousColorModel.shadingInvariantLab(brownSkin), orangeRef) < 14.0,
            "Test fixture brownSkin must sit within dE 14 of ORANGE",
        )

        val template = SyntheticCubeStream.buildScenarios()[0]
        for ((label, skinRgb) in listOf("light-skin" to lightSkin, "brown-skin" to brownSkin)) {
            val falseTwistSeeds = ArrayList<Long>()
            val incompleteSeeds = ArrayList<Long>()
            for (seed in 1L..20L) {
                val cfg =
                    template.copy(
                        fingerOcclusion = true,
                        fingerRadiiPx = 90.0 to 40.0,
                        fingerRgb = skinRgb,
                        dropProb = 0.0,
                        falseQuadProb = 0.0,
                        motionBlurProb = 0.0,
                        twistAtFrame = null,
                        seed = seed,
                        nFrames = 160,
                    )
                val mapper = ContinuousFaceletMapper()
                var last: ContinuousScanSnapshot? = null
                var twisted = false
                for (fr in SyntheticCubeStream.generateSequence(cfg)) {
                    last = mapper.processFrame(fr.frameIndex, fr.detections)
                    if (last.twistDetected) twisted = true
                }
                if (twisted) falseTwistSeeds.add(seed)
                val complete = last as? ContinuousScanSnapshot.Complete
                if (complete == null || complete.state.toFacelets() != cfg.state.toFacelets()) incompleteSeeds.add(seed)
            }
            assertEquals(emptyList<Long>(), falseTwistSeeds, "$label: false layer twist latched")
            assertEquals(emptyList<Long>(), incompleteSeeds, "$label: scan did not complete correctly")
        }
    }

    @Test
    fun `large finger on S3 logo centre and S1 with AWB drift latches no false twist across 20 seeds`() {
        // Issue #401: a logo centre (S3) or AWB drift (S1+awbDrift) must not disable the twist guard and let a 90x40
        // finger latch a false twist.
        val s1 = SyntheticCubeStream.buildScenarios()[0]
        val s3 = SyntheticCubeStream.buildScenarios()[2]
        val probes =
            listOf(
                "S3-logo" to
                    s3.copy(
                        fingerOcclusion = true,
                        fingerRadiiPx = 90.0 to 40.0,
                        dropProb = 0.0,
                        falseQuadProb = 0.0,
                        motionBlurProb = 0.0,
                        twistAtFrame = null,
                        nFrames = 160,
                    ),
                "S1-awbDrift" to
                    s1.copy(
                        awbDrift = true,
                        fingerOcclusion = true,
                        fingerRadiiPx = 90.0 to 40.0,
                        dropProb = 0.0,
                        falseQuadProb = 0.0,
                        motionBlurProb = 0.0,
                        twistAtFrame = null,
                        nFrames = 160,
                    ),
            )
        for ((label, baseCfg) in probes) {
            val falseTwistSeeds = ArrayList<Long>()
            for (seed in 1L..20L) {
                val mapper = ContinuousFaceletMapper()
                var twisted = false
                for (fr in SyntheticCubeStream.generateSequence(baseCfg.copy(seed = seed))) {
                    val snap = mapper.processFrame(fr.frameIndex, fr.detections)
                    if (snap.twistDetected) twisted = true
                }
                if (twisted) falseTwistSeeds.add(seed)
            }
            assertEquals(emptyList<Long>(), falseTwistSeeds, "$label: false twist latched under 90x40 finger")
        }
    }

    @Test
    fun `partly off-palette cube anchored on 3 to 5 centres rejects finger and detects real turn`() {
        // Issue #401: ONE_OFF_REF anchors on 3-5 standard centres before BLUE (magenta) is observed, exercising the
        // partial-anchoring path; a finger (including light skin) must not latch, and a real U turn must still latch.
        val base = SyntheticCubeStream.buildScenarios()[6].copy(palette = SyntheticCubeStream.Palette.ONE_OFF_REF)
        val probe = base.copy(twistAtFrame = null)
        val probeMapper = ContinuousFaceletMapper()
        var partialAnchorFrame: Int? = null
        for (fr in SyntheticCubeStream.generateSequence(probe)) {
            val snap = probeMapper.processFrame(fr.frameIndex, fr.detections)
            if (snap.globalAnchored && snap.mappedFacesCount in 3..5) {
                partialAnchorFrame = fr.frameIndex
                break
            }
        }
        val anchorFrame = requireNotNull(partialAnchorFrame) { "ONE_OFF_REF must anchor on 3-5 centres" }

        // 1. Real U turn while partially anchored (3-5 centres) must latch TwistDetected.
        val twistAt = requireNotNull(base.twistAtFrame) { "S7 template must define twistAtFrame" }
        assertTrue(anchorFrame < twistAt, "ONE_OFF_REF must anchor before twist frame $twistAt (anchored at $anchorFrame)")
        val turnCfg = base.copy(twistAtFrame = twistAt, twistMove = "U")
        val turnMapper = ContinuousFaceletMapper()
        var firstTwist: Int? = null
        for (fr in SyntheticCubeStream.generateSequence(turnCfg)) {
            val snap = turnMapper.processFrame(fr.frameIndex, fr.detections)
            if (fr.frameIndex == twistAt) {
                assertTrue(snap.globalAnchored, "Must be anchored at twist frame $twistAt")
                assertTrue(snap.mappedFacesCount in 3..5, "Must be partially anchored (3-5 faces), got ${snap.mappedFacesCount}")
            }
            if (snap.twistDetected && firstTwist == null) firstTwist = fr.frameIndex
        }
        assertTrue(firstTwist != null && firstTwist >= twistAt, "Real turn while partially anchored must latch (got $firstTwist)")

        // 2. Large light-skin finger on the same partially-anchored palette must latch no false twist.
        val fingerCfg =
            base.copy(
                twistAtFrame = null,
                fingerOcclusion = true,
                fingerRadiiPx = 90.0 to 40.0,
                fingerRgb = RgbColor(235.0, 212.0, 198.0),
                nFrames = 140,
            )
        val fingerMapper = ContinuousFaceletMapper()
        var fingerTwisted = false
        for (fr in SyntheticCubeStream.generateSequence(fingerCfg)) {
            if (fingerMapper.processFrame(fr.frameIndex, fr.detections).twistDetected) fingerTwisted = true
        }
        assertFalse(fingerTwisted, "Light-skin finger on partially-anchored ONE_OFF_REF cube must not latch a twist")
    }

    @Test
    fun `pastel real R and F twists before global anchoring are still detected`() {
        // Issue #401 (Option A): an off-reference (pastel) cube switches the sticker-colour guard off before anchoring,
        // so real layer turns latch exactly as they did before the guard.
        val template = SyntheticCubeStream.buildScenarios()[6]
        val twistAt = requireNotNull(template.twistAtFrame) { "S7 must define a twist frame" }
        val detected = LinkedHashMap<String, MutableList<Long>>()
        for (move in listOf("R", "F")) {
            val seeds = ArrayList<Long>()
            for (seed in 1L..10L) {
                val cfg = template.copy(palette = SyntheticCubeStream.Palette.PASTEL, twistMove = move, seed = seed)
                val mapper = ContinuousFaceletMapper()
                var firstTwist: Int? = null
                for (fr in SyntheticCubeStream.generateSequence(cfg)) {
                    val snap = mapper.processFrame(fr.frameIndex, fr.detections)
                    if (fr.frameIndex == twistAt) {
                        assertFalse(snap.globalAnchored, "Pastel seed $seed ($move) must not be anchored at frame $twistAt")
                    }
                    if (snap.twistDetected && firstTwist == null) firstTwist = fr.frameIndex
                }
                assertTrue(
                    firstTwist == null || firstTwist >= twistAt,
                    "Pastel seed $seed ($move): false twist latched at $firstTwist, before the turn at $twistAt",
                )
                if (firstTwist != null) seeds.add(seed)
            }
            detected[move] = seeds
        }
        assertEquals((1L..10L).toList(), detected.getValue("R"), "Pastel R twist missed before anchoring")
        assertTrue(detected.getValue("F").size >= 7, "Pastel F twist detected on too few seeds: ${detected.getValue("F")}")
    }

    @Test
    fun `pastel real U and R twists after global anchoring are detected`() {
        // Issue #401: after anchoring the guard is on for every cube, so its prototypes must include the anchored
        // (pastel) centres or real turns on an off-reference cube would be missed.
        val template = SyntheticCubeStream.buildScenarios()[1]
        for (move in listOf("U", "R")) {
            for (seed in 1L..5L) {
                val probe = template.copy(seed = seed, nFrames = 160, twistAtFrame = null)
                val probeMapper = ContinuousFaceletMapper()
                var anchorFrame: Int? = null
                for (fr in SyntheticCubeStream.generateSequence(probe)) {
                    val snap = probeMapper.processFrame(fr.frameIndex, fr.detections)
                    if (snap.globalAnchored) {
                        anchorFrame = fr.frameIndex
                        break
                    }
                }
                val a = requireNotNull(anchorFrame) { "S2 seed $seed must reach global anchoring" }
                val twistAt = a + 3
                val cfg = template.copy(seed = seed, nFrames = 160, twistAtFrame = twistAt, twistMove = move)
                val mapper = ContinuousFaceletMapper()
                var firstTwist: Int? = null
                for (fr in SyntheticCubeStream.generateSequence(cfg)) {
                    val snap = mapper.processFrame(fr.frameIndex, fr.detections)
                    if (fr.frameIndex == twistAt) {
                        assertTrue(snap.globalAnchored, "S2 seed $seed ($move) must be anchored at the twist frame $twistAt")
                    }
                    if (snap.twistDetected && firstTwist == null) firstTwist = fr.frameIndex
                }
                assertTrue(
                    firstTwist != null && firstTwist >= twistAt,
                    "S2 seed $seed ($move): twist first latched at $firstTwist, expected >= $twistAt",
                )
            }
        }
    }

    @Test
    fun `S6 start without White on YOB tour canonicalizes to Orientation HOME for ScanReview`() {
        val cfg = SyntheticCubeStream.buildScenarios()[5]
        val score = runScenario(cfg)
        assertEquals(54, score.correct)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        val exported = assertInstanceOf(ContinuousScanExport.Complete::class.java, score.mapper.export())
        assertEquals(Orientation.HOME, exported.state.orientation)
        val review = ScanReview.from(exported.handoff)
        assertEquals(cfg.state.toFacelets(), review.accepted?.toFacelets())
    }

    @Test
    fun `S7 mid-scan U layer twist is detected with 0 wrong committed`() {
        val cfg = SyntheticCubeStream.buildScenarios()[6]
        val score = runScenario(cfg)
        val twistSnap = assertInstanceOf(ContinuousScanSnapshot.TwistDetected::class.java, score.lastSnapshot)
        assertTrue(twistSnap.twistDetected)
        assertEquals(ContinuousScanCue.LayerTwistDetected, twistSnap.cue)
        assertEquals(0, score.wrong)
        assertEquals(0, score.maxTransientWrong)
        val exported = assertInstanceOf(ContinuousScanExport.TwistDetected::class.java, score.mapper.export())
        assertTrue((exported.twistFrame ?: 0) >= 55)
        // Post-twist frames must freeze state (no further mutations to twistFrame or masterLogAwb)
        val awbBefore = score.mapper.masterLogAwb.toList()
        val afterExtra = score.mapper.processFrame(999, emptyList())
        val afterTwist = assertInstanceOf(ContinuousScanSnapshot.TwistDetected::class.java, afterExtra)
        assertEquals(exported.twistFrame, afterTwist.twistFrame)
        assertEquals(awbBefore, score.mapper.masterLogAwb.toList())
    }
}
