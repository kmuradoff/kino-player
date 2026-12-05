package com.xgimiru.player

import org.videolan.libvlc.interfaces.IMedia
import java.util.Locale
import com.xgimiru.player.ui.Str

/** Plain names of tracks and of the video format (data from libVLC), in the interface language. */
object Formats {
    fun language(code: String?): String? {
        if (code.isNullOrBlank() || code == "und") return null
        val ui = Locale.getDefault()
        val name = Locale.forLanguageTag(code.trim()).getDisplayLanguage(ui)
        if (name.isBlank() || name.equals(code, true)) return code.replaceFirstChar { it.titlecase(ui) }
        return name.replaceFirstChar { it.titlecase(ui) }
    }

    fun audio(t: IMedia.AudioTrack?, fallback: String): String {
        t ?: return clean(fallback)
        return listOfNotNull(
            language(t.language),
            t.description?.takeIf { it.isNotBlank() && !it.equals(language(t.language), true) },
            channels(t.channels),
            codec(t.codec),
        ).distinct().joinToString(" · ").ifBlank { clean(fallback) }
    }

    fun text(t: IMedia.SubtitleTrack?, fallback: String): String {
        t ?: return clean(fallback)
        return listOfNotNull(
            language(t.language),
            t.description?.takeIf { it.isNotBlank() && !it.equals(language(t.language), true) },
            codec(t.codec),
        ).distinct().joinToString(" · ").ifBlank { clean(fallback) }
    }

    /** "4K · HEVC", "1080p · AVC", "SD · MPEG-4" */
    fun video(t: IMedia.VideoTrack?): String? {
        t ?: return null
        val w = t.width; val h = t.height
        val res = when {
            w >= 3500 || h >= 2000 -> "4K"
            w >= 2400 || h >= 1400 -> "1440p"
            w >= 1800 || h >= 1000 -> "1080p"
            w >= 1200 || h >= 700 -> "720p"
            w > 0 -> "SD"
            else -> null
        }
        return listOfNotNull(res, codec(t.codec)).joinToString(" · ").ifBlank { null }
    }

    /** A VLC track name like "Track 1 - [English]" without its number (VLC names tracks in its own language). */
    private fun clean(s: String) = s.replace(TRACK_NO, "").trim('[', ']', ' ').ifBlank { s }

    private val TRACK_NO = Regex("^(Track|Дорожка)\\s*\\d+\\s*-?\\s*") // i18n-data: VLC's own Russian track names, never shown

    private fun channels(n: Int) = when (n) {
        0 -> null
        1 -> Str.s(R.string.track_mono)
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        else -> Str.s(R.string.track_channels, n)
    }

    fun codec(fourcc: String?): String? = when (fourcc?.trim()?.lowercase()) {
        null, "" -> null
        "a52", "ac3", "a52b" -> "AC3"
        "eac3" -> "E-AC3"
        "mlp", "trhd" -> "TrueHD"
        "dts", "dtsh", "dtse" -> "DTS"
        "mp4a", "aac" -> "AAC"
        "mpga", "mp3", "mpg3" -> "MP3"
        "opus" -> "Opus"
        "flac" -> "FLAC"
        "vorb" -> "Vorbis"
        "hevc", "h265" -> "HEVC"
        "h264", "avc1" -> "AVC"
        "av01" -> "AV1"
        "vp90", "vp9" -> "VP9"
        "mp4v", "xvid", "divx", "dx50" -> "MPEG-4"
        "mpgv", "mp2v" -> "MPEG-2"
        "subt" -> "SRT"
        "ssa", "ass" -> "ASS"
        "webv", "wvtt" -> "VTT"
        "pgs", "pgss" -> "PGS"
        "spu", "spu ", "dvds" -> "VobSub"
        else -> null
    }

    /** A title from the file name: "Stranger.Things.S04E05.1080p.mkv" -> "Stranger Things S04E05 1080p". */
    fun titleFromPath(path: String?): String {
        val name = path?.substringAfterLast('/')?.substringBeforeLast('.') ?: return Str.s(R.string.video)
        return runCatching { java.net.URLDecoder.decode(name.replace("+", "%2B"), "UTF-8") }.getOrDefault(name)
                        // "Дюна. Часть вторая" keeps its second part after a colon, dotted release names get spaces
            .let { if (' ' in it) it.replace(Regex("(\\p{L}{3,})\\. (?=\\p{Lu})"), "$1: ") else it }
            .replace('.', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifBlank { Str.s(R.string.video) }
    }
}
