package com.abeernch.ledger.logic

import com.abeernch.ledger.data.Debt
import com.abeernch.ledger.data.DebtPayment

/** Partial settlement of loans. */
object DebtMath {

    fun paid(d: Debt, payments: List<DebtPayment>): Long = payments.filter { it.debtId == d.id }.sumOf { it.amountMinor }

    /** What is still owed. Never below zero. */
    fun remaining(d: Debt, payments: List<DebtPayment>): Long = (d.amountMinor - paid(d, payments)).coerceAtLeast(0)

    fun isSettled(d: Debt, payments: List<DebtPayment>): Boolean = remaining(d, payments) == 0L

    /**
     * Net per person over open debts: positive = they owe you, negative = you owe them.
     * Names are matched without case so "Ali" and "ALI" are one person.
     */
    fun byPerson(debts: List<Debt>, payments: List<DebtPayment>): List<Pair<String, Long>> =
        debts.filter { !isSettled(it, payments) }
            .groupBy { it.person.trim().lowercase() }
            .map { (_, l) -> l.first().person.trim() to l.sumOf { d -> if (d.direction == "LENT") remaining(d, payments) else -remaining(d, payments) } }
            .filter { it.second != 0L }
            .sortedByDescending { kotlin.math.abs(it.second) }
}
