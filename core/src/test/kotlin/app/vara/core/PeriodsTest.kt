package app.vara.core

import app.vara.core.time.Periods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class PeriodsTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun weekStartsOnMonday() {
        // 29 Dec 2026 is a Tuesday.
        assertEquals(d("2026-12-28"), Periods.weekStart(d("2026-12-29")))
        assertEquals(d("2026-12-28"), Periods.weekStart(d("2026-12-28")))
        assertEquals(d("2026-12-28"), Periods.weekStart(d("2027-01-03"))) // Sunday
        val w = Periods.week(d("2027-01-01"))
        assertEquals(d("2026-12-28"), w.start)
        assertEquals(d("2027-01-03"), w.end)
        assertEquals(7, w.days.size)
    }

    @Test fun isoWeekNumbersAcrossYearEnd() {
        assertEquals(53, Periods.isoWeekNumber(d("2026-12-31")))
        assertEquals(53, Periods.isoWeekNumber(d("2027-01-03")))
        assertEquals(1, Periods.isoWeekNumber(d("2027-01-04")))
    }

    @Test fun monthRanges() {
        val feb = Periods.month(YearMonth.of(2028, 2))
        assertEquals(d("2028-02-01"), feb.start)
        assertEquals(d("2028-02-29"), feb.end)
        assertEquals(d("2027-02-28"), Periods.month(d("2027-02-10")).end)
    }

    @Test fun quartersAreThreeMonths() {
        assertEquals(1, Periods.quarterOf(d("2026-03-31")))
        assertEquals(2, Periods.quarterOf(d("2026-04-01")))
        assertEquals(4, Periods.quarterOf(d("2026-12-29")))
        val q4 = Periods.quarter(2026, 4)
        assertEquals(d("2026-10-01"), q4.start)
        assertEquals(d("2026-12-31"), q4.end)
        assertEquals(listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)), Periods.quarterMonths(2026, 4))
        val q1 = Periods.quarter(2028, 1)
        assertEquals(d("2028-03-31"), q1.end)
        assertTrue(d("2028-02-29") in q1)
    }

    @Test fun keysRoundTrip() {
        assertEquals("w2026-12-28", Periods.weekKey(d("2026-12-31")))
        assertEquals("m2026-12", Periods.monthKey(YearMonth.of(2026, 12)))
        assertEquals("q2026-4", Periods.quarterKey(2026, 4))
        assertEquals(Periods.week(d("2026-12-31")), Periods.rangeOfKey("w2026-12-28"))
        assertEquals(Periods.month(YearMonth.of(2026, 12)), Periods.rangeOfKey("m2026-12"))
        assertEquals(Periods.quarter(2026, 4), Periods.rangeOfKey("q2026-4"))
        assertNull(Periods.rangeOfKey("x2026"))
        assertNull(Periods.rangeOfKey("q2026-5"))
        assertNull(Periods.rangeOfKey("m2026-13"))
    }

    @Test fun onThisDayClampsShortMonths() {
        val days = Periods.onThisDay(d("2026-03-31")).map { it.second }
        assertEquals(listOf(d("2026-03-24"), d("2026-02-28"), d("2025-03-31")), days)
        val leap = Periods.onThisDay(d("2028-02-29")).map { it.second }
        assertEquals(d("2027-02-28"), leap[2])
    }
}
