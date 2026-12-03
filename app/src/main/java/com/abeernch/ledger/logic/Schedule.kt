package com.abeernch.ledger.logic

import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Scheduled
import com.abeernch.ledger.data.Txn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** Dates and matching for recurring items (rent, bills, subscriptions, salary). */
object Schedule {

    /**
     * The next due date after [from], keeping the anchor day.
     * A monthly item on the 31st falls on the last day of shorter months, then returns to the 31st.
     */
    fun next(from: LocalDate, frequency: String, anchorDay: Int): LocalDate = when (frequency) {
        "WEEKLY" -> from.plusDays(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.of(anchorDay.coerceIn(1, 7))))
        "QUARTERLY" -> onDay(YearMonth.from(from).plusMonths(3), anchorDay)
        "YEARLY" -> onDay(YearMonth.from(from).plusYears(1), anchorDay)
        else -> onDay(YearMonth.from(from).plusMonths(1), anchorDay)
    }

    /** The first due date on or after [start] for a new item. */
    fun first(start: LocalDate, frequency: String, anchorDay: Int): LocalDate = when (frequency) {
        "WEEKLY" -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(anchorDay.coerceIn(1, 7))))
        else -> onDay(YearMonth.from(start), anchorDay).let { if (it.isBefore(start)) next(it, frequency, anchorDay) else it }
    }

    fun onDay(ym: YearMonth, day: Int): LocalDate = ym.atDay(day.coerceIn(1, ym.lengthOfMonth()))

    /** Every due date of an AUTO item up to and including [today], so missed days are caught up. */
    fun dueDates(s: Scheduled, today: LocalDate): List<LocalDate> {
        if (!s.active) return emptyList()
        val out = mutableListOf<LocalDate>()
        var d = LocalDate.ofEpochDay(s.nextDue)
        while (!d.isAfter(today) && out.size < 24) {
            out.add(d)
            d = next(d, s.frequency, s.anchorDay)
        }
        return out
    }

    /**
     * A bank message pays a BILL when: same direction, amount within 15% (bills vary),
     * within 12 days of the due date, and the payee contains the bill's keyword
     * (or, with no keyword, the bill's own name).
     */
    fun pays(s: Scheduled, t: Txn, tDay: LocalDate): Boolean {
        if (!s.active || s.mode != "BILL" || t.direction != s.direction || t.isSplit) return false
        val due = LocalDate.ofEpochDay(s.nextDue)
        if (kotlin.math.abs(tDay.toEpochDay() - due.toEpochDay()) > 12) return false
        if (kotlin.math.abs(t.amountMinor - s.amountMinor) * 100 > s.amountMinor * 15) return false
        val payee = (t.counterparty ?: "") + " " + t.rawText
        val key = s.matchKeyword?.takeIf { it.isNotBlank() } ?: s.name
        return Categorizer.matchesKeyword(payee, key)
    }

    /** Monthly cost of an item, to compare items with different frequencies. */
    fun perMonth(s: Scheduled): Long = when (s.frequency) {
        "WEEKLY" -> s.amountMinor * 52 / 12
        "QUARTERLY" -> s.amountMinor / 3
        "YEARLY" -> s.amountMinor / 12
        else -> s.amountMinor
    }

    fun frequencyName(f: String): String = when (f) {
        "WEEKLY" -> "Every week"
        "QUARTERLY" -> "Every 3 months"
        "YEARLY" -> "Every year"
        else -> "Every month"
    }
}
