package com.xgimiru.player

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.provider.OpenableColumns
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.util.UnstableApi
import com.xgimiru.player.files.FolderPane
import com.xgimiru.player.media.Fmt
import com.xgimiru.player.settings.playerSettings
import com.xgimiru.player.torrent.TorrentFiles
import com.xgimiru.player.torrent.TorrentSource
import com.xgimiru.player.ui.Nav
import com.xgimiru.player.ui.Rail
import com.xgimiru.player.ui.Ui
import com.xgimiru.player.ui.emptyState
import org.json.JSONObject
import java.util.concurrent.Executors
import com.xgimiru.player.ui.Str

/**
 * Opens a magnet link or a .torrent file in the built-in TorrServer. The left column tells what the torrent is
 * and how it loads, the right side is the same table as a folder of a stick: the videos of the torrent with
 * their folders. One video plays at once.
 */
@UnstableApi
class TorrentActivity : Activity(), Nav {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var alive = true
    private val who get() = "torrent@" + System.identityHashCode(this)
    private val p = { v: Number -> Ui.px(this, v) }

    private lateinit var content: FrameLayout
    private lateinit var heading: android.widget.TextView
    private lateinit var facts: LinearLayout
    private var pane: FolderPane? = null
    private var base: String? = null
    private var hash: String? = null
    private var files: TorrentFiles? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        window.setBackgroundDrawable(Ui.field())
        val root = FrameLayout(this)
        content = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        root.addView(content, Ui.frame(-1, -1).apply { leftMargin = p(432) })
        root.addView(side(), Ui.frame(p(432), -1))
        setContentView(root)

        val uri = intent.data ?: run { finish(); return }
        heading.text = TorrentFiles.magnetName(uri.toString()) ?: displayName(uri)?.removeSuffix(".torrent") ?: Str.s(R.string.torrent)
        loading(Str.s(R.string.torrent_starting_torrserver))
        if (!TorrEngine.isAvailable(this)) {
            fail(Str.s(R.string.torrent_this_lumen_play_build_has))
            return
        }
        io.execute { load(uri) }
    }

    /** The left column: brand, what the torrent is, how it loads. */
    private fun side(): View = FrameLayout(this).apply {
        setBackgroundColor(Ui.RAIL)
        addView(Rail.brand(this@TorrentActivity), Ui.frame(-1, p(52)).apply { leftMargin = p(36); rightMargin = p(28); topMargin = p(52) })
        val col = LinearLayout(this@TorrentActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(p(16), 0, 0, 0) }
        col.addView(Ui.t(this@TorrentActivity, 17, 650, Ui.T3, spacing = 2.4f).apply { text = Str.s(R.string.torrent_torrent) })
        heading = Ui.t(this@TorrentActivity, 34, 680, Ui.T1, 4, spacing = -.5f).apply { setLineSpacing(0f, 1.12f) }
        col.addView(heading, Ui.linear(-1, -2).apply { topMargin = p(16) })
        facts = LinearLayout(this@TorrentActivity).apply { orientation = LinearLayout.VERTICAL }
        col.addView(facts, Ui.linear(-1, -2).apply { topMargin = p(30) })
        addView(col, Ui.frame(-1, -2).apply { leftMargin = p(36); rightMargin = p(28); topMargin = p(150) })
    }

    private fun fact(k: String, v: String) {
        facts.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Ui.t(this@TorrentActivity, 21, 450, Ui.T3).apply { text = k }, Ui.linear(p(130), -2))
            addView(Ui.t(this@TorrentActivity, 21, 450, Ui.T1, 2).apply { text = v }, Ui.linear(0, -2, 1f))
        }, Ui.linear(-1, -2).apply { if (facts.childCount > 0) topMargin = p(12) })
    }

    /** Videos, size, peers and speed of the torrent. */
    private fun showFacts(st: JSONObject?) {
        facts.removeAllViews()
        files?.let { f ->
            fact(Str.s(R.string.torrent_videos), f.videos.size.toString())
            f.videos.sumOf { it.length }.takeIf { it > 0 }?.let { fact(Str.s(R.string.size), Fmt.size(it)) }
        }
        if (st != null) {
            val peers = st.optInt("active_peers"); val seeds = st.optInt("connected_seeders")
            fact(Str.s(R.string.torrent_peers), if (seeds > 0) Str.s(R.string.torrent_seeding, peers, seeds) else "$peers")
            val speed = st.optDouble("download_speed", 0.0)
            if (speed > 0) fact(Str.s(R.string.speed), Str.s(R.string.torrent_speed_mbs, speed / 1e6))
        }
    }

    private fun loading(text: String) {
        if (pane != null) return
        content.removeAllViews()
        content.addView(emptyState(this, Str.s(R.string.torrent_opening_the_torrent), text, null, null), Ui.at(this, 56, 150))
    }

    private fun fail(text: String) {
        pane = null
        content.removeAllViews()
        val v = emptyState(this, Str.s(R.string.torrent_the_torrent_did_not_open), text, Str.s(R.string.torrent_back)) { finish() }
        content.addView(v, Ui.at(this, 56, 150))
        v.post { v.getChildAt(v.childCount - 1)?.requestFocus() }
    }

    override fun onStart() {
        super.onStart()
        TorrService.hold(this, who)
        handler.post(tick)
    }

    override fun onRestart() {
        super.onRestart()
        pane?.onShow()      // back from the player: watched marks and progress
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(tick)
        TorrService.release(this, who)
    }

    override fun onDestroy() {
        alive = false
        io.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Peers and speed every 3 seconds while the screen is open. */
    private val tick = object : Runnable {
        override fun run() {
            val b = base; val h = hash
            if (b != null && h != null && files != null) io.execute {
                val st = runCatching { TorrApi.status(b, h) }.getOrNull()
                handler.post { if (alive && files != null) showFacts(st) }
            }
            handler.postDelayed(this, 3000)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && pane?.onBack() == true) return true
        return super.onKeyDown(keyCode, event)
    }

    // Nav: the torrent screen has no left list to open
    override fun open(place: String) {}
    override fun refreshRail() {}
    override fun focusRail() {}

    // ── In the background ──
    private fun say(text: String) = handler.post { if (alive) loading(text) }
    private fun failLater(text: String) { handler.post { if (alive) fail(text) } }

    private fun load(uri: Uri) {
        try {
            val b = TorrEngine.start(this)
            say(Str.s(R.string.torrent_adding_the_torrent))
            val added = when (uri.scheme?.lowercase()) {
                "magnet", "http", "https" -> TorrApi.add(b, uri.toString(), TorrentFiles.magnetName(uri.toString()))
                else -> TorrApi.upload(b, readTorrent(uri), displayName(uri) ?: "file.torrent")
            }
            val h = added.optString("hash").ifEmpty { return failLater(Str.s(R.string.torrent_torrserver_did_not_take_this)) }
            var st = added
            val started = System.currentTimeMillis()
            while (alive && TorrApi.files(st).isEmpty()) {
                if (st.optInt("stat") == 4) return failLater(Str.s(R.string.torrent_could_not_get_the_file))
                if (System.currentTimeMillis() - started > 180_000) return failLater(Str.s(R.string.torrent_the_file_list_did_not))
                val peers = st.optInt("active_peers").takeIf { it > 0 } ?: st.optInt("total_peers")
                say(Str.s(R.string.torrent_getting_the_file_list) + if (peers > 0) Str.s(R.string.torrent_peers_line, peers) else "")
                Thread.sleep(1000)
                st = TorrApi.status(b, h)
            }
            if (!alive) return
            val title = st.optString("title").ifBlank { st.optString("name") }.ifBlank { null }
            val tree = TorrentFiles(TorrApi.files(st))
            handler.post { if (alive) show(b, h, title, tree, st) }
        } catch (e: InterruptedException) {
            // the screen was closed
        } catch (t: Throwable) {
            failLater(Str.s(R.string.torrent_could_not_open, t.message ?: t.toString()))
        }
    }

    private fun readTorrent(uri: Uri): ByteArray {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException(Str.s(R.string.torrent_the_file_cannot_be_read))
        if (!TorrentFiles.looksLikeTorrent(bytes)) throw IllegalStateException(Str.s(R.string.torrent_this_is_not_a_torrent))
        return bytes
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.takeIf { uri.scheme != "magnet" }

    // ── The videos ──
    private fun show(b: String, h: String, title: String?, tree: TorrentFiles, st: JSONObject) {
        base = b; hash = h; files = tree
        title?.let { heading.text = it }
        showFacts(st)
        if (tree.videos.isEmpty()) { fail(Str.s(R.string.torrent_there_is_no_video_in)); return }
        val source = TorrentSource(this, heading.text.toString(), b, h, tree) { Str.s(R.string.built_in_torrserver) }
        if (tree.videos.size == 1) {
            val v = tree.videos[0]
            val subs = tree.subsFor(v, SubPrep.langs(playerSettings())).map { Uri.parse(source.stream(it)) }
            val i = Intent(this, TorrentPlayerActivity::class.java).setData(Uri.parse(source.stream(v))).putExtra("title", heading.text.toString())
            if (subs.isNotEmpty()) i.putExtra("subs", subs.toTypedArray<Parcelable>())
            startActivity(i)
            finish()
            return
        }
        val fp = FolderPane(this, this, source, TorrentPlayerActivity::class.java)
        pane = fp
        content.removeAllViews()
        content.addView(fp.view, Ui.frame(-1, -1))
        fp.onShow()
        content.post { fp.focusFirst() }
    }
}
