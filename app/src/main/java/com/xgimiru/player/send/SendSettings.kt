package com.xgimiru.player.send

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import com.xgimiru.player.R
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import com.xgimiru.player.ui.Str

/** Разрешённые браузеры в настройках приложения (prefs "send", поле devices: JSON-массив). */
class PrefsTokenStore(ctx: Context) : TokenStore {
    private val prefs = ctx.applicationContext.getSharedPreferences("send", Context.MODE_PRIVATE)

    @Synchronized
    override fun list(): List<Device> = runCatching {
        val arr = JSONArray(prefs.getString("devices", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val h = o.optString("hash").takeIf { it.length == 64 } ?: return@mapNotNull null
            Device(h, o.optString("client").ifEmpty { Str.s(R.string.send_browser) }, o.optLong("created"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    override fun add(d: Device) = save(list().filter { it.hash != d.hash } + d)

    @Synchronized
    override fun remove(hash: String) = save(list().filter { it.hash != hash })

    private fun save(all: List<Device>) {
        val arr = JSONArray()
        for (d in all) arr.put(JSONObject().put("hash", d.hash).put("client", d.client).put("created", d.created))
        prefs.edit().putString("devices", arr.toString()).apply()
    }
}

/** The receiver for browsers (on or off) and the browsers allowed to send videos, for the Casting page. */
object SendSettings {

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("send", Context.MODE_PRIVATE)

    /** Off until the user turns it on (2.0.3: nothing listens on the network by default). */
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", com.xgimiru.player.Receivers.SEND_DEFAULT)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("enabled", on).apply()
        com.xgimiru.player.dlna.DlnaService.sync(ctx)
    }

    fun devices(ctx: Context): List<Device> = PrefsTokenStore(ctx).list().sortedByDescending { it.created }

    fun connected(d: Device): String =
        Str.s(R.string.send_connected_on, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(d.created)))

    /** Asks, then removes the browser; [done] redraws the page. */
    fun confirmRemove(a: Activity, d: Device, done: () -> Unit) {
        AlertDialog.Builder(a, com.xgimiru.player.ui.Ui.dialogTheme())
            .setTitle(Str.s(R.string.send_remove, d.client))
            .setMessage(Str.s(R.string.send_this_browser_will_need_a))
            .setPositiveButton(Str.s(R.string.remove)) { _, _ -> PrefsTokenStore(a).remove(d.hash); done() }
            .setNegativeButton(Str.s(R.string.cancel), null)
            .show()
    }

    /** No browser yet: how to add one. */
    fun explain(a: Activity) {
        AlertDialog.Builder(a, com.xgimiru.player.ui.Ui.dialogTheme())
            .setTitle(Str.s(R.string.send_from_a_browser))
            .setMessage(Str.s(R.string.send_nobody_yet_press_the_send))
            .setPositiveButton(Str.s(R.string.send_ok), null)
            .show()
    }
}
