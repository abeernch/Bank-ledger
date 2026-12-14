package com.abeernch.ledger.logic

import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.data.Debt
import com.abeernch.ledger.data.DebtPayment
import com.abeernch.ledger.data.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NettingTest {

    private var nextId = 1L
    private fun txn(amount: Long, category: String, dir: String = "DEBIT", debt: Long? = null) = Txn(
        id = nextId++, timestamp = 1000, receivedAt = 1000, bank = "B", direction = dir, channel = "OTHER",
        amountMinor = amount, counterparty = null, location = null, accountTail = null, balanceMinor = null,
        feeMinor = null, reference = null, category = category, source = "MANUAL", senderKey = "m",
        isGeneric = false, rawText = "", hash = "h$nextId", accountId = 1, debtId = debt
    )

    @Test
    fun refundNetsTheCategory() {
        // Spent 1,000 on Food, received 900 back as Food: Food is 100, and the 900 is not income.
        val list = listOf(txn(100000, "Food & Dining"), txn(90000, "Food & Dining", "CREDIT"), txn(500000, "Income", "CREDIT"))
        assertEquals(10000L, BudgetMath.spendByCategory(list)["Food & Dining"])
        assertEquals(10000L, Money.spent(list))
        assertEquals(500000L, Money.earned(list))
        assertEquals(100000L, Money.spentGross(list))
        val s = BudgetMath.summarize(listOf(Budget("Food & Dining", 50000)), list, emptyList(), 10)
        assertEquals(10000L, s.lines.first().spentMinor)
    }

    @Test
    fun refundLargerThanSpendIsZeroNotNegative() {
        val list = listOf(txn(10000, "Shopping"), txn(30000, "Shopping", "CREDIT"))
        assertEquals(null, BudgetMath.spendByCategory(list)["Shopping"])
        assertEquals(0L, Money.spent(list))
    }

    @Test
    fun loansAreNotSpendingOrIncome() {
        val list = listOf(txn(400000, "Transfers", debt = 1), txn(150000, "Income", "CREDIT", debt = 1), txn(20000, "Food & Dining"))
        assertEquals(20000L, Money.spent(list))
        assertEquals(0L, Money.earned(list))
    }

    @Test
    fun partialSettlement() {
        val lent = Debt(id = 1, person = "Umer", direction = "LENT", amountMinor = 400000, date = 0)
        val borrowed = Debt(id = 2, person = "UMER ", direction = "BORROWED", amountMinor = 50000, date = 0)
        val pays = listOf(DebtPayment(debtId = 1, amountMinor = 150000, date = 1), DebtPayment(debtId = 1, amountMinor = 100000, date = 2))
        assertEquals(150000L, DebtMath.remaining(lent, pays))
        assertTrue(!DebtMath.isSettled(lent, pays))
        // Umer owes 1,500 on one debt, Abeer owes Umer 500 on another: net 1,000 owed to Abeer.
        assertEquals(listOf("Umer" to 100000L), DebtMath.byPerson(listOf(lent, borrowed), pays))
        val all = pays + DebtPayment(debtId = 1, amountMinor = 200000, date = 3)
        assertEquals(0L, DebtMath.remaining(lent, all))      // overpaid still shows 0
        assertTrue(DebtMath.isSettled(lent, all))
    }
}
