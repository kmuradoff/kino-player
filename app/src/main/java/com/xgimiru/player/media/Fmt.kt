package com.xgimiru.player.media

import com.xgimiru.player.R
import com.xgimiru.player.ui.Str
import java.util.Calendar
import java.util.Locale

/** Numbers and dates the way the screens print them, in the interface language ([Str]). Pure code, host tested. */
object Fmt {
    /** "58.4 GB", "940 MB". */
    fun size(bytes: Long): String {
        val gb = bytes / 1073741824.0
        val mb = bytes / 1048576.0
        return when {
            gb >= 1 -> Str.s(R.string.fmt_size_gb, gb)
            mb >= 1 -> Str.s(R.string.fmt_size_mb, Math.round(mb))
            else -> Str.s(R.string.fmt_size_kb, maxOf(1L, bytes / 1024))
        }
    }

    /** "12 of 58 GB free". */
    fun free(free: Long, total: Long): String {
        val f = Math.round(free / 1073741824.0); val t = Math.round(total / 1073741824.0)
        return if (t >= 1) Str.s(R.string.fmt_free_gb, f, t) else Str.s(R.string.fmt_free_mb, free / 1048576, total / 1048576)
    }

    /** "2 h 07 min", "47 min". */
    fun duration(ms: Long): String {
        val min = Math.round(ms / 60000.0).toInt()
        val h = min / 60; val m = min % 60
        return if (h > 0) Str.s(R.string.fmt_duration_hm, h, m) else Str.s(R.string.fmt_duration_m, m)
    }

    /** "3 files" (Russian has three forms: one, few, many). */
    fun files(n: Int) = Str.p(R.plurals.fmt_files, n, n)

    /** "7 items". */
    fun objects(n: Int) = Str.p(R.plurals.fmt_objects, n, n)

    /** "Today, 21:40", "Yesterday, 23:10", "Monday" (this week), "November 12". */
    fun whenWatched(at: Long, now: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val days = Math.floorDiv(today.timeInMillis - startOfDay(at) + 3_600_000L, 86_400_000L)
        val hm = "%d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return when {
            at >= today.timeInMillis -> Str.s(R.string.fmt_today, hm)
            days <= 1 -> Str.s(R.string.fmt_yesterday, hm)
            days < 7 -> Str.a(R.array.fmt_weekdays)[c.get(Calendar.DAY_OF_WEEK) - 1]
            else -> Str.s(R.string.fmt_day_month, c.get(Calendar.DAY_OF_MONTH), Str.a(R.array.fmt_months)[c.get(Calendar.MONTH)])
        }
    }

    private fun startOfDay(t: Long) = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Natural order: "Episode 2" before "Episode 10", folders first. */
    fun natural(a: String, b: String): Int {
        val ra = Regex("\\d+|\\D+").findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val rb = Regex("\\d+|\\D+").findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]; val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) compareValues(x.trimStart('0').length, y.trimStart('0').length)
                .takeIf { it != 0 } ?: x.trimStart('0').compareTo(y.trimStart('0')) else x.compareTo(y)
            if (c != 0) return c
        }
        return ra.size - rb.size
    }
}
