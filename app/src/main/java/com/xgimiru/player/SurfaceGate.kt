package com.xgimiru.player

/**
 * Holds the start of a video decoder back until the video surface exists.
 *
 * On the Lumen projectors with the MStar video plane (G0171, MT9681) the decoder decides at its first
 * configure whether its pictures go to the video plane: it does so only when it is given the real surface
 * of the window's SurfaceView. Media3 starts the decoder as soon as the player is prepared; when the
 * SurfaceView has no surface yet (a player view that was just added to a new window) it configures the
 * decoder with a placeholder surface and swaps the real one in a moment later. The decoder then keeps
 * making ordinary buffers, the composer draws the video with the GPU (`CLIENT`), and no vendor picture
 * processing, 3D LUT or Dolby Vision applies until the next start. See docs/video-plane.md.
 *
 * So [ExoEngine] prepares the player through this gate: at once when the surface is there, else when it
 * is created, else after a timeout (a window that is not shown, a screen that is off) so that playback
 * never waits for a surface that does not come. Only the latest request is kept and it runs once.
 * Main thread only.
 */
class SurfaceGate {
    private var pending: (() -> Unit)? = null

    /** A start is waiting for the surface. */
    val waiting: Boolean get() = pending != null

    /** Runs [start] now when [surfaceReady], otherwise keeps it (replacing an earlier waiting one). */
    fun open(surfaceReady: Boolean, start: () -> Unit) {
        if (surfaceReady) { pending = null; start() } else pending = start
    }

    /** The surface was created: the waiting start runs. */
    fun surfaceCreated() = fire()

    /** Waited long enough: the waiting start runs without a surface (the old behaviour). */
    fun timeout() = fire()

    /** The engine is going away: nothing runs any more. */
    fun cancel() { pending = null }

    private fun fire() {
        val p = pending
        pending = null
        p?.invoke()
    }
}
