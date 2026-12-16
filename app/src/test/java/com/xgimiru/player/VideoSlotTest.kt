package com.xgimiru.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Ordering of two players (the old activity still finishing, the new one starting) as the display composer
 * sees it: the old decoder and layer must be gone before the new engine builds its own, or the new video is
 * composed on the GPU (`CLIENT`) and misses the vendor picture pipeline. The slot is the rule; these tests
 * play the activity sequences against it with fake engines that log what they do.
 */
class VideoSlotTest {
    private val log = ArrayList<String>()

    /** A stand-in for ExoEngine / VlcEngine: the same init / release contract (claim first, release once, drop). */
    private inner class Fake(val name: String) {
        private var released = false
        init {
            VideoSlot.claim(this) { release() }
            log += "$name open"
        }
        fun release() {
            if (released) { log += "$name release again"; return }
            released = true
            VideoSlot.drop(this)
            log += "$name release"
        }
    }

    @After fun clean() = VideoSlot.reset()

    @Test fun theNewEngineClosesTheOldOneBeforeItOpens() {
        val old = Fake("old")
        val new = Fake("new")
        // the order is the whole point: the old decoder and layer first
        assertEquals(listOf("old open", "old release", "new open"), log)
        assertSame(new, VideoSlot.holder())
        old.release()           // onDestroy of the old activity, later: nothing happens twice
        assertSame(new, VideoSlot.holder())
    }

    @Test fun anOldOwnersLateDropNeverTakesTheSlotFromTheNewOne() {
        val old = Fake("old"); val new = Fake("new")
        VideoSlot.drop(old)
        assertSame(new, VideoSlot.holder())
    }

    @Test fun releasingTheOwnerEmptiesTheSlot() {
        val e = Fake("e")
        e.release()
        assertNull(VideoSlot.holder())
        assertEquals(listOf("e open", "e release"), log)
    }

    @Test fun clearTaskSequence() {
        // am start --activity-clear-task over a playing player: pause(finishing) of the old, create of the new
        val old = Fake("old")
        old.release()                       // PlayerActivity.onPause with isFinishing releases the engine
        val new = Fake("new")               // the new activity's onCreate
        assertEquals(listOf("old open", "old release", "new open"), log)
        new.release()
        old.release()                       // old onDestroy
        assertEquals(listOf("old open", "old release", "new open", "new release", "old release again"), log)
    }

    @Test fun twoPlayerActivitiesNeverHoldTheVideoAtOnce() {
        // the torrent player on top of the main player, a send from another app: the later engine wins at once
        val a = Fake("main"); val b = Fake("torrent"); val c = Fake("again")
        assertEquals(listOf("main open", "main release", "torrent open", "torrent release", "again open"), log)
        assertSame(c, VideoSlot.holder())
        b.release()
        assertSame(c, VideoSlot.holder())
        a.release()
    }

    @Test fun aClaimByTheCurrentOwnerDoesNotCloseIt() {
        val e = Fake("e")
        VideoSlot.claim(e) { e.release() }
        assertEquals(listOf("e open"), log)
        assertSame(e, VideoSlot.holder())
    }
}
