package com.abeernch.ledger.logic

import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.data.Txn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One category's budget for one period (day, week or month). */
data class BudgetLine(
    val category: String,
    val limitMinor: Long,
    val carryMinor: Long,       // unused amount brought from last month (monthly rollover only)
    val spentMinor: Long,
    val period: String = "MONTHLY"
) {
    val availableMinor: Long get() = limitMinor + carryMinor
    val leftMinor: Long get() = availableMinor - spentMinor
    val fraction: Float get() = if (availableMinor > 0) spentMinor.toFloat() / availableMinor else 0f
    val isOver: Boolean get() = spentMinor > availableMinor
}

/**
 * The month at a glance. With an overall budget set, the totals use it and all spending;
 * otherwise they add up the monthly category budgets.
 */
data class BudgetSummary(
    val lines: List<BudgetLine>,
    val unbudgetedMinor: Long,      // spending in categories that have no monthly budget
    val daysLeft: Int,              // including today; 0 for a past month
    val overallLimitMinor: Long? = null,
    val allSpentMinor: Long = 0
) {
    val totalMinor: Long get() = overallLimitMinor ?: lines.sumOf { it.availableMinor }
    val spentMinor: Long get() = if (overallLimitMinor != null) allSpentMinor else lines.sumOf { it.spentMinor }
    val leftMinor: Long get() = totalMinor - spentMinor
    val fraction: Float get() = if (totalMinor > 0) spentMinor.toFloat() / totalMinor else 0f
    val perDayMinor: Long get() = if (daysLeft > 0 && leftMinor > 0) leftMinor / daysLeft else 0L
    val hasAny: Boolean get() = overallLimitMinor != null || lines.isNotEmpty()
}

object BudgetMath {

    /**
     * The month's budgets. [monthTxns] and [prevMonthTxns] are already filtered to their months.
     * Only MONTHLY budgets take part here; daily and weekly ones are shown by [shortTerm].
     * Rollover carries only last month's unused amount, never older months,
     * and never a negative amount, so one bad month does not haunt the next.
     */
    fun summarize(
        budgets: List<Budget>,
        monthTxns: List<Txn>,
        prevMonthTxns: List<Txn>,
        daysLeft: Int
    ): BudgetSummary {
        val monthly = budgets.filter { it.period == "MONTHLY" && it.category != Budget.OVERALL }
        val overall = budgets.firstOrNull { it.category == Budget.OVERALL }
        val spentBy = spendByCategory(monthTxns)
        val prevBy = spendByCategory(prevMonthTxns)
        val lines = monthly.map { b ->
            val carry = if (b.rollover) maxOf(0L, b.limitMinor - (prevBy[b.category] ?: 0L)) else 0L
            BudgetLine(b.category, b.limitMinor, carry, spentBy[b.category] ?: 0L)
        }.sortedByDescending { it.fraction }
        val budgeted = monthly.map { it.category }.toSet()
        val unbudgeted = spentBy.filterKeys { it !in budgeted }.values.sum()
        return BudgetSummary(lines, unbudgeted, daysLeft, overall?.limitMinor, Money.spent(monthTxns))
    }

    /** Daily and weekly budgets, measured on the day or week containing [today]. */
    fun shortTerm(budgets: List<Budget>, allTxns: List<Txn>, today: LocalDate, zone: ZoneId): List<BudgetLine> =
        budgets.filter { it.period == "DAILY" || it.period == "WEEKLY" }.map { b ->
            val (from, to) = window(b.period, today, zone)
            val inWindow = Money.inRange(allTxns, from, to)
            val spent = if (b.category == Budget.OVERALL) Money.spent(inWindow)
                else (spendByCategory(inWindow)[b.category] ?: 0L).coerceAtLeast(0)
            BudgetLine(b.category, b.limitMinor, 0L, spent, b.period)
        }.sortedByDescending { it.fraction }

    /** Start (inclusive) and end (exclusive) of the period containing [day], in epoch ms. Weeks start Monday. */
    fun window(period: String, day: LocalDate, zone: ZoneId): Pair<Long, Long> {
        val (start, end) = when (period) {
            "DAILY" -> day to day.plusDays(1)
            "WEEKLY" -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it to it.plusWeeks(1) }
            else -> day.withDayOfMonth(1).let { it to it.plusMonths(1) }
        }
        return start.atStartOfDay(zone).toInstant().toEpochMilli() to end.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /**
     * Net spending per category: money out minus refunds into the same category.
     * Spent 1,000 on Food and got 900 back as Food: Food is 100. Never below zero.
     */
    fun spendByCategory(txns: List<Txn>): Map<String, Long> {
        val out = mutableMapOf<String, Long>()
        for (t in txns) {
            when {
                Money.isSpend(t) -> out[t.category] = (out[t.category] ?: 0L) + t.amountMinor
                Money.isRefund(t) -> out[t.category] = (out[t.category] ?: 0L) - t.amountMinor
            }
        }
        return out.mapValues { it.value.coerceAtLeast(0) }.filterValues { it > 0 }
    }

    /** Alert thresholds crossed by this budget: 80 and/or 100. */
    fun thresholdsCrossed(line: BudgetLine): List<Int> {
        val out = mutableListOf<Int>()
        if (line.availableMinor <= 0) return out
        if (line.spentMinor * 100 >= line.availableMinor * 80) out.add(80)
        if (line.spentMinor >= line.availableMinor) out.add(100)
        return out
    }
}
