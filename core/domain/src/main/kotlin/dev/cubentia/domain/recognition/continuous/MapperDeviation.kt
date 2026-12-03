package dev.cubentia.domain.recognition.continuous

/**
 * GitHub #498: the labelled deviations of [ContinuousFaceletMapper] from `pc_spike/mapper.py` that a test can switch off
 * one at a time, to check the labels of `expected-differences.json` and to score each deviation alone. A switch in the set
 * given to the mapper restores `mapper.py`'s behaviour at that deviation's site only. The set is empty in every production
 * mapper, which therefore makes exactly the decisions of the documented deviations.
 *
 * The names are the catalogue ids.
 */
internal enum class MapperDeviation {
    /** Line-twisted faces record their samples and never withhold the frame's AWB step. */
    D1,

    /** The zero-mean log-AWB is clipped per channel to ±0.36. */
    D2,

    /** A merge copies `rgbAwb` unchanged and leaves master's log-AWB alone. */
    D3,

    /** The shared-edge contradiction guard compares the raw centre Lab. */
    D4,

    /** Any non-glare change of an outer line counts as a layer twist. */
    I401,

    /** Per-cell observation lists grow without bound. */
    I402,

    /** The balanced colour solve needs all 48 non-centre cells ready. */
    I405,

    /** The hue distance hard-branches at chroma 6.0. */
    I432,

    /** Plausible quads need `0.28 * maxA`. */
    I434,

    /** The remaining-sides cues count master's observed faces. */
    E3,

    /** `ResolveConflict` names the first conflicted slot in face-letter order. */
    E8,
}
