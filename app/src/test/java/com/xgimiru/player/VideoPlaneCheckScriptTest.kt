package com.xgimiru.player

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs the host test of the unit-side check script (tools/video_plane_check.sh): saved SurfaceFlinger dumps in, verdict out. */
class VideoPlaneCheckScriptTest {
    @Test fun layerReaderTellsDeviceFromClient() {
        val script = File("../tools/test/video_plane_check_test.sh")
        val p = ProcessBuilder("sh", script.path).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assert(p.waitFor(60, TimeUnit.SECONDS)) { "script test timed out" }
        assertEquals(out, 0, p.exitValue())
    }
}
