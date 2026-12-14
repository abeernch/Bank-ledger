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
     * Money back into a spending category, e.g. spent 1,000 on Food and a friend paid 900 back
     * as Food. It reduces that category's spending and is not income.
     */
    fun isRefund(t: Txn): Boolean =
        t.direction == "CREDIT" && counts(t) && t.category != Categorizer.INCOME && t.category != Categorizer.TRANSFERS

    /** Real money in: credits filed as Income (or other non-spending categories). */
    fun isIncome(t: Txn): Boolean = t.direction == "CREDIT" && counts(t) && !isRefund(t)

    /** +amount for money in, -amount for money out. Split parents count as zero. */
    fun signed(t: Txn): Long = when {
        t.isSplit -> 0L
        t.direction == "CREDIT" -> t.amountMinor
        else -> -t.amountMinor
    }

    /** Spending after refunds. Never below zero. */
    fun spent(txns: List<Txn>): Long =
        (txns.filter { isSpend(it) }.sumOf { it.amountMinor } - txns.filter { isRefund(it) }.sumOf { it.amountMinor }).coerceAtLeast(0)

    /** Spending before refunds, e.g. for "how much went out". */
    fun spentGross(txns: List<Txn>): Long = txns.filter { isSpend(it) }.sumOf { it.amountMinor }

    fun refunded(txns: List<Txn>): Long = txns.filter { isRefund(it) }.sumOf { it.amountMinor }

    fun earned(txns: List<Txn>): Long = txns.filter { isIncome(it) }.sumOf { it.amountMinor }

    fun inRange(txns: List<Txn>, from: Long, to: Long): List<Txn> = txns.filter { it.timestamp in from until to }

    /**
     * Rows that appear in lists. The parts of a split are hidden here and shown
     * inside the parent's detail sheet. Totals use the parts, never the parent.
     */
    fun visible(txns: List<Txn>): List<Txn> = txns.filter { it.splitParentId == null }
}
