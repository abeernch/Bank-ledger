package com.abeernch.ledger.logic

import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Txn

/**
 * The single place that decides what counts as spending and income.
 * Every screen, the widget, alerts and exports use these rules.
 */
object Money {

    const val HOME_CURRENCY = "PKR"

    /** Counts at all: not a move between own accounts, not a split parent, not a loan, in PKR. */
    private fun counts(t: Txn): Boolean =
        !t.isTransfer && !t.isSplit && t.debtId == null && t.currency == HOME_CURRENCY

    /** Real money out. */
    fun isSpend(t: Txn): Boolean = t.direction == "DEBIT" && counts(t)

    /**
     * A credit filed under a spending category, e.g. spent 1,000 on Food and a friend paid 900
     * back as Food. It can only lower that same category's spending, never below zero.
     * Whatever is left over (or a credit in a category with no spending) is income.
     */
    fun isRefund(t: Txn): Boolean =
        t.direction == "CREDIT" && counts(t) && t.category != Categorizer.INCOME && t.category != Categorizer.TRANSFERS

    /** +amount for money in, -amount for money out. Split parents count as zero. */
    fun signed(t: Txn): Long = when {
        t.isSplit -> 0L
        t.direction == "CREDIT" -> t.amountMinor
        else -> -t.amountMinor
    }

    /** Per category: (money out, money back in). */
    private fun flows(txns: List<Txn>): Map<String, LongArray> {
        val m = mutableMapOf<String, LongArray>()
        for (t in txns) {
            when {
                isSpend(t) -> m.getOrPut(t.category) { LongArray(2) }[0] += t.amountMinor
                isRefund(t) -> m.getOrPut(t.category) { LongArray(2) }[1] += t.amountMinor
            }
        }
        return m
    }

    /** Spending per category after that category's own refunds. Only categories above zero. */
    fun netByCategory(txns: List<Txn>): Map<String, Long> =
        flows(txns).mapValues { (it.value[0] - it.value[1]).coerceAtLeast(0) }.filterValues { it > 0 }

    /** Spending after refunds: the sum of the categories, so it always matches the breakdown. */
    fun spent(txns: List<Txn>): Long = netByCategory(txns).values.sum()

    /** Spending before refunds, e.g. for "how much went out". */
    fun spentGross(txns: List<Txn>): Long = txns.filter { isSpend(it) }.sumOf { it.amountMinor }

    /** The part of the refunds that actually cancelled spending. */
    fun refunded(txns: List<Txn>): Long = flows(txns).values.sumOf { minOf(it[0], it[1]) }

    /** Money in: every counted credit, minus the part used up as refunds. */
    fun earned(txns: List<Txn>): Long =
        txns.filter { it.direction == "CREDIT" && counts(it) }.sumOf { it.amountMinor } - refunded(txns)

    /** What is left of the period's money: money in minus money out. Negative when more went out. */
    fun leftToSpend(txns: List<Txn>): Long = earned(txns) - spent(txns)

    fun inRange(txns: List<Txn>, from: Long, to: Long): List<Txn> = txns.filter { it.timestamp in from until to }

    /**
     * Rows that appear in lists. The parts of a split are hidden here and shown
     * inside the parent's detail sheet. Totals use the parts, never the parent.
     */
    fun visible(txns: List<Txn>): List<Txn> = txns.filter { it.splitParentId == null }
}
