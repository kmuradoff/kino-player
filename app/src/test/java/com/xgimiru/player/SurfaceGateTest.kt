package com.xgimiru.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decoder must not be configured before the real video surface exists (docs/video-plane.md): these
 * tests play the orders the activity and the SurfaceView produce against the gate.
 */
class SurfaceGateTest {
    private val log = ArrayList<String>()
    private fun start(name: String) = { log += name; Unit }

    @Test fun startsAtOnceWhenTheSurfaceIsThere() {
        val g = SurfaceGate()
        g.open(true, start("prepare"))
        assertEquals(listOf("prepare"), log)
        assertFalse(g.waiting)
    }

    @Test fun waitsForTheSurfaceThenStartsOnce() {
        val g = SurfaceGate()
        g.open(false, start("prepare"))
        assertTrue(g.waiting)
        assertEquals(emptyList<String>(), log)
        g.surfaceCreated()
        g.surfaceCreated()      // a second surface (resize, a new layer) starts nothing again
        assertEquals(listOf("prepare"), log)
        assertFalse(g.waiting)
    }

    @Test fun theTimeoutStartsWithoutASurfaceOnce() {
        val g = SurfaceGate()
        g.open(false, start("prepare"))
        g.timeout()
        g.timeout()
        g.surfaceCreated()      // the surface after the timeout: already started
        assertEquals(listOf("prepare"), log)
    }

    @Test fun aSecondOpenBeforeTheSurfaceReplacesTheFirst() {
        val g = SurfaceGate()
        g.open(false, start("first"))
        g.open(false, start("second"))
        g.surfaceCreated()
        assertEquals(listOf("second"), log)
    }

    @Test fun aReadyOpenDropsAWaitingOne() {
        val g = SurfaceGate()
        g.open(false, start("old"))
        g.open(true, start("new"))
        g.surfaceCreated()
        assertEquals(listOf("new"), log)
    }

    @Test fun aCancelledGateNeverStarts() {
        val g = SurfaceGate()
        g.open(false, start("prepare"))
        g.cancel()
        g.surfaceCreated()
        g.timeout()
        assertEquals(emptyList<String>(), log)
        assertFalse(g.waiting)
    }

    @Test fun theStartMayOpenTheNextFileAtOnce() {
        // a start that itself asks for another open (a playlist step during the callback) is not lost
        val g = SurfaceGate()
        g.open(false) { log += "a"; g.open(false, start("b")) }
        g.surfaceCreated()
        assertEquals(listOf("a"), log)
        assertTrue(g.waiting)
        g.surfaceCreated()
        assertEquals(listOf("a", "b"), log)
    }
}
