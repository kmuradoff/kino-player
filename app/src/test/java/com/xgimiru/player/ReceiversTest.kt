package com.xgimiru.player

import com.xgimiru.player.send.SendProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Lumen Play 2.0.3: the receivers are off until the user turns them on, the receiver for browsers no longer takes a
 * port of the Lumen OS modules, and the app never updates itself (Lumen Store installs and updates it).
 */
class ReceiversTest {

    private fun src(rel: String): File = listOf(File(rel), File("app", rel)).first { it.exists() || it.parentFile?.exists() == true }

    @Test fun receiversAreOffByDefault() {
        assertFalse(Receivers.DLNA_DEFAULT)
        assertFalse(Receivers.SEND_DEFAULT)
        assertFalse(Receivers.serviceRuns(Receivers.DLNA_DEFAULT, Receivers.SEND_DEFAULT))
    }

    @Test fun theServiceRunsWhileOneReceiverIsOn() {
        assertTrue(Receivers.serviceRuns(dlna = true, send = false))
        assertTrue(Receivers.serviceRuns(dlna = false, send = true))
        assertTrue(Receivers.serviceRuns(dlna = true, send = true))
        assertFalse(Receivers.serviceRuns(dlna = false, send = false))
    }

    @Test fun theSendPortIsNoLumenOsListener() {
        // Lumen OS listeners (docs/architecture/NETWORK_LISTENERS.md of Lumen OS): the network API, the module web
        // pages 8761..8765, AirPlay 7000..7010, the phone remote, TorrServer's shared mode, adb, and our own DLNA port
        val taken = setOf(5555, 8070, 8090, 13145, 16750, 16751, 16752, 49595) + (7000..7010) + (8761..8765)
        assertFalse(SendProtocol.PORT in taken)
        assertEquals(8792, SendProtocol.PORT)
    }

    @Test fun theSettingsReadTheDefaults() {
        val dlna = src("src/main/java/com/xgimiru/player/dlna/DlnaSettings.kt").readText()
        val send = src("src/main/java/com/xgimiru/player/send/SendSettings.kt").readText()
        assertTrue(dlna.contains("getBoolean(\"enabled\", Receivers.DLNA_DEFAULT)"))
        assertTrue(send.contains("getBoolean(\"enabled\", com.xgimiru.player.Receivers.SEND_DEFAULT)"))
        val service = src("src/main/java/com/xgimiru/player/dlna/DlnaService.kt").readText()
        assertTrue("the service starts only for a receiver that is on", service.contains("Receivers.serviceRuns("))
        assertFalse("no receiver starts in onCreate unconditionally", service.contains("send = SendServer(applicationContext).also { it.start() }\n        applyDlna()"))
    }

    @Test fun noSelfUpdate() {
        val manifest = src("src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("REQUEST_INSTALL_PACKAGES"))
        assertFalse(manifest.contains("Updater"))
        assertFalse(src("src/main/java/com/xgimiru/player/Updater.kt").exists())
        val code = File(src("src/main/java/com/xgimiru/player/MainActivity.kt").parentFile, ".").walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }.joinToString("\n") { it.readText() }
        assertFalse(code.contains("kino-update.json"))
        assertFalse(code.contains("PackageInstaller"))
        assertFalse(code.contains("releases/latest"))
    }
}
