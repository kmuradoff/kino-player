package com.xgimiru.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lumen Play speaks the user's language: every interface text lives in the resources, English in values/ (what every
 * language without its own folder gets), Russian in values-ru, both complete.
 *
 * Red when:
 *  - a string or char literal in the app's code holds Cyrillic (comments do not count). A literal that is data, not
 *    text on screen (words matched in file or chapter names), says so with "i18n-data: <why>" on its line or the line
 *    above;
 *  - a default resource, a layout, a drawable or the manifest holds Cyrillic, or a layout shows a fixed text;
 *  - values-ru misses a key of values/ or has one more, or a text's placeholders differ between the two.
 */
class I18nTest {
    private val main = File("src/main")
    private val cyr = Regex("[\\u0400-\\u04FF]")

    @Test fun codeHasNoFixedRussianText() {
        val bad = ArrayList<String>()
        main.resolve("java").walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
            val lines = f.readLines()
            for ((line, lit) in literals(f.readText())) {
                if (!cyr.containsMatchIn(lit)) continue
                val here = lines.getOrNull(line - 1).orEmpty()
                val above = lines.getOrNull(line - 2).orEmpty()
                if ("i18n-data:" in here || "i18n-data:" in above) continue
                bad += "${f.relativeTo(main)}:$line ${lit.take(60)}"
            }
        }
        assertTrue("Russian text in code, move it to res/values + values-ru:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun defaultResourcesAreEnglish() {
        val files = listOf(main.resolve("AndroidManifest.xml")) +
            main.resolve("res").listFiles().orEmpty().filter { it.isDirectory && (it.name == "values" || !it.name.startsWith("values")) }
                .flatMap { d -> d.listFiles().orEmpty().filter { it.extension == "xml" } }
        val bad = files.filter { cyr.containsMatchIn(it.readText()) }.map { it.relativeTo(main).path }
        assertTrue("Cyrillic in default resources: $bad", bad.isEmpty())
        val fixed = main.resolve("res/layout").listFiles().orEmpty().flatMap { f ->
            Regex("android:(text|hint|contentDescription)=\"([^\"@?][^\"]*)\"").findAll(f.readText())
                .filter { Regex("\\p{L}").containsMatchIn(it.groupValues[2]) }.map { "${f.name}: ${it.value}" }.toList()
        }
        assertTrue("layouts must take their texts from @string: $fixed", fixed.isEmpty())
    }

    @Test fun russianIsComplete() {
        val en = table(main.resolve("res/values/strings.xml"), skipUntranslatable = true)
        val ru = table(main.resolve("res/values-ru/strings.xml"), skipUntranslatable = false)
        assertEquals("values-ru keys", en.keys.sorted(), ru.keys.sorted())
        for ((k, v) in en) {
            if (k.startsWith("plural:")) assertEquals("count of $k", v, ru.getValue(k))
            else assertEquals("placeholders of $k", placeholders(v), placeholders(ru.getValue(k)))
            assertTrue("$k is empty", ru.getValue(k).isNotBlank())
        }
        val enArrays = arrays(main.resolve("res/values/strings.xml"))
        val ruArrays = arrays(main.resolve("res/values-ru/strings.xml"))
        assertEquals("string-arrays", enArrays.mapValues { it.value }, ruArrays.mapValues { it.value })
    }

    @Test fun theLintSeesALiteral() {
        // the scanner itself: a Russian literal is found, a comment and an escaped quote are not mistaken for one
        val src = "val a = \"Привет\" // комментарий\nval b = \"say \\\"hi\\\"\" + 'ж'\n/* блок */ val c = \"\"\"сырой\"\"\""
        val found = literals(src).filter { cyr.containsMatchIn(it.second) }.map { it.first }
        assertEquals(listOf(1, 2, 3), found)
    }

    /** (line, literal) of every string and char literal; comments skipped, templates kept inside their literal. */
    private fun literals(t: String): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var i = 0; var line = 1
        while (i < t.length) {
            when {
                t.startsWith("//", i) -> { i = t.indexOf('\n', i).let { if (it < 0) t.length else it } }
                t.startsWith("/*", i) -> { val j = t.indexOf("*/", i + 2).let { if (it < 0) t.length else it + 2 }; line += t.substring(i, j).count { it == '\n' }; i = j }
                t.startsWith("\"\"\"", i) -> { val j = t.indexOf("\"\"\"", i + 3).let { if (it < 0) t.length else it + 3 }; out += line to t.substring(i, j); line += t.substring(i, j).count { it == '\n' }; i = j }
                t[i] == '"' || t[i] == '\'' -> {
                    val q = t[i]; var j = i + 1
                    while (j < t.length && t[j] != q && t[j] != '\n') {
                        if (t[j] == '\\') j++
                        else if (q == '"' && t.startsWith("\${", j)) { var d = 0; while (j < t.length) { if (t[j] == '{') d++; if (t[j] == '}' && --d == 0) break; j++ } }
                        j++
                    }
                    out += line to t.substring(i, minOf(j + 1, t.length)); i = j + 1
                }
                else -> { if (t[i] == '\n') line++; i++ }
            }
        }
        return out
    }

    private fun placeholders(s: String) = Regex("%(\\d+)\\$([-#+ 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z])").findAll(s).map { it.value }.sorted().toList()

    private fun elements(f: File): List<Element> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    private fun table(f: File, skipUntranslatable: Boolean): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for (e in elements(f)) {
            if (skipUntranslatable && e.getAttribute("translatable") == "false") continue
            when (e.tagName) {
                "string" -> m[e.getAttribute("name")] = e.textContent
                "plurals" -> {
                    // the forms differ per language (Russian has three), the count they print does not
                    val items = e.getElementsByTagName("item")
                    m["plural:" + e.getAttribute("name")] = (0 until items.length)
                        .flatMap { Regex("%\\d*\\$?[a-z]").findAll((items.item(it) as Element).textContent).map { r -> r.value }.toList() }
                        .toSortedSet().joinToString(" ")
                }
            }
        }
        return m
    }

    private fun arrays(f: File): Map<String, Int> =
        elements(f).filter { it.tagName == "string-array" }.associate { it.getAttribute("name") to it.getElementsByTagName("item").length }
}
