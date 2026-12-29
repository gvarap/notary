package app.vara.core.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/** An inclusive range of days. */
data class DayRange(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) { "end before start" } }
    operator fun contains(day: LocalDate) = !day.isBefore(start) && !day.isAfter(end)
    val days: List<LocalDate> get() = generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) }.toList()
}

/**
 * Weeks start on Monday (ISO). Quarters are 3 months: Q1 is January to March.
 * Summary keys: `w2026-12-28` (the week's Monday), `m2026-12`, `q2026-4`.
 */
object Periods {
    fun weekStart(day: LocalDate): LocalDate = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    fun week(day: LocalDate): DayRange = weekStart(day).let { DayRange(it, it.plusDays(6)) }
    fun isoWeekNumber(day: LocalDate): Int = day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

    fun month(ym: YearMonth): DayRange = DayRange(ym.atDay(1), ym.atEndOfMonth())
    fun month(day: LocalDate): DayRange = month(YearMonth.from(day))

    fun quarterOf(day: LocalDate): Int = (day.monthValue - 1) / 3 + 1
    fun quarter(year: Int, quarter: Int): DayRange {
        require(quarter in 1..4) { "quarter must be 1 to 4" }
        val first = YearMonth.of(year, (quarter - 1) * 3 + 1)
        return DayRange(first.atDay(1), first.plusMonths(2).atEndOfMonth())
    }
    fun quarterMonths(year: Int, quarter: Int): List<YearMonth> =
        (0..2).map { YearMonth.of(year, (quarter - 1) * 3 + 1 + it) }

    fun weekKey(day: LocalDate) = "w" + weekStart(day)
    fun monthKey(ym: YearMonth) = "m$ym"
    fun quarterKey(year: Int, quarter: Int) = "q$year-$quarter"

    /** Parses a summary key back into its range, or null if malformed. */
    fun rangeOfKey(key: String): DayRange? = runCatching {
        when (key.firstOrNull()) {
            'w' -> week(LocalDate.parse(key.substring(1)))
            'm' -> month(YearMonth.parse(key.substring(1)))
            'q' -> key.substring(1).split('-').let { (y, q) -> quarter(y.toInt(), q.toInt()) }
            else -> null
        }
    }.getOrNull()

    /**
     * The days shown under "On this day": one week, one month and one year before [day].
     * A month or year back from a day that doesn't exist (31 March, 29 February) uses the
     * last day of that month.
     */
    fun onThisDay(day: LocalDate): List<Pair<Lookback, LocalDate>> = listOf(
        Lookback.WEEK to day.minusWeeks(1),
        Lookback.MONTH to day.minusMonths(1),
        Lookback.YEAR to day.minusYears(1),
    )

    enum class Lookback(val label: String) { WEEK("1 week ago"), MONTH("1 month ago"), YEAR("1 year ago") }
}
