package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.RgbColor
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.CELLS
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.CENTER
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.FACES
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.RING
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.RING_SIZE
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.ROT
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.TURNS
import java.util.TreeSet
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * One side of the cube as the scan has read it: nine colors in row-major order, in the rotation the side was first
 * seen in. It says nothing about where the side sits on the cube.
 */
data class FreeFaceSide(
    val colors: List<Color>,
)

/** What one [FreeFaceAssembler.decode] found. */
sealed interface FreeFaceDecode {
    /**
     * The sides this decode found: the groups of reads with enough reads, at most six (the largest), in the order
     * their first read arrived. They are for showing progress only and are built again on every decode from the reads
     * still in the window, so between two decodes the count can go down, and a side's colors and its place in the list
     * can change. Until six sides are seen their colors come from a first palette and can be off, and one face can
     * appear as two sides; from then on they are the named colors the search uses.
     */
    val sides: List<FreeFaceSide>

    /** Fewer than six faces have been read often enough. */
    data class NotEnoughFaces(
        override val sides: List<FreeFaceSide> = emptyList(),
    ) : FreeFaceDecode

    /** Six faces were read. [support] is the number of reads behind each face (URFDLB), [fixedFaces] how many faces two-face frames oriented. */
    sealed interface SixFaces : FreeFaceDecode {
        val fixedFaces: Int
        val support: List<Int>

        /** How much closer the weakest outer sticker is to its color than to the next one; negative when one is nearer another color. */
        val colorMargin: Double
    }

    /** No way of turning the six faces gives a legal cube with the stickers as read. */
    data class NoLegalCube(
        override val fixedFaces: Int,
        override val support: List<Int>,
        override val colorMargin: Double,
        override val sides: List<FreeFaceSide>,
    ) : SixFaces

    /**
     * The stickers as read form [alternatives] legal cubes; [net] is the first of them in text order: 54 characters
     * `W R G Y O B` in URFDLB row-major order, centers home. [uniqueByVotes]: it is the only one ([alternatives] is 1)
     * only because of the two-face votes; without them more than one legal cube fits the stickers.
     */
    data class Legal(
        val net: String,
        val alternatives: Int,
        val uniqueByVotes: Boolean,
        override val fixedFaces: Int,
        override val support: List<Int>,
        override val colorMargin: Double,
        override val sides: List<FreeFaceSide>,
    ) : SixFaces {
        val facelets: Facelets
            get() = Facelets(net.map { Color.home(Face.entries[FreeFaceTables.COLOR_CHARS.indexOf(it)]) })
    }
}

/**
 * The free-order face scan back end: a Kotlin port of `FreeFaceAssembler` in
 * `tools/quick-scan-freeface-spike/freeface.py`, kept equal to it decode by decode (`FreeFaceParityTest`).
 *
 * It keeps no tracking between frames. Every face read (a quad and its 9 colors) is used on its own:
 * 1. a first palette of six colors is fitted to the reads, only to label stickers consistently;
 * 2. reads are grouped per face: the same center label and 7 of 8 outer stickers, in any rotation; the six largest
 *    groups are the six faces;
 * 3. the median color of each of the 54 stickers is split into six sets of nine, one around each center, and the sets
 *    are named by color order, not fixed values: the least colorful is white, the rest by hue are red, orange, yellow,
 *    green, blue; steps 2 and 3 then run again with the named colors;
 * 4. frames that show two faces sharing an edge vote on which side of each face touches the other; only reads whose
 *    rotation is certain vote, and only when both reads of the frame are clearly colored (a read between two colors
 *    may belong to another face);
 * 5. the remaining face rotations are searched for legal cubes with the stickers exactly as read. No sticker is ever
 *    corrected.
 *
 * Not thread-safe. [decode] works on the last [window] reads and costs the same whatever was decoded before.
 */
class FreeFaceAssembler(
    private val minSupport: Int = 3,
    private val cap: Int = 80,
    private val window: Int = 600,
    private val minVotes: Int = 3,
) {
    private class Read(
        val lab: Array<DoubleArray>,
        val frame: Int,
        val quad: DoubleArray,
        val strong: Boolean,
    )

    /** A group of reads of one face: [cons] its outer stickers' labels, [center] its center label, members in arrival order. */
    private class Cluster(
        var cons: IntArray,
        var center: Int,
    ) {
        val reads = ArrayList<Int>()
        val turns = ArrayList<Int>()

        val size: Int get() = reads.size
    }

    /**
     * [member]: read index to `cluster * 4 + turns`, in the order reads joined; [order]: the face clusters (those with
     * [minSupport] reads, at most six), largest first; [sure]: the reads whose rotation is certain in this grouping.
     */
    private class Grouping(
        val ring: Array<IntArray>,
        val clusters: List<Cluster>,
        val member: LinkedHashMap<Int, Int>,
        val order: List<Int>,
        val sure: HashMap<Int, Boolean>,
    )

    /** [prototypes] and [labels] are indexed by color and by named face; [faceOf] names the clusters of a [Grouping]. */
    private class Naming(
        val prototypes: Array<DoubleArray>,
        val labels: Array<IntArray>,
        val support: List<Int>,
        val faceOf: Map<Int, Int>,
        val margin: Double,
    )

    private class Rotation(
        val turns: Int,
        val matches: Int,
        val sure: Boolean,
    )

    private val reads = ArrayDeque<Read>()

    /**
     * Adds one face read of frame [frameIndex]. [colorOk] false marks a weak read (oblique, glare, blur): it never
     * votes on colors, only on how faces touch.
     */
    fun add(
        frameIndex: Int,
        quad: Quad2D,
        cellRgbs: List<RgbColor>,
        colorOk: Boolean,
    ) {
        require(cellRgbs.size == CELLS) { "a face read needs $CELLS colors, got ${cellRgbs.size}" }
        val lab = Array(CELLS) { FreeFaceMath.rgbToLab(cellRgbs[it].r, cellRgbs[it].g, cellRgbs[it].b) }
        val corners = DoubleArray(Quad2D.CORNERS * 2) { if (it % 2 == 0) quad.corners[it / 2].x else quad.corners[it / 2].y }
        addLab(frameIndex, corners, lab, colorOk)
    }

    /**
     * [add] for a read whose colors are already CIELAB: [quad] is `x0, y0 .. x3, y3` and [lab] nine `L, a, b` triples.
     * For the simulated scans of `tools/quick-scan-freeface-spike/export_sim.py`, which are written in Lab.
     */
    internal fun addLab(
        frameIndex: Int,
        quad: DoubleArray,
        lab: Array<DoubleArray>,
        colorOk: Boolean,
    ) {
        reads.addLast(Read(lab, frameIndex, quad, colorOk))
        if (reads.size > window) reads.removeFirst()
    }

    /** Forgets every read. */
    fun reset() {
        reads.clear()
    }

    fun decode(): FreeFaceDecode {
        val obs: List<Read> = reads
        val strong = obs.count { it.strong }
        if (strong == 0) return FreeFaceDecode.NotEnoughFaces()
        val first = group(obs, palette(obs))
        if (strong < FACES * minSupport || first.order.size < FACES) return FreeFaceDecode.NotEnoughFaces(sidesAsLabelled(first))
        // Group again with the six named colors: the first palette can merge two colors (red with orange).
        val second = group(obs, name(obs, first).prototypes)
        // The certain reads are those of the grouping that is kept.
        val grouping = if (second.order.size == FACES) second else first
        addWeakReads(obs, grouping, grouping.sure)
        val naming = name(obs, grouping)
        val allowed = touchVotes(obs, grouping, naming, grouping.sure)
        return search(naming, allowed, sidesAsNamed(grouping, naming))
    }

    /** The face clusters of [grouping] with the labels of the palette that grouped them, first seen first. */
    private fun sidesAsLabelled(grouping: Grouping): List<FreeFaceSide> =
        grouping.order.sorted().map { index ->
            val cluster = grouping.clusters[index]
            val labels = IntArray(CELLS) { cluster.center }
            for (q in 0 until RING_SIZE) labels[RING[q]] = cluster.cons[q]
            side(labels)
        }

    /** The six faces of [grouping] with their named colors, first seen first. */
    private fun sidesAsNamed(
        grouping: Grouping,
        naming: Naming,
    ): List<FreeFaceSide> = grouping.order.sorted().map { side(naming.labels[naming.faceOf.getValue(it)]) }

    private fun side(labels: IntArray): FreeFaceSide = FreeFaceSide(labels.map { Color.home(Face.entries[it]) })

    /** Six colors fitted to the strong reads by k-medians from typical phone readings. */
    private fun palette(obs: List<Read>): Array<DoubleArray> {
        val cells = obs.filter { it.strong }.flatMap { it.lab.asList() }
        var palette = NOMINAL
        val label = IntArray(cells.size)
        val scratch = DoubleArray(cells.size)
        repeat(PALETTE_ROUNDS) {
            for (i in cells.indices) label[i] = FreeFaceMath.nearest(cells[i], palette)
            val current = palette
            palette =
                Array(FACES) { j ->
                    val count = label.count { it == j }
                    if (count < PALETTE_MIN_CELLS) {
                        current[j]
                    } else {
                        DoubleArray(LAB) { channel ->
                            var n = 0
                            for (i in cells.indices) if (label[i] == j) scratch[n++] = cells[i][channel]
                            FreeFaceMath.median(scratch, n)
                        }
                    }
                }
        }
        return palette
    }

    /** Labels every cell with [palette] and groups the strong reads per face. */
    private fun group(
        obs: List<Read>,
        palette: Array<DoubleArray>,
    ): Grouping {
        val label = Array(obs.size) { i -> IntArray(CELLS) { FreeFaceMath.nearest(obs[i].lab[it], palette) } }
        val ring = Array(obs.size) { i -> IntArray(RING_SIZE) { label[i][RING[it]] } }
        val clusters = ArrayList<Cluster>()
        val member = LinkedHashMap<Int, Int>()
        for (i in obs.indices) {
            if (!obs[i].strong) continue
            var bestTotal = -1
            var bestMatches = -1
            var bestCluster = -1
            var bestTurns = 0
            for ((index, cluster) in clusters.withIndex()) {
                val centerMatch = if (label[i][CENTER] == cluster.center) 1 else 0
                for (k in 0 until TURNS) {
                    val matches = matches(ring[i], k, cluster.cons)
                    if (matches + centerMatch > bestTotal || (matches + centerMatch == bestTotal && matches > bestMatches)) {
                        bestTotal = matches + centerMatch
                        bestMatches = matches
                        bestCluster = index
                        bestTurns = k
                    }
                }
            }
            // The same face: the center and 7 of 8 outer stickers. The center must match: on half-turn patterns
            // opposite faces have the same outer stickers.
            if (bestCluster >= 0 && bestTotal - bestMatches == 1 && bestMatches >= JOIN_MATCHES) {
                val cluster = clusters[bestCluster]
                cluster.reads += i
                cluster.turns += bestTurns
                member[i] = bestCluster * TURNS + bestTurns
                if (cluster.size <= REFIT_ALWAYS || cluster.size % REFIT_EVERY == 0) refit(cluster, ring, label)
            } else if (bestCluster < 0 || bestMatches <= NEW_FACE_MATCHES || bestTotal == bestMatches) {
                // Another face: 3 or more outer stickers differ, or the center does.
                clusters +=
                    Cluster(ring[i].copyOf(), label[i][CENTER]).also {
                        it.reads += i
                        it.turns += 0
                    }
                member[i] = (clusters.size - 1) * TURNS
            }
        }
        val order =
            clusters.indices
                .sortedByDescending { clusters[it].size }
                .filter { clusters[it].size >= minSupport }
                .take(FACES)
        val sure = HashMap<Int, Boolean>()
        for ((i, at) in member) sure[i] = rotation(ring[i], clusters[at / TURNS].cons).sure
        return Grouping(ring, clusters, member, order, sure)
    }

    /** The most frequent label per outer sticker and for the center over the cluster's last [cap] reads. */
    private fun refit(
        cluster: Cluster,
        ring: Array<IntArray>,
        label: Array<IntArray>,
    ) {
        val from = max(0, cluster.size - cap)
        val counts = IntArray(FACES)
        cluster.cons =
            IntArray(RING_SIZE) { q ->
                counts.fill(0)
                for (m in from until cluster.size) counts[ring[cluster.reads[m]][(q - 2 * cluster.turns[m]) and RING_MASK]]++
                firstMax(counts)
            }
        counts.fill(0)
        for (m in from until cluster.size) counts[label[cluster.reads[m]][CENTER]]++
        cluster.center = firstMax(counts)
    }

    /**
     * Six sets of nine stickers, one around each center, named by color order. The sticker colors are the medians over
     * each face's last [cap] reads.
     */
    private fun name(
        obs: List<Read>,
        grouping: Grouping,
    ): Naming {
        val clusters = grouping.order.map { grouping.clusters[it] }
        val scratch = DoubleArray(max(cap, CELLS))
        val median =
            Array(FACES) { j ->
                val cluster = clusters[j]
                val from = max(0, cluster.size - cap)
                Array(CELLS) { p ->
                    DoubleArray(LAB) { channel ->
                        for (m in from until cluster.size) {
                            scratch[m - from] = obs[cluster.reads[m]].lab[ROT[cluster.turns[m]][p]][channel]
                        }
                        FreeFaceMath.median(scratch, cluster.size - from)
                    }
                }
            }
        val others = Array(FACES * OUTER) { median[it / OUTER][outerCell(it % OUTER)] }
        var prototypes = Array(FACES) { median[it][CENTER] }
        var set = IntArray(others.size)
        repeat(NAMING_ROUNDS) {
            val current = prototypes
            val columns =
                FreeFaceMath.assign(
                    Array(others.size) { r ->
                        DoubleArray(others.size) { c ->
                            FreeFaceMath.distance(
                                others[r],
                                current[
                                    c /
                                        OUTER,
                                ],
                            )
                        }
                    },
                )
            set = IntArray(others.size) { columns[it] / OUTER }
            val assigned = set
            prototypes =
                Array(FACES) { j ->
                    DoubleArray(LAB) { channel ->
                        var n = 0
                        for (r in others.indices) if (assigned[r] == j) scratch[n++] = others[r][channel]
                        scratch[n++] = median[j][CENTER][channel]
                        FreeFaceMath.median(scratch, n)
                    }
                }
        }
        val colorOfSet = colorNames(prototypes)
        val named = arrayOfNulls<DoubleArray>(FACES)
        for (j in 0 until FACES) named[colorOfSet[j]] = prototypes[j]
        val byColor = Array(FACES) { checkNotNull(named[it]) }
        val labels = Array(FACES) { IntArray(CELLS) }
        val support = IntArray(FACES)
        var margin = Double.POSITIVE_INFINITY
        for (j in 0 until FACES) {
            for (p in 0 until CELLS) {
                val color = colorOfSet[if (p == CENTER) j else set[j * OUTER + if (p < CENTER) p else p - 1]]
                labels[colorOfSet[j]][p] = color
                if (p == CENTER) continue
                var nextBest = Double.POSITIVE_INFINITY
                for (c in 0 until FACES) if (c != color) nextBest = minOf(nextBest, FreeFaceMath.distance(median[j][p], byColor[c]))
                margin = minOf(margin, nextBest - FreeFaceMath.distance(median[j][p], byColor[color]))
            }
            support[colorOfSet[j]] = minOf(clusters[j].size, cap)
        }
        val faceOf = grouping.order.withIndex().associate { (j, cluster) -> cluster to colorOfSet[j] }
        return Naming(byColor, labels, support.asList(), faceOf, margin)
    }

    /** Color index per set: the least colorful is white, the rest in hue order are red, orange, yellow, green, blue. */
    private fun colorNames(prototypes: Array<DoubleArray>): IntArray {
        var white = 0
        for (j in 1 until FACES) if (chroma(prototypes[j]) < chroma(prototypes[white])) white = j
        val byHue =
            (0 until FACES).filter { it != white }.sortedBy {
                (
                    Math.toDegrees(atan2(prototypes[it][2], prototypes[it][1])) +
                        HUE_SHIFT
                ).mod(FULL_TURN)
            }
        val names = IntArray(FACES)
        for ((rank, j) in byHue.withIndex()) names[j] = HUE_ORDER[rank]
        return names
    }

    private fun chroma(lab: DoubleArray): Double = hypot(lab[1], lab[2])

    /** Weak reads join a face only for the touch votes: 5 of 8 outer stickers and 2 more than on any other face. */
    private fun addWeakReads(
        obs: List<Read>,
        grouping: Grouping,
        sure: HashMap<Int, Boolean>,
    ) {
        for (i in obs.indices) {
            if (obs[i].strong) continue
            var best: Rotation? = null
            var bestCluster = -1
            var second = -1
            for (cluster in grouping.order) {
                val rotation = rotation(grouping.ring[i], grouping.clusters[cluster].cons)
                if (best == null || rotation.matches > best.matches) {
                    second = best?.matches ?: second
                    best = rotation
                    bestCluster = cluster
                } else if (rotation.matches > second) {
                    second = rotation.matches
                }
            }
            if (best != null && best.matches >= WEAK_MATCHES && best.matches - second >= WEAK_LEAD) {
                grouping.member[i] = bestCluster * TURNS + best.turns
                sure[i] = best.sure
            }
        }
    }

    /**
     * Frames showing two faces that share an edge vote on which side of each face touches the other. Returns, per
     * face, the turns its votes allow (absent: no evidence). A vote needs [minVotes] reads and 70% of the votes on
     * that pair, and the two faces must be neighbours on a cube. A frame votes only when both of its reads have a
     * color margin ([readMargin]) of at least [VOTE_MIN_COLOR_MARGIN].
     */
    private fun touchVotes(
        obs: List<Read>,
        grouping: Grouping,
        naming: Naming,
        sure: Map<Int, Boolean>,
    ): Map<Int, Set<Int>> {
        val faceOf = naming.faceOf
        val byFrame = LinkedHashMap<Int, MutableList<Int>>()
        for (i in grouping.member.keys) byFrame.getOrPut(obs[i].frame) { ArrayList() } += i
        val votes = LinkedHashMap<Int, LinkedHashMap<Int, Int>>()

        fun vote(
            read: Int,
            face: Int,
            neighbour: Int,
            turns: Int,
            side: Int,
        ) {
            if (sure[read] != true) return
            votes.getOrPut(face * FACES + neighbour) { LinkedHashMap() }.merge(FreeFaceTables.sideAfter(turns, side), 1, Int::plus)
        }
        for (frameReads in byFrame.values) {
            for (x in frameReads.indices) {
                for (y in x + 1 until frameReads.size) {
                    val a = frameReads[x]
                    val b = frameReads[y]
                    val atA = grouping.member.getValue(a)
                    val atB = grouping.member.getValue(b)
                    if (atA / TURNS == atB / TURNS) continue
                    val faceA = faceOf[atA / TURNS] ?: continue
                    val faceB = faceOf[atB / TURNS] ?: continue
                    val sides = sharedSides(obs[a].quad, obs[b].quad)
                    if (sides < 0) continue
                    val marginA = readMargin(obs[a], atA % TURNS, naming.labels[faceA], naming.prototypes)
                    val marginB = readMargin(obs[b], atB % TURNS, naming.labels[faceB], naming.prototypes)
                    if (minOf(marginA, marginB) < VOTE_MIN_COLOR_MARGIN) continue
                    vote(a, faceA, faceB, atA % TURNS, sides / TURNS)
                    vote(b, faceB, faceA, atB % TURNS, sides % TURNS)
                }
            }
        }
        val allowed = LinkedHashMap<Int, Set<Int>>()
        for ((pair, sides) in votes) {
            val face = pair / FACES
            val neighbour = pair % FACES
            var side = -1
            var count = 0
            for ((s, n) in sides) {
                if (n > count) {
                    side = s
                    count = n
                }
            }
            if (count < minVotes || count < VOTE_MAJORITY * sides.values.sum() || neighbour !in FreeFaceTables.NEIGHBOUR[face]) continue
            val turns = (0 until TURNS).filter { FreeFaceTables.NEIGHBOUR[face][FreeFaceTables.sideAfter(it, side)] == neighbour }.toSet()
            allowed[face] = allowed[face]?.intersect(turns) ?: turns
        }
        // Neighbours that disagree about a face leave it without evidence.
        return allowed.filterValues { it.isNotEmpty() }
    }

    /**
     * The color margin of one read against the face it was grouped with: the median over its nine cells of how much
     * closer the cell is to the color it has on the face ([expected], the face's named labels) than to the nearest
     * other named color. Near zero or negative, the read lies between two colors and may belong to another face.
     */
    private fun readMargin(
        read: Read,
        turns: Int,
        expected: IntArray,
        prototypes: Array<DoubleArray>,
    ): Double {
        val margins =
            DoubleArray(CELLS) { p ->
                val lab = read.lab[ROT[turns][p]]
                var other = Double.POSITIVE_INFINITY
                for (c in 0 until FACES) if (c != expected[p]) other = minOf(other, FreeFaceMath.distance(lab, prototypes[c]))
                other - FreeFaceMath.distance(lab, prototypes[expected[p]])
            }
        return FreeFaceMath.median(margins)
    }

    /**
     * Every way of turning the six faces that [allowed] leaves and that gives a legal cube, stickers exactly as read.
     * When that is one cube and votes fixed a face, the search runs again without the votes to tell whether the votes
     * made it the only one.
     */
    private fun search(
        naming: Naming,
        allowed: Map<Int, Set<Int>>,
        sides: List<FreeFaceSide>,
    ): FreeFaceDecode {
        val found = legalCubes(naming, allowed, Int.MAX_VALUE)
        if (found.isEmpty()) return FreeFaceDecode.NoLegalCube(allowed.size, naming.support, naming.margin, sides)
        val uniqueByVotes = found.size == 1 && allowed.isNotEmpty() && legalCubes(naming, emptyMap(), 2).size > 1
        return FreeFaceDecode.Legal(found.first(), found.size, uniqueByVotes, allowed.size, naming.support, naming.margin, sides)
    }

    /** The legal cubes among the turns [allowed] leaves, in text order; the search stops once [limit] are found. */
    private fun legalCubes(
        naming: Naming,
        allowed: Map<Int, Set<Int>>,
        limit: Int,
    ): TreeSet<String> {
        val turned = Array(FACES) { f -> Array(TURNS) { k -> IntArray(CELLS) { naming.labels[f][ROT[k][it]] } } }
        val options = Array(FACES) { f -> (allowed[f] ?: ALL_TURNS).sorted().toIntArray() }
        val net = IntArray(FreeFaceTables.STICKERS)
        val found = TreeSet<String>()

        fun place(face: Int) {
            if (found.size >= limit) return
            if (face == FACES) {
                if (FreeFaceTables.isLegal(net)) found += String(CharArray(net.size) { FreeFaceTables.COLOR_CHARS[net[it]] })
                return
            }
            for (k in options[face]) {
                turned[face][k].copyInto(net, face * CELLS)
                place(face + 1)
            }
        }
        place(0)
        return found
    }

    private companion object {
        const val LAB = 3
        const val OUTER = CELLS - 1
        const val RING_MASK = RING_SIZE - 1
        const val PALETTE_ROUNDS = 12
        const val PALETTE_MIN_CELLS = 3
        const val NAMING_ROUNDS = 6
        const val JOIN_MATCHES = 7
        const val NEW_FACE_MATCHES = 5
        const val REFIT_ALWAYS = 30
        const val REFIT_EVERY = 10
        const val WEAK_MATCHES = 5
        const val WEAK_LEAD = 2
        const val SURE_LEAD = 2
        const val VOTE_MAJORITY = 0.7

        /**
         * Story 10.41 fix, rule 1 (`VOTE_MIN_COLOUR_MARGIN` in the spike): a two-face frame votes only when both of its
         * reads have at least this color margin. Chosen on one recording, whose three wrong votes had -0.4, -0.6, -1.2.
         */
        const val VOTE_MIN_COLOR_MARGIN = 5.0
        const val SHARED_EDGE_TOLERANCE = 0.30
        const val HUE_SHIFT = 45.0
        const val FULL_TURN = 360.0
        val ALL_TURNS: Set<Int> = (0 until TURNS).toSet()

        /** Red, orange, yellow, green, blue as color indices (`W R G Y O B`), in hue order. */
        val HUE_ORDER = intArrayOf(1, 4, 3, 2, 5)

        /** Typical phone readings of W R G Y O B; only the seed of the first palette. */
        val NOMINAL: Array<DoubleArray> =
            arrayOf(
                FreeFaceMath.rgbToLab(225.0, 230.0, 225.0),
                FreeFaceMath.rgbToLab(210.0, 50.0, 45.0),
                FreeFaceMath.rgbToLab(60.0, 210.0, 60.0),
                FreeFaceMath.rgbToLab(225.0, 240.0, 10.0),
                FreeFaceMath.rgbToLab(250.0, 115.0, 20.0),
                FreeFaceMath.rgbToLab(40.0, 115.0, 205.0),
            )

        fun outerCell(index: Int): Int = if (index < CENTER) index else index + 1

        fun firstMax(counts: IntArray): Int {
            var best = 0
            for (j in 1 until counts.size) if (counts[j] > counts[best]) best = j
            return best
        }

        /** Outer stickers of [ring], turned by [turns], that equal [cons]. */
        fun matches(
            ring: IntArray,
            turns: Int,
            cons: IntArray,
        ): Int {
            var n = 0
            for (q in 0 until RING_SIZE) if (ring[(q - 2 * turns) and RING_MASK] == cons[q]) n++
            return n
        }

        /**
         * The best rotation of a read against a face pattern. Sure: every rotation that would give a different face
         * matches at least 2 stickers fewer.
         */
        fun rotation(
            ring: IntArray,
            cons: IntArray,
        ): Rotation {
            val counts = IntArray(TURNS) { matches(ring, it, cons) }
            val best = firstMax(counts)
            var other = -1
            for (k in 0 until TURNS) {
                val shift = 2 * (k - best)
                val sameFace = (0 until RING_SIZE).all { cons[(it - shift) and RING_MASK] == cons[it] }
                if (!sameFace) other = max(other, counts[k])
            }
            return Rotation(best, counts[best], other < 0 || counts[best] - other >= SURE_LEAD)
        }

        /**
         * Quads as 4 clockwise corners `x0, y0 .. x3, y3`. Returns `side of a * 4 + side of b` when they share an edge
         * (the two edges' ends are within 30% of the mean edge lengths), else -1.
         */
        fun sharedSides(
            a: DoubleArray,
            b: DoubleArray,
        ): Int {
            var best = Double.POSITIVE_INFINITY
            var sides = -1
            for (i in 0 until TURNS) {
                for (j in 0 until TURNS) {
                    val d = gap(a, i, b, (j + 1) % TURNS) + gap(a, (i + 1) % TURNS, b, j)
                    if (d < best) {
                        best = d
                        sides = i * TURNS + j
                    }
                }
            }
            return if (best < SHARED_EDGE_TOLERANCE * (meanEdge(a) + meanEdge(b))) sides else -1
        }

        fun meanEdge(quad: DoubleArray): Double {
            var sum = 0.0
            for (i in 0 until TURNS) sum += gap(quad, i, quad, (i + 1) % TURNS)
            return sum / TURNS
        }

        fun gap(
            a: DoubleArray,
            i: Int,
            b: DoubleArray,
            j: Int,
        ): Double {
            val dx = a[2 * i] - b[2 * j]
            val dy = a[2 * i + 1] - b[2 * j + 1]
            return sqrt(dx * dx + dy * dy)
        }
    }
}
