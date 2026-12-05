package dev.cubentia.app.render.gl

import dev.cubentia.app.render.PresentationItem
import dev.cubentia.application.preference.AnimationSpeed
import dev.cubentia.domain.cube.Facelets

/** Pure FIFO. One completion per frame preserves every intermediate committed geometry. */
class PresentationQueue(
    val model: CubieModel = CubieModel(),
) {
    @Volatile var animationSpeed = AnimationSpeed.NORMAL
    private val waiting = ArrayDeque<PresentationItem>()
    private var current: PresentationItem.Animate? = null
    private var started = 0L
    private var startFraction = 0f
    private var duration = 0L
    private var snapped = false

    @get:Synchronized
    val isBusy: Boolean get() = current != null || waiting.isNotEmpty()

    /** The item animating now; null between items and when idle. */
    @get:Synchronized
    val active: PresentationItem.Animate? get() = current

    /** The revision of the oldest item not yet finished: the animating one, else the next waiting; null when idle. */
    @get:Synchronized
    val oldestRevision: Long? get() = (current ?: waiting.firstOrNull())?.revision

    /**
     * The turn to present while items wait and none animates, after [previous] was presented: [previous], except after
     * a Snap, whose cube it does not describe; then the turn waiting next, if one is. Null once the queue is idle.
     */
    @Synchronized
    fun turnBetweenItems(previous: PresentationItem.Animate?): PresentationItem.Animate? {
        val next = waiting.firstOrNull() ?: return null
        return if (snapped) next as? PresentationItem.Animate else previous
    }

    @Synchronized
    fun submit(items: List<PresentationItem>) {
        // A Snap applied before the queue went idle describes no new item.
        if (current == null && waiting.isEmpty()) snapped = false
        waiting.addAll(items)
    }

    @Synchronized
    fun onFrame(nanos: Long) {
        if (current != null) {
            val progress =
                if (duration == 0L) {
                    1f
                } else {
                    startFraction +
                        (1f - startFraction) * (nanos - started).toFloat() / duration
                }
            model.setProgress(progress)
            if (progress >= 1f) finishCurrent()
            return
        }
        when (val item = waiting.removeFirstOrNull() ?: return) {
            is PresentationItem.Snap -> {
                model.reset(item.target)
                snapped = true
            }

            is PresentationItem.Animate -> {
                snapped = false
                current = item
                started = nanos
                startFraction = model.begin(item.move)
                val fullDuration =
                    animationSpeed.scale(TURN_MILLIS.toLong()) * 1_000_000L /
                        if (waiting.size >= FAST_FORWARD_AFTER) FAST_FORWARD_DIVISOR else 1
                duration = (fullDuration * (1f - startFraction)).toLong()
            }
        }
    }

    /** Immediately applies the current item and every waiting item in FIFO order. */
    @Synchronized
    fun finishAll() {
        model.clearGhost()
        finishCurrent()
        for (item in waiting) {
            when (item) {
                is PresentationItem.Snap -> {
                    model.reset(item.target)
                }

                is PresentationItem.Animate -> {
                    model.begin(item.move)
                    model.commit()
                }
            }
        }
        waiting.clear()
    }

    /** Drops every outstanding item, the turn in flight included, and shows [target] now. */
    @Synchronized
    fun snapNow(target: Facelets) {
        waiting.clear()
        current = null
        model.reset(target)
    }

    /** Cancellation completes only the active item; waiting items survive recomposition. */
    @Synchronized
    fun finishCurrent() {
        if (current != null) model.commit()
        current = null
    }

    companion object {
        const val TURN_MILLIS = 200
        const val FAST_FORWARD_AFTER = 3
        const val FAST_FORWARD_DIVISOR = 4
    }
}
