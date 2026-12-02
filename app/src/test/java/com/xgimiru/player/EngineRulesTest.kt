package com.xgimiru.player

import androidx.media3.common.PlaybackException
import com.xgimiru.player.EngineRules.Dv
import com.xgimiru.player.EngineRules.Kind
import com.xgimiru.player.EngineRules.Plan
import com.xgimiru.player.EngineRules.Problem
import com.xgimiru.player.EngineRules.Why
import com.xgimiru.player.dovi.HdrPolicy
import com.xgimiru.player.dovi.HdrPolicy.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRulesTest {
    private val media3 = Plan(Kind.MEDIA3, Why.NONE)

    @Test fun media3PlaysEveryLocalAndStreamedFile() {
        for (s in listOf("file", "content", "http", "https", "smb", "SMB", null)) assertEquals(s.toString(), media3, EngineRules.first(s))
    }

    @Test fun oldContainersStillStartOnMedia3() {
        // the file name never picks libVLC: an AVI or WMV goes to libVLC only after Media3 refused it
        assertEquals(media3, EngineRules.first(schemeOf("file:///mnt/usb/Old.Film.1999.avi")))
    }

    @Test fun onlyFoldersMedia3CannotReadStartOnLibVlc() {
        for (s in listOf("nfs", "ftp", "ftps", "sftp", "NFS")) assertEquals(Plan(Kind.VLC, Why.SHARE), EngineRules.first(s))
    }

    @Test fun unsupportedFormatFallsBackOnce() {
        for (code in listOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)) {
            val p = EngineRules.problem(code)
            assertEquals(Problem.FORMAT, p)
            assertEquals(Plan(Kind.VLC, Why.FORMAT), EngineRules.afterError("file", p, Kind.MEDIA3, alreadyFellBack = false))
            assertNull(EngineRules.afterError("file", p, Kind.MEDIA3, alreadyFellBack = true))
        }
    }

    @Test fun networkAndDrmErrorsNeverSwitchEngines() {
        for (code in listOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
                PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)) {
            assertNull(EngineRules.afterError("https", EngineRules.problem(code), Kind.MEDIA3, false))
        }
        // a dropped HTTP connection is a read problem, but only an SMB server is worth a second engine
        val read = EngineRules.problem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(Problem.READ, read)
        assertNull(EngineRules.afterError("http", read, Kind.MEDIA3, false))
        assertNull(EngineRules.afterError("file", read, Kind.MEDIA3, false))
    }

    @Test fun anSmbServerOurReaderCannotTalkToGoesToLibVlc() {
        val read = EngineRules.problem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(Plan(Kind.VLC, Why.SMB_READ), EngineRules.afterError("smb", read, Kind.MEDIA3, false))
        assertNull(EngineRules.afterError("smb", read, Kind.MEDIA3, true))
    }

    @Test fun libVlcErrorsAreFinal() {
        assertNull(EngineRules.afterError("nfs", Problem.FORMAT, Kind.VLC, false))
        assertNull(EngineRules.afterError("file", Problem.FORMAT, Kind.VLC, false))
    }

    @Test fun missingDecoderForPictureOrSoundCountsAsUnsupported() {
        assertTrue(EngineRules.tracksUnsupported(hasVideo = true, videoOk = false, hasAudio = true, audioOk = true))
        assertTrue(EngineRules.tracksUnsupported(hasVideo = true, videoOk = true, hasAudio = true, audioOk = false))
        assertFalse(EngineRules.tracksUnsupported(hasVideo = true, videoOk = true, hasAudio = true, audioOk = true))
        // music without a picture, or a silent clip, is fine
        assertFalse(EngineRules.tracksUnsupported(hasVideo = false, videoOk = false, hasAudio = true, audioOk = true))
        assertFalse(EngineRules.tracksUnsupported(hasVideo = true, videoOk = true, hasAudio = false, audioOk = false))
    }

    private val formatCodes = listOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)

    @Test fun theDecoderOfThePictureIsReadFromTheDolbyVisionPlan() {
        assertEquals(Dv.NONE, EngineRules.dv(null))
        assertEquals(Dv.DECODER, EngineRules.dv(HdrPolicy.Plan(Route.PASS, 8)))
        assertEquals(Dv.DECODER, EngineRules.dv(HdrPolicy.Plan(Route.PASS, 5)))
        assertEquals(Dv.DECODER, EngineRules.dv(HdrPolicy.Plan(Route.DV_EDIT, 7, toP81 = true)))
        assertEquals(Dv.PROFILE5, EngineRules.dv(HdrPolicy.Plan(Route.SOFT5, 5)))
        // the HDR10 base layer on the plain HEVC decoder, HDR10+ removed from plain HEVC, plain HEVC
        assertEquals(Dv.NONE, EngineRules.dv(HdrPolicy.Plan(Route.STRIP, 7)))
        assertEquals(Dv.NONE, EngineRules.dv(HdrPolicy.Plan(Route.STRIP, 8)))
        assertEquals(Dv.NONE, EngineRules.dv(HdrPolicy.Plan(Route.HEVC_EDIT, dropHdr10Plus = true)))
        assertEquals(Dv.NONE, EngineRules.dv(HdrPolicy.Plan(Route.PASS)))
    }

    @Test fun aFailingDvDecoderPlaysTheFileAgainOnMedia3WithoutIt() {
        for (code in formatCodes) {
            val p = EngineRules.problem(code, Dv.DECODER)
            assertEquals(code.toString(), Problem.DV_PICTURE, p)
            for (scheme in listOf("file", "http", "smb", "content")) {
                assertEquals(Plan(Kind.MEDIA3, Why.DV_BASE), EngineRules.afterError(scheme, p, Kind.MEDIA3, alreadyFellBack = false))
            }
            // even after an earlier libVLC fallback of another kind the DV try comes first
            assertEquals(Plan(Kind.MEDIA3, Why.DV_BASE), EngineRules.afterError("file", p, Kind.MEDIA3, true, Why.NONE))
        }
    }

    @Test fun dolbyVisionNeverGoesToLibVlcBecauseOfDolbyVision() {
        for (code in formatCodes) {
            for (dv in listOf(Dv.DECODER, Dv.PROFILE5)) {
                val p = EngineRules.problem(code, dv)
                for (why in Why.values()) for (fell in listOf(false, true)) {
                    val next = EngineRules.afterError("file", p, Kind.MEDIA3, fell, why)
                    assertTrue("$code $dv $why $fell: $next", next == null || next.kind == Kind.MEDIA3)
                }
            }
            // the try without the DV decoder still needs it: the error is shown, not libVLC
            assertNull(EngineRules.afterError("file", EngineRules.problem(code, Dv.DECODER), Kind.MEDIA3, false, Why.DV_BASE))
            // profile 5 in our own render: libVLC would show green and purple, the error is shown
            assertEquals(Problem.DV_FINAL, EngineRules.problem(code, Dv.PROFILE5))
            assertNull(EngineRules.afterError("file", Problem.DV_FINAL, Kind.MEDIA3, false, Why.NONE))
            assertNull(EngineRules.afterError("file", Problem.DV_FINAL, Kind.MEDIA3, false, Why.DV_BASE))
        }
    }

    @Test fun thePlainHevcDecoderOfTheBaseLayerKeepsTheLibVlcFallback() {
        // the first try without a DV decoder (a unit without one, the setting off: the HDR10 base layer on the plain
        // HEVC decoder) or the try after the DV decoder failed: a decoder failure that is not about Dolby Vision
        for (code in formatCodes) {
            val p = EngineRules.problem(code, EngineRules.dv(HdrPolicy.Plan(Route.STRIP, 8)))
            assertEquals(Problem.FORMAT, p)
            assertEquals(Plan(Kind.VLC, Why.FORMAT), EngineRules.afterError("file", p, Kind.MEDIA3, false, Why.NONE))
            assertEquals(Plan(Kind.VLC, Why.FORMAT), EngineRules.afterError("file", p, Kind.MEDIA3, false, Why.DV_BASE))
            assertNull(EngineRules.afterError("file", p, Kind.MEDIA3, true, Why.DV_BASE))
        }
    }

    @Test fun theDvDecoderFailsThenTheBaseLayerFailsToo() {
        // the whole chain of one file: DV decoder -> Media3 without it -> libVLC only for the plain decoder's failure
        val code = PlaybackException.ERROR_CODE_DECODING_FAILED
        val first = EngineRules.afterError("file", EngineRules.problem(code, EngineRules.dv(HdrPolicy.Plan(Route.DV_EDIT, 7, toP81 = true))),
            Kind.MEDIA3, false, Why.NONE)
        assertEquals(Plan(Kind.MEDIA3, Why.DV_BASE), first)
        val second = EngineRules.afterError("file", EngineRules.problem(code, EngineRules.dv(HdrPolicy.Plan(Route.STRIP, 7))),
            first!!.kind, false, first.why)
        assertEquals(Plan(Kind.VLC, Why.FORMAT), second)
        // profile 5: DV decoder -> our own render -> the error
        val p5 = EngineRules.afterError("file", EngineRules.problem(code, EngineRules.dv(HdrPolicy.Plan(Route.SOFT5, 5))),
            Kind.MEDIA3, false, Why.DV_BASE)
        assertNull(p5)
    }

    @Test fun onlyThePictureOfADolbyVisionFileIsADolbyVisionProblem() {
        assertEquals(Dv.DECODER, EngineRules.failing(Dv.DECODER, "video/dolby-vision"))
        assertEquals(Dv.DECODER, EngineRules.failing(Dv.DECODER, "video/hevc"))
        assertEquals("Media3 does not say which part failed", Dv.PROFILE5, EngineRules.failing(Dv.PROFILE5, null))
        assertEquals(Dv.NONE, EngineRules.failing(Dv.DECODER, "audio/true-hd"))
        assertEquals(Dv.NONE, EngineRules.failing(Dv.PROFILE5, "audio/eac3"))
        assertEquals(Dv.NONE, EngineRules.failing(Dv.NONE, "video/hevc"))
        // the sound of a DV film keeps the usual rule (libVLC once), and so do read errors
        assertEquals(Problem.FORMAT, EngineRules.problem(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, Dv.DECODER))
        assertEquals(Problem.READ, EngineRules.problem(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, Dv.DECODER))
        assertEquals(Problem.OTHER, EngineRules.problem(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, Dv.PROFILE5))
        assertEquals(Plan(Kind.VLC, Why.FORMAT), EngineRules.afterError("file",
            EngineRules.problem(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, Dv.DECODER), Kind.MEDIA3, false))
    }

    @Test fun everyDolbyVisionProblemIsAFormatProblemNotAPauseInTheData() {
        // a torrent that fails on the DV decoder is not retried as «not loaded yet»
        assertTrue(EngineRules.isFormat(Problem.FORMAT))
        assertTrue(EngineRules.isFormat(Problem.DV_PICTURE))
        assertTrue(EngineRules.isFormat(Problem.DV_FINAL))
        assertFalse(EngineRules.isFormat(Problem.READ))
        assertFalse(EngineRules.isFormat(Problem.OTHER))
    }

    @Test fun aFileThatIsNotDolbyVisionKeepsTheLibVlcFallback() {
        assertEquals(Problem.FORMAT, EngineRules.problem(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, Dv.NONE))
        assertEquals(Plan(Kind.VLC, Why.FORMAT), EngineRules.afterError("file", Problem.FORMAT, Kind.MEDIA3, false, Why.NONE))
    }

    private fun schemeOf(uri: String) = uri.substringBefore("://")
}
