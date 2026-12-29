package app.vara.ui.common

import android.content.Context
import android.text.format.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object Fmt {
    private val zone get() = ZoneId.systemDefault()

    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun time(context: Context, ms: Long): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(Instant.ofEpochMilli(ms).atZone(zone))
    }

    fun dow(d: LocalDate, style: TextStyle = TextStyle.SHORT): String = d.dayOfWeek.getDisplayName(style, Locale.getDefault())
    fun month(m: Int, style: TextStyle = TextStyle.FULL): String = java.time.Month.of(m).getDisplayName(style, Locale.getDefault())

    /** Today, Yesterday, or "Mon, 28 Dec" (with the year when it isn't this year). */
    fun relDay(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else -> "${dow(d)}, ${d.dayOfMonth} ${month(d.monthValue, TextStyle.SHORT)}" + if (d.year != today.year) " ${d.year}" else ""
    }

    fun longDay(d: LocalDate) = "${dow(d, TextStyle.FULL)}, ${d.dayOfMonth} ${month(d.monthValue)}" +
        if (d.year != LocalDate.now().year) " ${d.year}" else ""

    fun shortDay(d: LocalDate) = "${d.dayOfMonth} ${month(d.monthValue, TextStyle.SHORT)}"

    /** For list rows: the time today, else the short date. */
    fun listStamp(context: Context, ms: Long): String {
        val d = day(ms)
        return if (d == LocalDate.now()) time(context, ms) else relDay(d).substringAfter(", ")
    }

    fun whenFull(context: Context, ms: Long) = relDay(day(ms)) + " · " + time(context, ms)

    fun size(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }

    fun duration(ms: Long): String {
        val s = (ms / 1000).toInt()
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun ago(now: Long, then: Long): String {
        if (then <= 0) return "Never"
        val min = (now - then) / 60_000
        return when {
            min < 1 -> "Just now"
            min < 60 -> "$min min ago"
            min < 24 * 60 -> "${min / 60} h ago"
            else -> "${min / (24 * 60)} days ago"
        }
    }
}
