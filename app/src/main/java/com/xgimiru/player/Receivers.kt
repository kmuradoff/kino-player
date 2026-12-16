package com.xgimiru.player

/**
 * The network receivers of Lumen Play: the DLNA renderer and the receiver for browsers ("Send to Lumen Play"). Both are
 * off until the user turns them on in Settings > Casting (2.0.3; on Lumen OS nothing listens on the network by
 * default), and the casting service runs only while one of them is on.
 */
object Receivers {
    const val DLNA_DEFAULT = false
    const val SEND_DEFAULT = false

    /** The casting service runs (foreground, its notification shown) only while a receiver is on. */
    fun serviceRuns(dlna: Boolean, send: Boolean) = dlna || send
}
