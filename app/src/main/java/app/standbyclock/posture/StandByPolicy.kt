package app.standbyclock.posture

import kotlin.math.abs

/** Preserve the original thresholds, including their strict boundary comparisons. */
internal object StandByPolicy {
    fun canStart(x: Float, y: Float, z: Float) =
        sawLandscape(x, y) && abs(z) < 7f

    fun sawLandscape(x: Float, y: Float) = abs(x) > 6.5f && abs(y) < 4f
    fun isPortrait(x: Float, y: Float) = abs(y) > 7f && abs(x) < 4f
    fun canRearm(y: Float, z: Float) = abs(y) > 7f || abs(z) > 8.5f

    // No unvalidated hinge-angle auto-start yet. The legacy trigger remains the baseline.
    const val FLEX_AUTO_START_ENABLED = false

    fun suppressPhysicalExit(halfOpened: Boolean, transitioning: Boolean) =
        halfOpened || transitioning
}

internal data class FoldBounds(
    val left: Int, val top: Int, val right: Int, val bottom: Int,
    val horizontal: Boolean,
)

internal data class Pane(val left: Int, val top: Int, val width: Int, val height: Int)

/** Window-local pixels. Ignore features outside the window (e.g. OEM Flex panel). */
internal fun safePane(width: Int, height: Int, fold: FoldBounds?): Pane {
    val full = Pane(0, 0, width, height)
    if (fold == null || width <= 0 || height <= 0) return full
    if (fold.horizontal) {
        if (fold.left > 0 || fold.right < width ||
            fold.top <= 0 || fold.bottom >= height || fold.bottom < fold.top) return full
        return Pane(0, 0, width, fold.top)
    }
    if (fold.top > 0 || fold.bottom < height ||
        fold.left <= 0 || fold.right >= width || fold.right < fold.left) return full
    return if (fold.left >= width - fold.right) Pane(0, 0, fold.left, height)
    else Pane(fold.right, 0, width - fold.right, height)
}
