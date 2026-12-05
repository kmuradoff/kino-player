package com.xgimiru.player.ui

import android.content.Context

/**
 * Every interface text of Lumen Play comes from the app's resources: English in values/ (the default for every
 * language without its own folder), Russian in values-ru. Code without a Context (formatting rules, engines, errors)
 * asks here; [LumenPlayApp] points it at the application at start, host tests point it at the XML files.
 */
object Str {
    /** Where the texts come from: the app's resources on the device, the strings.xml files in host tests. */
    interface Source {
        fun get(id: Int, args: Array<out Any?>): String
        fun plural(id: Int, n: Int, args: Array<out Any?>): String
        fun array(id: Int): Array<String>
    }

    @Volatile
    var source: Source? = null

    fun init(ctx: Context) {
        val app = ctx.applicationContext ?: ctx
        source = object : Source {
            override fun get(id: Int, args: Array<out Any?>) =
                if (args.isEmpty()) app.getString(id) else app.getString(id, *args)

            override fun plural(id: Int, n: Int, args: Array<out Any?>) =
                if (args.isEmpty()) app.resources.getQuantityString(id, n) else app.resources.getQuantityString(id, n, *args)

            override fun array(id: Int): Array<String> = app.resources.getStringArray(id)
        }
    }

    /** The text of [id], formatted with [args] in the current language. */
    fun s(id: Int, vararg args: Any?): String = src().get(id, args)

    /** The plural form of [id] for [n] (Russian has three), formatted with [args]. */
    fun p(id: Int, n: Int, vararg args: Any?): String = src().plural(id, n, args)

    /** A list of texts (month names, language names) of [id]. */
    fun a(id: Int): Array<String> = src().array(id)

    private fun src() = source ?: error("Str.init was not called")
}
