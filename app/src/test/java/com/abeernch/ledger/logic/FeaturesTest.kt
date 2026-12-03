package com.abeernch.ledger.logic

import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.data.Scheduled
import com.abeernch.ledger.data.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class FeaturesTest {

    private val zone = ZoneId.of("Asia/Karachi")
    private val rules = Categorizer.defaultRules

    // ---------- Quick add ----------

    @Test
    fun quickAddSeveral() {
        val items = QuickParse.parse("chai 150, careem 820, rent 35000", rules)
        assertEquals(3, items.size)
        assertEquals(listOf(15000L, 82000L, 3500000L), items.map { it.amountMinor })
        assertEquals(listOf("Chai", "Careem", "Rent"), items.map { it.description })
        assertEquals(listOf(Categorizer.FOOD, Categorizer.TRANSPORT, Categorizer.BILLS), items.map { it.category })
        assertTrue(items.none { it.credit })
    }

    @Test
    fun quickAddMultipliersIncomeAndDates() {
        val items = QuickParse.parse("lunch 1.2k and petrol 5,000 from meezan\n+salary 2.5 lakh; groceries 3500 yesterday", rules, listOf("Meezan Bank", "Cash"))
        assertEquals(4, items.size)
        assertEquals(120000L, items[0].amountMinor)
        assertEquals(500000L, items[1].amountMinor)
        assertEquals("Meezan Bank", items[1].accountName)
        assertEquals("Petrol", items[1].description)
        assertEquals(Categorizer.FUEL, items[1].category)
        assertEquals(25000000L, items[2].amountMinor)
        assertTrue(items[2].credit)
        assertEquals(Categorizer.INCOME, items[2].category)
        assertEquals(1, items[3].daysAgo)
        assertEquals(Categorizer.GROCERY, items[3].category)
    }

    @Test
    fun quickAddIgnoresTextWithoutNumbers() {
        assertEquals(0, QuickParse.parse("hello there, nothing here", rules).size)
        assertEquals("Expense", QuickParse.parse("Rs 500", rules)[0].description)
    }

    // ---------- Receipt ----------

    @Test
    fun receiptTotalMerchantDate() {
        val lines = listOf(
            "TAX INVOICE", "Savour Foods", "Blue Area, Islamabad", "NTN 1234567-8", "Date: 03/12/2026 21:14",
            "Pulao Kabab x2   1,100.00", "Raita   120.00", "Sub Total   1,220.00", "GST 16%   195.20", "Grand Total", "1,415.20", "Cash   2,000.00", "Change 584.80"
        )
        val r = ReceiptText.parse(lines)
        assertEquals(141520L, r.totalMinor)
        assertEquals("Savour Foods", r.merchant)
        assertEquals(LocalDate.of(2026, 12, 3), r.date)
    }

    @Test
    fun receiptWithoutTotalLabelUsesLargest() {
        val r = ReceiptText.parse(listOf("Shop", "Item 250.00", "Item 1,250.00"))
        assertEquals(125000L, r.totalMinor)
    }

    // ---------- Budgets ----------

    private var nextId = 1L
    private fun txn(amount: Long, category: String, time: Long, dir: String = "DEBIT") = Txn(
        id = nextId++, timestamp = time, receivedAt = time, bank = "B", direction = dir, channel = "CARD",
        amountMinor = amount, counterparty = null, location = null, accountTail = null, balanceMinor = null,
        feeMinor = null, reference = null, category = category, source = "SMS", senderKey = "X",
        isGeneric = false, rawText = "", hash = "h$nextId", accountId = 1
    )
    private fun at(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 12, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun overallAndShortTermBudgets() {
        val budgets = listOf(
            Budget(Budget.OVERALL, 6000000), Budget("Food & Dining", 1000000),
            Budget("Food & Dining", 0).copy(category = "Fuel", limitMinor = 200000, period = "WEEKLY"),
            Budget("Transport", 50000, period = "DAILY")
        )
        // Thursday 3 Dec 2026; week is Mon 30 Nov .. Sun 6 Dec
        val txns = listOf(
            txn(400000, "Food & Dining", at(2026, 12, 1)), txn(150000, "Fuel", at(2026, 12, 2)),
            txn(100000, "Fuel", at(2026, 11, 29)), txn(60000, "Transport", at(2026, 12, 3)), txn(10000, "Transport", at(2026, 12, 2))
        )
        val month = txns.filter { it.timestamp >= at(2026, 12, 1) - 43_200_000 }
        val s = BudgetMath.summarize(budgets, month, emptyList(), 29)
        assertEquals(6000000L, s.totalMinor)          // overall wins
        assertEquals(400000L + 150000 + 60000 + 10000, s.spentMinor)
        assertEquals(1, s.lines.size)                  // only the monthly category line

        val short = BudgetMath.shortTerm(budgets, txns, LocalDate.of(2026, 12, 3), zone)
        val fuel = short.first { it.category == "Fuel" }
        assertEquals(150000L, fuel.spentMinor)         // last week's 1,000 not counted
        val transport = short.first { it.category == "Transport" }
        assertEquals(60000L, transport.spentMinor)     // only today
        assertTrue(transport.isOver)
    }

    // ---------- Scheduled ----------

    @Test
    fun monthlyOn31stClampsAndReturns() {
        val jan31 = LocalDate.of(2027, 1, 31)
        val feb = Schedule.next(jan31, "MONTHLY", 31)
        assertEquals(LocalDate.of(2027, 2, 28), feb)
        assertEquals(LocalDate.of(2027, 3, 31), Schedule.next(feb, "MONTHLY", 31))
        assertEquals(LocalDate.of(2026, 12, 10), Schedule.first(LocalDate.of(2026, 12, 4), "MONTHLY", 10))
        assertEquals(LocalDate.of(2027, 1, 1), Schedule.first(LocalDate.of(2026, 12, 4), "MONTHLY", 1))
        assertEquals(LocalDate.of(2026, 12, 7), Schedule.first(LocalDate.of(2026, 12, 4), "WEEKLY", 1))  // Monday
    }

    private fun sched(mode: String = "AUTO", due: LocalDate = LocalDate.of(2026, 11, 1), keyword: String? = null) = Scheduled(
        id = 1, name = "Rent", amountMinor = 3500000, direction = "DEBIT", category = "Bills & Utilities",
        frequency = "MONTHLY", anchorDay = 1, nextDue = due.toEpochDay(), mode = mode, matchKeyword = keyword
    )

    @Test
    fun autoCatchesUpMissedMonths() {
        val d = Schedule.dueDates(sched(), LocalDate.of(2027, 1, 15))
        assertEquals(listOf(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1)), d)
    }

    @Test
    fun billMatchedByKeywordAmountAndDate() {
        val bill = sched("BILL", LocalDate.of(2026, 12, 10), "IESCO").copy(amountMinor = 450000)
        val pay = txn(470000, "Bills & Utilities", at(2026, 12, 8)).copy(counterparty = "IESCO BILL PAYMENT")
        assertTrue(Schedule.pays(bill, pay, LocalDate.of(2026, 12, 8)))
        assertTrue(!Schedule.pays(bill, pay.copy(amountMinor = 900000), LocalDate.of(2026, 12, 8)))   // amount too far
        assertTrue(!Schedule.pays(bill, pay, LocalDate.of(2027, 1, 8)))                               // too late
        assertTrue(!Schedule.pays(bill, pay.copy(counterparty = "LESCO"), LocalDate.of(2026, 12, 8)))   // wrong payee
    }

    // ---------- CSV import ----------

    @Test
    fun csvWithTypeColumn() {
        val csv = "Date,Category,Amount,Type,Note\n2026-11-03,Food,450,Expense,\"Chai, samosa\"\n03/11/2026,Salary,250000,Income,\n"
        val r = CsvImport.parse(csv, zone)
        assertEquals(2, r.rows.size)
        assertEquals(45000L, r.rows[0].amountMinor)
        assertTrue(!r.rows[0].credit)
        assertEquals("Chai, samosa", r.rows[0].note)
        assertTrue(r.rows[1].credit)
        assertEquals(LocalDate.of(2026, 11, 3), java.time.Instant.ofEpochMilli(r.rows[1].timestamp).atZone(zone).toLocalDate())
    }

    @Test
    fun csvBankStatementDebitCredit() {
        val csv = "Txn Date;Narration;Debit;Credit;Balance\n01-Dec-2026;IBFT TO ALI;5,000.00;;95,000.00\n02-Dec-2026;SALARY;;250,000.00;345,000.00\nbad row;;;;\n"
        val r = CsvImport.parse(csv, zone)
        assertEquals(2, r.rows.size)
        assertEquals(1, r.skipped)
        assertTrue(!r.rows[0].credit)
        assertEquals(500000L, r.rows[0].amountMinor)
        assertTrue(r.rows[1].credit)
        assertEquals("SALARY", r.rows[1].description)
    }

    @Test
    fun csvSignedAmounts() {
        val csv = "date,description,amount\n2026-12-01,Shop,-1200.50\n2026-12-02,Refund,300\n"
        val r = CsvImport.parse(csv, zone)
        assertTrue(!r.rows[0].credit)
        assertEquals(120050L, r.rows[0].amountMinor)
        assertTrue(r.rows[1].credit)
    }
}
