package com.xgimiru.player.dovi

import androidx.media3.common.MimeTypes
import com.xgimiru.player.dovi.HdrPolicy.Caps
import com.xgimiru.player.dovi.HdrPolicy.Prefs
import com.xgimiru.player.dovi.HdrPolicy.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The route of a Dolby Vision picture: the DV decoder where the display and decoder take the profile, otherwise
 * (and on the try after the DV decoder failed, [Prefs.dvHardware] off) Media3 without it: profiles 7 and 8 as their
 * HDR10 base layer, profile 5 through our own render.
 */
class HdrPolicyTest {
    private val dv = MimeTypes.VIDEO_DOLBY_VISION
    private val x50 = Caps(dvDisplay = true, hdr10PlusDisplay = true, dvProfiles = setOf(4, 5, 8))
    private val z9x = Caps(dvDisplay = false, hdr10PlusDisplay = false, dvProfiles = emptySet())
    private val on = Prefs()
    private val off = Prefs().copy(dvHardware = false)

    @Test fun theDvDecoderTakesTheProfilesItKnows() {
        assertEquals(Route.PASS, HdrPolicy.plan(dv, "dvhe.05.06", x50, on).route)
        assertEquals(Route.PASS, HdrPolicy.plan(dv, "dvhe.08.06", x50, on).route)
        assertEquals(Route.PASS, HdrPolicy.plan(dv, "dvh1.08.06", x50, on).route)
        val p7 = HdrPolicy.plan(dv, "dvhe.07.06", x50, on)
        assertEquals(Route.DV_EDIT, p7.route)
        assertEquals("dvhe.08.06", p7.codecs)
    }

    @Test fun withoutTheDvDecoderTheBaseLayerPlaysOnMedia3() {
        for (caps in listOf(z9x, x50)) {
            val prefs = if (caps === x50) off else on
            assertEquals(Route.SOFT5, HdrPolicy.plan(dv, "dvhe.05.06", caps, prefs).route)
            for (c in listOf("dvhe.07.06", "dvhe.08.06", "dvh1.08.03")) {
                val p = HdrPolicy.plan(dv, c, caps, prefs)
                assertEquals(c, Route.STRIP, p.route)
                assertNull(p.codecs)
            }
        }
    }

    @Test fun profile7AsIsWhenTheDecoderKnowsIt() {
        val p = HdrPolicy.plan(dv, "dvhe.07.06", x50.copy(dvProfiles = setOf(7, 8)), on.copy(p7to81 = false))
        assertEquals(Route.PASS, p.route)
    }

    @Test fun plainHevcIsNotTouched() {
        assertEquals(Route.PASS, HdrPolicy.plan(MimeTypes.VIDEO_H265, "hvc1.2.4.L153", x50, on).route)
        assertEquals(Route.HEVC_EDIT, HdrPolicy.plan(MimeTypes.VIDEO_H265, null, x50, on.copy(hdr10Plus = false)).route)
    }
}
