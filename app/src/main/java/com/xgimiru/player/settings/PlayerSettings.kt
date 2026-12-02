package com.xgimiru.player.settings

import com.xgimiru.player.R
import com.xgimiru.player.ui.Str
import com.xgimiru.player.media.Badges
import java.util.Locale

/** Storage behind the player settings: SharedPreferences on the device, a map in tests. */
interface Store {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

class MapStore(val map: MutableMap<String, String> = HashMap()) : Store {
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}

enum class Section(private val res: Int) {
    VIDEO(R.string.video),
    AUDIO(R.string.audio),
    SUBTITLES(R.string.subtitles),
    INTERFACE(R.string.settings_interface),
    ;

    val title: String get() = Str.s(res)
}

/** One value of a choice: its text from the resources ([res]), a text that reads the same in every language ([plain]), or the value itself. */
class Option(val value: String, private val res: Int = 0, private val plain: String? = null, private val text: (() -> String)? = null) {
    val label: String get() = when {
        res != 0 -> Str.s(res)
        text != null -> text.invoke()
        else -> plain ?: value
    }
}

/** One row of the settings screen. [shownIf] hides rows that make no sense now (formats without passthrough). */
sealed class Setting(val key: String, val section: Section, private val titleRes: Int, val shownIf: ((Settings) -> Boolean)?) {
    val title: String get() = Str.s(titleRes)
}

class Choice(key: String, section: Section, title: Int, val options: List<Option>, val default: String,
             shownIf: ((Settings) -> Boolean)? = null) : Setting(key, section, title, shownIf) {
    init { require(options.any { it.value == default }) { "default of $key is not an option" } }
    fun option(value: String) = options.first { it.value == value }
}

class Toggle(key: String, section: Section, title: Int, val default: Boolean,
             shownIf: ((Settings) -> Boolean)? = null) : Setting(key, section, title, shownIf)

/** A number changed with Left / Right. [unit] "ms" or "s100" (shown in seconds, stored in ms). */
class Stepper(key: String, section: Section, title: Int, val min: Int, val max: Int, val step: Int,
              val default: Int, val unit: String, shownIf: ((Settings) -> Boolean)? = null) : Setting(key, section, title, shownIf) {
    fun clamp(v: Int) = (v.coerceIn(min, max) - min) / step * step + min
}

/**
 * Every player setting, Kodi style (Videos > Playback, Subtitles, Audio, Player > Videos), limited to what
 * Media3 can really do: Media3 is always the engine, so there is no engine choice and no libVLC-only row
 * (deinterlacing: the hardware decoder does it, the libVLC fallback deinterlaces by itself). Keys of Lumen Play 1.3 (tunneling, doviHdr, scaleMode) stay the same so a
 * user keeps his choice.
 */
object K {
    private val LANGS = listOf(
        "ru", "en", "uk", "kk", "de", "fr", "es", "it", "pt", "pl", "tr", "ja", "ko", "zh",
    ).map { c -> Option(c, text = { Badges.langName(c).replaceFirstChar { it.titlecase(Locale.getDefault()) } }) }
    private val V = Section.VIDEO
    private val A = Section.AUDIO
    private val S = Section.SUBTITLES
    private val I = Section.INTERFACE
    private fun ptOn(s: Settings) = s.bool(PASSTHROUGH)

    // ── Video ──
    val DECODER = Choice("decoder", V, R.string.set_decoder, listOf(
        Option("auto", R.string.set_decoder_auto),
        Option("hw", R.string.set_decoder_hw),
        Option("sw", R.string.set_decoder_sw)), "auto")
    val TUNNELING = Toggle("tunneling", V, R.string.set_tunneling, false)
    val DV5 = Choice("doviHdr", V, R.string.set_dovi_hdr, listOf(
        Option("false", R.string.set_dovi_hdr_false),
        Option("true", R.string.set_dovi_hdr_true)), "false")
    val SCALE = Choice("scaleMode", V, R.string.set_scale_mode, listOf(
        Option("0", R.string.set_scale_mode_0), Option("1", R.string.set_scale_mode_1),
        Option("2", R.string.set_scale_mode_2)), "0")
    val ASPECT = Choice("aspect", V, R.string.set_aspect, listOf(
        Option("auto", R.string.set_aspect_auto), Option("16:9"), Option("4:3"),
        Option("21:9"), Option("1.85", R.string.set_aspect_1_85), Option("2.35", R.string.set_aspect_2_35)), "auto")
    val RESUME = Choice("resume", V, R.string.set_resume, listOf(
        Option("resume", R.string.set_resume_resume), Option("ask", R.string.set_resume_ask), Option("start", R.string.set_resume_start)), "resume")
    val SEEK_STEP = Choice("seekStep", V, R.string.set_seek_step, listOf(
        Option("5", R.string.set_seek_step_5), Option("10", R.string.set_seek_step_10), Option("15", R.string.set_seek_step_15), Option("20", R.string.set_seek_step_20),
        Option("30", R.string.set_seek_step_30), Option("60", R.string.set_seek_step_60)), "10")
    val SEEK_ACCEL = Toggle("seekAccel", V, R.string.set_seek_accel, true)
    val BIG_STEP = Choice("bigStep", V, R.string.set_big_step, listOf(
        Option("60", R.string.set_big_step_60), Option("300", R.string.set_big_step_300), Option("600", R.string.set_big_step_600)), "300")
    val SPEED = Choice("speedStart", V, R.string.set_speed_start, listOf(
        Option("normal", R.string.set_speed_start_normal), Option("last", R.string.set_speed_start_last)), "normal")
    val AUTO_NEXT = Toggle("autoNext", V, R.string.set_auto_next, true)

    // ── Audio ──
    val AUDIO_LANG = Choice("audioLang", A, R.string.set_audio_lang,
        listOf(Option("system", R.string.set_audio_lang_system), Option("original", R.string.set_audio_lang_original)) + LANGS, "system")
    val PASSTHROUGH = Toggle("passthrough", A, R.string.set_passthrough, true)
    val PT_AC3 = Toggle("ptAc3", A, R.string.set_pt_ac3, true, ::ptOn)
    val PT_EAC3 = Toggle("ptEac3", A, R.string.set_pt_eac3, true, ::ptOn)
    val PT_ATMOS = Toggle("ptAtmos", A, R.string.set_pt_atmos, true, ::ptOn)
    val PT_TRUEHD = Toggle("ptTrueHd", A, R.string.set_pt_true_hd, true, ::ptOn)
    val PT_DTS = Toggle("ptDts", A, R.string.set_pt_dts, true, ::ptOn)
    val PT_DTSHD = Toggle("ptDtsHd", A, R.string.set_pt_dts_hd, true, ::ptOn)
    val DOWNMIX = Toggle("downmix", A, R.string.set_downmix, false)
    val AUDIO_DELAY = Stepper("audioDelay", A, R.string.set_audio_delay, -2000, 2000, 25, 0, "ms")
    val BOOST = Choice("boost", A, R.string.set_boost, listOf(
        Option("0", R.string.set_boost_0), Option("3", R.string.set_boost_3), Option("6", R.string.set_boost_6),
        Option("9", R.string.set_boost_9), Option("12", R.string.set_boost_12)), "0")
    val NIGHT = Toggle("night", A, R.string.set_night, false)

    // ── Subtitles ──
    val SUB_LANG = Choice("subLang", S, R.string.set_sub_lang,
        listOf(Option("file", R.string.set_sub_lang_file), Option("forced", R.string.set_sub_lang_forced),
            Option("off", R.string.set_sub_lang_off), Option("system", R.string.set_sub_lang_system)) + LANGS, "file")
    val SUB_LANG2 = Choice("subLang2", S, R.string.set_sub_lang2,
        listOf(Option("none", R.string.set_sub_lang2_none)) + LANGS, "none") { it.string(SUB_LANG) !in setOf("file", "forced", "off") }
    val SUB_AUTO = Toggle("subAuto", S, R.string.set_sub_auto, true)
    val SUB_ENCODING = Choice("subEncoding", S, R.string.set_sub_encoding, listOf(
        Option("auto", R.string.set_sub_encoding_auto), Option("UTF-8"), Option("windows-1251", R.string.set_sub_encoding_windows_1251),
        Option("KOI8-R", R.string.set_sub_encoding_koi8_r), Option("IBM866", R.string.set_sub_encoding_ibm866),
        Option("windows-1252", R.string.set_sub_encoding_windows_1252),
        Option("windows-1250", R.string.set_sub_encoding_windows_1250),
        Option("windows-1253", R.string.set_sub_encoding_windows_1253),
        Option("windows-1254", R.string.set_sub_encoding_windows_1254),
        Option("windows-1255", R.string.set_sub_encoding_windows_1255),
        Option("windows-1256", R.string.set_sub_encoding_windows_1256),
        Option("GB18030", R.string.set_sub_encoding_gb18030),
        Option("Big5", R.string.set_sub_encoding_big5),
        Option("Shift_JIS", R.string.set_sub_encoding_shift_jis),
        Option("EUC-KR", R.string.set_sub_encoding_euc_kr)), "auto")
    val SUB_SIZE = Choice("subSize", S, R.string.set_sub_size, listOf(
        Option("70", R.string.set_sub_size_70), Option("85", R.string.set_sub_size_85), Option("100", R.string.set_sub_size_100),
        Option("115", R.string.set_sub_size_115), Option("135", R.string.set_sub_size_135), Option("160", R.string.set_sub_size_160)), "115")
    val SUB_COLOR = Choice("subColor", S, R.string.set_sub_color, listOf(
        Option("white", R.string.set_sub_color_white), Option("yellow", R.string.set_sub_color_yellow), Option("grey", R.string.set_sub_color_grey),
        Option("cyan", R.string.set_sub_color_cyan), Option("green", R.string.set_sub_color_green)), "white")
    val SUB_BACK = Choice("subBack", S, R.string.set_sub_back, listOf(
        Option("none", R.string.set_sub_back_none), Option("half", R.string.set_sub_back_half), Option("solid", R.string.set_sub_back_solid)), "none")
    val SUB_EDGE = Choice("subEdge", S, R.string.set_sub_edge, listOf(
        Option("outline", R.string.set_sub_edge_outline), Option("shadow", R.string.set_sub_edge_shadow), Option("raised", R.string.set_sub_edge_raised),
        Option("none", R.string.set_sub_edge_none)), "outline")
    val SUB_BOLD = Toggle("subBold", S, R.string.set_sub_bold, true)
    val SUB_POSITION = Choice("subPosition", S, R.string.set_sub_position, listOf(
        Option("2", plain = "2 %"), Option("4", plain = "4 %"), Option("6", plain = "6 %"), Option("8", plain = "8 %"), Option("10", plain = "10 %"),
        Option("15", plain = "15 %"), Option("20", plain = "20 %")), "6")
    val SUB_DELAY = Stepper("subDelay", S, R.string.set_sub_delay, -10000, 10000, 100, 0, "s100")
    val SUB_STYLES = Toggle("subStyles", S, R.string.set_sub_styles, false)

    // ── Interface ──
    val OSD_TIMEOUT = Choice("osdTimeout", I, R.string.set_osd_timeout, listOf(
        Option("2000", R.string.set_osd_timeout_2000), Option("3500", R.string.set_osd_timeout_3500), Option("5000", R.string.set_osd_timeout_5000),
        Option("8000", R.string.set_osd_timeout_8000), Option("15000", R.string.set_osd_timeout_15000)), "3500")
    val INFO = Toggle("infoChips", I, R.string.set_info_chips, true)
    val CLOCK = Toggle("osdClock", I, R.string.set_osd_clock, true)
    val KEY_OK = Choice("keyOk", I, R.string.set_key_ok, listOf(
        Option("pause", R.string.set_key_ok_pause), Option("menu", R.string.set_key_ok_menu)), "pause")
    /** Dark by default: films are watched in the dark, and the player must not look like the light Home. */
    val THEME = Choice("theme", I, R.string.set_theme, listOf(
        Option("dark", R.string.set_theme_dark), Option("light", R.string.set_theme_light)), "dark")
    val KEY_UPDOWN = Choice("keyUpDown", I, R.string.set_key_up_down, listOf(
        Option("menu", R.string.set_key_up_down_menu),
        Option("seek", R.string.set_key_up_down_seek)), "menu")

    val ALL: List<Setting> = listOf(
        DECODER, TUNNELING, DV5, SCALE, ASPECT, RESUME, SEEK_STEP, SEEK_ACCEL, BIG_STEP, SPEED, AUTO_NEXT,
        AUDIO_LANG, PASSTHROUGH, PT_AC3, PT_EAC3, PT_ATMOS, PT_TRUEHD, PT_DTS, PT_DTSHD, DOWNMIX, AUDIO_DELAY, BOOST, NIGHT,
        SUB_LANG, SUB_LANG2, SUB_AUTO, SUB_ENCODING, SUB_SIZE, SUB_COLOR, SUB_BACK, SUB_EDGE, SUB_BOLD, SUB_POSITION, SUB_DELAY, SUB_STYLES,
        THEME, OSD_TIMEOUT, INFO, CLOCK, KEY_OK, KEY_UPDOWN,
    )

    fun of(section: Section) = ALL.filter { it.section == section }
}

/** Typed view of the stored values. Unknown or broken values read as the default, never as a crash. */
class Settings(private val store: Store) {
    fun string(c: Choice): String = store.get(c.key)?.takeIf { v -> c.options.any { it.value == v } } ?: c.default
    fun bool(t: Toggle): Boolean = when (store.get(t.key)) { "true" -> true; "false" -> false; else -> t.default }
    fun int(s: Stepper): Int = store.get(s.key)?.toIntOrNull()?.let(s::clamp) ?: s.default

    fun set(c: Choice, v: String) { require(c.options.any { it.value == v }) { "$v is not an option of ${c.key}" }; store.put(c.key, v) }
    fun set(t: Toggle, v: Boolean) = store.put(t.key, v.toString())
    fun set(s: Stepper, v: Int) = store.put(s.key, s.clamp(v).toString())

    /** The stored text of a setting, null when nothing is stored. */
    fun raw(x: Setting): String? = store.get(x.key)

    fun visible(x: Setting) = x.shownIf?.invoke(this) ?: true
    fun reset() = K.ALL.forEach { store.put(it.key, null) }

    /** Text of the current value for the row. */
    fun label(x: Setting): String = when (x) {
        is Choice -> x.option(string(x)).label
        is Toggle -> Str.s(if (bool(x)) R.string.set_on else R.string.set_off)
        is Stepper -> stepLabel(x, int(x))
    }

    // typed shortcuts used by the player
    val seekStepMs get() = string(K.SEEK_STEP).toLong() * 1000
    val bigStepMs get() = string(K.BIG_STEP).toLong() * 1000
    val osdTimeoutMs get() = string(K.OSD_TIMEOUT).toLong()
    val scale get() = string(K.SCALE).toInt()
    val subSize get() = string(K.SUB_SIZE).toInt()
    val subPosition get() = string(K.SUB_POSITION).toInt()
    val boostDb get() = string(K.BOOST).toInt()
    /** Forced aspect as width / height, null = from the file. */
    val aspect: Float? get() = aspectOf(string(K.ASPECT))

    companion object {
        fun aspectOf(a: String): Float? = when {
            a == "auto" -> null
            ':' in a -> a.substringBefore(':').toFloat() / a.substringAfter(':').toFloat()
            else -> a.toFloatOrNull()
        }

        /** "+1.5 s", "\u221225 ms" (a minus sign, the decimal mark of the interface language). */
        fun stepLabel(s: Stepper, v: Int): String {
            val sign = if (v > 0) "+" else if (v < 0) "\u2212" else ""
            val a = kotlin.math.abs(v)
            return sign + if (s.unit == "s100") Str.s(R.string.set_step_seconds, a / 1000.0) else Str.s(R.string.set_step_ms, a)
        }
    }
}

/**
 * Which compressed formats go to the receiver untouched. Media3 asks the audio sink per format: a format
 * switched off here is decoded to PCM instead (MediaCodec or FFmpeg).
 */
object Passthrough {
    private val KEYS = mapOf(
        "audio/ac3" to K.PT_AC3, "audio/eac3" to K.PT_EAC3, "audio/eac3-joc" to K.PT_ATMOS,
        "audio/true-hd" to K.PT_TRUEHD, "audio/vnd.dts" to K.PT_DTS, "audio/vnd.dts.hd" to K.PT_DTSHD,
        "audio/vnd.dts.uhd;profile=p2" to K.PT_DTSHD, "audio/ac4" to null,
    )

    fun isCompressed(mime: String?) = mime != null && mime in KEYS

    fun allowed(mime: String?, s: Settings): Boolean {
        if (!isCompressed(mime)) return true
        if (!s.bool(K.PASSTHROUGH)) return false
        return KEYS[mime]?.let(s::bool) ?: true
    }
}

/**
 * Auto frame rate switching is not part of the basic player. The hook stays so a module can switch it on;
 * nothing in the app sets it and there is no menu row.
 */
object FrameRateHook {
    @Volatile var enabled: (() -> Boolean)? = null
    fun active() = enabled?.invoke() == true
}
