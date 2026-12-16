package com.xgimiru.player

/**
 * The one place that owns the video output of this process.
 *
 * A playback engine holds a hardware decoder and a SurfaceView layer. Two of them at once (the old player
 * activity is still finishing while the new one starts: `am start --activity-clear-task`, a second player
 * activity, a restart after a settings change) make the display composer pick another path for the new layer: it
 * is composed by the GPU (`CLIENT`) instead of going to the video plane (`DEVICE`), and the vendor picture
 * pipeline (PQ, 3D LUT, Dolby Vision, HDR type) never sees it. The decision sticks until the layer is recreated.
 *
 * So an engine [claim]s the slot before it builds its decoder, and the claim closes the previous owner first, on
 * the calling thread, before it returns. [drop] gives the slot back. Main thread only (engines are built and
 * released there).
 */
object VideoSlot {
    private var owner: Any? = null
    private var close: (() -> Unit)? = null

    /** Closes the current owner (if any, and not [token] itself), then makes [token] the owner. */
    fun claim(token: Any, closeIt: () -> Unit) {
        val old = close.takeIf { owner !== token }
        owner = null; close = null          // the old owner's own release calls drop(), which must find the slot empty
        old?.invoke()
        owner = token; close = closeIt
    }

    /** [token] let go of its decoder and surface. A late call from a previous owner changes nothing. */
    fun drop(token: Any) {
        if (owner === token) { owner = null; close = null }
    }

    /** Who holds the slot now (tests and logs). */
    fun holder(): Any? = owner

    /** Test hook: empty the slot without closing anyone. */
    internal fun reset() { owner = null; close = null }
}
