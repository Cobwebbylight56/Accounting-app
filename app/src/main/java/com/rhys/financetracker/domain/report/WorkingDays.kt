package com.rhys.financetracker.domain.report

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Days banks pay on: not weekends, not England and Wales bank holidays.
 *
 * Worked out rather than downloaded, so it's right offline and for any year:
 * New Year's Day, Good Friday, Easter Monday, the first and last Mondays of
 * May, the last Monday of August, Christmas Day and Boxing Day, with the
 * weekday after when one falls at a weekend. One-off holidays (a coronation)
 * aren't known; a wage early by a day for one is still found when it lands.
 */
object WorkingDays {

    fun isWorkingDay(date: LocalDate): Boolean =
        date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY && !isBankHoliday(date)

    /** [date], or the working day before it: when pay due on a Sunday arrives. */
    fun onOrBefore(date: LocalDate): LocalDate {
        var day = date
        while (!isWorkingDay(day)) day = day.minusDays(1)
        return day
    }

    fun isBankHoliday(date: LocalDate): Boolean = date in holidays(date.year)

    private val cache = java.util.concurrent.ConcurrentHashMap<Int, Set<LocalDate>>()

    private fun holidays(year: Int): Set<LocalDate> = cache.getOrPut(year) {
        val easter = easterSunday(year)
        val days = mutableSetOf(
            easter.minusDays(2),
            easter.plusDays(1),
            LocalDate.of(year, 5, 1).with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY)),
            LocalDate.of(year, 5, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)),
            LocalDate.of(year, 8, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)),
        )
        // New Year's Day, moved to Monday from a weekend.
        days += nextWeekday(LocalDate.of(year, 1, 1))
        // Christmas and Boxing Day, each moved past the weekend and each other.
        val christmas = nextWeekday(LocalDate.of(year, 12, 25))
        days += christmas
        var boxing = nextWeekday(LocalDate.of(year, 12, 26))
        if (boxing == christmas) boxing = nextWeekday(boxing.plusDays(1))
        days += boxing
        days
    }

    private fun nextWeekday(date: LocalDate): LocalDate {
        var day = date
        while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) day = day.plusDays(1)
        return day
    }

    /** Easter Sunday, by the anonymous Gregorian algorithm. */
    internal fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(year, month, day)
    }
}
