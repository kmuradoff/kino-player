package com.xgimiru.player.ui

import com.xgimiru.player.R
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Host tests read the interface texts from the app's own strings.xml files, the way Android does: values/ (English)
 * with values-<lang> over it, Android's escapes, positional formatting in that language, plural forms per language.
 */
object TestStr {
    private class Table(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>, val arrays: Map<String, List<String>>)

    private val RES = File("src/main/res")

    fun use(lang: String) {
        val locale = if (lang == "en") Locale.ENGLISH else Locale(lang)
        Locale.setDefault(locale)
        val base = load(File(RES, "values/strings.xml"))
        val over = if (lang == "en") null else load(File(RES, "values-$lang/strings.xml"))
        val strings = base.strings + (over?.strings ?: emptyMap())
        val plurals = base.plurals + (over?.plurals ?: emptyMap())
        val arrays = base.arrays + (over?.arrays ?: emptyMap())
        val names = ids(R.string::class.java)
        val pluralNames = ids(R.plurals::class.java)
        val arrayNames = ids(R.array::class.java)
        Str.source = object : Str.Source {
            override fun get(id: Int, args: Array<out Any?>): String {
                val raw = strings[names[id] ?: error("no string id $id")] ?: error("no text for ${names[id]}")
                return if (args.isEmpty()) raw else String.format(locale, raw, *args)
            }

            override fun plural(id: Int, n: Int, args: Array<out Any?>): String {
                val forms = plurals[pluralNames[id] ?: error("no plural id $id")]!!
                val raw = forms[quantity(lang, n)] ?: forms.getValue("other")
                return if (args.isEmpty()) raw else String.format(locale, raw, *args)
            }

            override fun array(id: Int): Array<String> = arrays.getValue(arrayNames[id] ?: error("no array id $id")).toTypedArray()
        }
    }

    /** CLDR plural categories of the languages Lumen Play ships. */
    fun quantity(lang: String, n: Int): String = when (lang) {
        "ru" -> {
            val d = n % 10; val dd = n % 100
            when { d == 1 && dd != 11 -> "one"; d in 2..4 && dd !in 12..14 -> "few"; else -> "many" }
        }
        else -> if (n == 1) "one" else "other"
    }

    private fun ids(c: Class<*>): Map<Int, String> = c.fields.associate { it.getInt(null) to it.name }

    private fun load(f: File): Table {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
        val strings = HashMap<String, String>()
        val plurals = HashMap<String, Map<String, String>>()
        val arrays = HashMap<String, List<String>>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            val name = e.getAttribute("name")
            when (e.tagName) {
                "string" -> strings[name] = unescape(e.textContent)
                "plurals" -> plurals[name] = items(e).associate { it.getAttribute("quantity") to unescape(it.textContent) }
                "string-array" -> arrays[name] = items(e).map { unescape(it.textContent) }
            }
        }
        return Table(strings, plurals, arrays)
    }

    private fun items(e: Element): List<Element> {
        val l = e.getElementsByTagName("item")
        return (0 until l.length).map { l.item(it) as Element }
    }

    /** Android's string escapes: \n, \t, \', \", \\, \@ and \? at the start. */
    fun unescape(s: String): String {
        val b = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> b.append('\n')
                    't' -> b.append('\t')
                    else -> b.append(n)
                }
                i += 2
            } else {
                b.append(c); i++
            }
        }
        return b.toString()
    }
}
