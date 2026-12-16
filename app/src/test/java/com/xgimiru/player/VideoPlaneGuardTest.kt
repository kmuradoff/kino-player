package com.xgimiru.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Wiring guards for "the video is always on the hardware video plane" (display composer type DEVICE, see
 * tools/video_plane_check.sh for the check on a real unit). Everything here is a way to make the composer
 * pick the GPU (CLIENT) for the video layer, or a way to leave two video outputs alive at once.
 */
class VideoPlaneGuardTest {
    private val src = File("src/main/java/com/xgimiru/player")
    private fun text(rel: String) = src.resolve(rel).readText()
    private fun code(rel: String) = text(rel).lines().filter { !it.trim().startsWith("//") && !it.trim().startsWith("*") && !it.trim().startsWith("/*") }.joinToString("\n")
    private fun body(s: String, head: String): String {
        val i = s.indexOf(head); assertTrue("$head not found", i >= 0)
        var depth = 0; var j = s.indexOf('{', i)
        val start = j
        while (j < s.length) { if (s[j] == '{') depth++ else if (s[j] == '}' && --depth == 0) break; j++ }
        return s.substring(start, j + 1)
    }

    @Test fun everyEngineClaimsTheSlotBeforeItBuildsADecoder() {
        for (f in listOf("ExoEngine.kt", "VlcEngine.kt")) {
            val c = code(f)
            val init = body(c, "init {")
            assertTrue("$f: init must claim VideoSlot first", init.trimStart('{', ' ', '\n').startsWith("VideoSlot.claim(this)"))
            val rel = body(c, "override fun release()")
            assertTrue("$f: release must be idempotent", rel.contains("if (released) return"))
            assertTrue("$f: release must drop the slot", rel.contains("VideoSlot.drop(this)"))
        }
    }

    @Test fun aFinishingPlayerReleasesItsEngineInOnPause() {
        val pause = body(code("PlayerActivity.kt"), "override fun onPause()")
        assertTrue(pause.contains("isFinishing"))
        assertTrue("onPause must release the engine of a finishing player", pause.contains("engine?.release()"))
        // the progress is saved before the engine goes away (onStop would find no engine)
        assertTrue(pause.indexOf("save()") in 0 until pause.indexOf("engine?.release()"))
    }

    @Test fun engineObjectsAreBuiltOnlyByThePlayerActivity() {
        // a second place that builds an engine would bypass the one-owner order the activity relies on
        val users = src.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { Regex("""\b(ExoEngine|VlcEngine)\(""").containsMatchIn(code(it.relativeTo(src).path)) }
            .map { it.name }.filter { it != "ExoEngine.kt" && it != "VlcEngine.kt" }.toSet()
        assertEquals(setOf("PlayerActivity.kt"), users)
    }

    @Test fun noPathThatMakesTheComposerPickTheGpu() {
        val bad = mapOf(
            "TextureView" to "video through a texture is drawn by the GPU, never on the video plane",
            "setZOrderOnTop" to "a SurfaceView above the window is a second window layer",
            "FLAG_SECURE" to "a secure window changes how the layer is composed",
            "setSecure" to "a secure surface changes how the layer is composed",
            "FLAG_BLUR_BEHIND" to "a blur region makes the composer draw the video on the GPU",
            "setBackgroundBlurRadius" to "a blur region makes the composer draw the video on the GPU",
            "setBlurBehindRadius" to "a blur region makes the composer draw the video on the GPU",
            "RenderEffect" to "an effect on a view over the video needs GPU composition of the layers below",
        )
        val hits = ArrayList<String>()
        src.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val c = code(f.relativeTo(src).path)
            for ((k, why) in bad) if (Regex("\\b$k\\b").containsMatchIn(c)) hits += "${f.name}: $k ($why)"
        }
        assertTrue(hits.joinToString("\n"), hits.isEmpty())
    }

    @Test fun theVideoIsASurfaceViewOfThePlayerView() {
        // PlayerView's default surface type is a SurfaceView; a layout attribute or a call must not change it
        val layouts = File("src/main/res").walkTopDown().filter { it.isFile && it.extension == "xml" }
            .filter { Regex("""surface_type\s*=\s*"(texture_view|spherical_gl_surface_view|video_decoder_gl_surface_view)"""").containsMatchIn(it.readText()) }
            .map { it.name }.toList()
        assertTrue(layouts.toString(), layouts.isEmpty())
        assertTrue(code("ExoEngine.kt").contains("PlayerView(ctx)"))
    }

    @Test fun theDecoderStartsOnlyOnceTheVideoSurfaceExists() {
        // MStar decoders bind the video plane only to the surface they are configured with; Media3 configures a
        // placeholder surface when the player is prepared before the SurfaceView has one (docs/video-plane.md)
        val c = code("ExoEngine.kt")
        assertEquals("the only prepare() is the one behind the gate", 1, Regex("""\bplayer\.prepare\(\)""").findAll(c).count())
        val open = body(c, "override fun open(uri: Uri")
        assertTrue("prepare() must sit inside gate.open", open.indexOf("gate.open(") in 0 until open.indexOf("player.prepare()"))
        assertTrue("the SurfaceView callback must release the gate", c.contains("gate.surfaceCreated()"))
        val rel = body(c, "override fun release()")
        assertTrue("release must cancel a waiting start", rel.contains("gate.cancel()"))
    }
}
