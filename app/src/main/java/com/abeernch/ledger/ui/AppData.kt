package com.abeernch.ledger.ui

import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Account
import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.data.CategoryStyle
import com.abeernch.ledger.data.Debt
import com.abeernch.ledger.data.DebtPayment
import com.abeernch.ledger.data.Fund
import com.abeernch.ledger.data.LockEvent
import com.abeernch.ledger.data.Rule
import com.abeernch.ledger.data.SavingsLock
import com.abeernch.ledger.data.Scheduled
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.data.Unparsed

/** Everything the screens show, loaded once in MainActivity and passed down. */
data class AppData(
    val txns: List<Txn> = emptyList(),          // newest first
    val accounts: List<Account> = emptyList(),
    val funds: List<Fund> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val unparsed: List<Unparsed> = emptyList(),
    val locks: List<SavingsLock> = emptyList(),
    val lockEvents: List<LockEvent> = emptyList(),      // newest first
    val scheduled: List<Scheduled> = emptyList(),
    val categoryStyles: List<CategoryStyle> = emptyList(),
    val debtPayments: List<DebtPayment> = emptyList()   // newest first
) {
    fun remaining(d: Debt): Long = com.abeernch.ledger.logic.DebtMath.remaining(d, debtPayments)
    fun paymentsFor(d: Debt): List<DebtPayment> = debtPayments.filter { it.debtId == d.id }
    val openDebts: List<Debt> get() = debts.filter { remaining(it) > 0 }
    val owedToMe: Long get() = openDebts.filter { it.direction == "LENT" }.sumOf { remaining(it) }
    val iOwe: Long get() = openDebts.filter { it.direction == "BORROWED" }.sumOf { remaining(it) }

    private val accountById = accounts.associateBy { it.id }
    private val fundById = funds.associateBy { it.id }
    private val hidden = categoryStyles.filter { it.hidden }.map { it.name }.toSet()

    fun account(id: Long?): Account? = id?.let { accountById[it] }
    fun fund(id: Long?): Fund? = id?.let { fundById[it] }

    /** The name to show for a transaction's account. */
    fun accountName(t: Txn): String = account(t.accountId)?.name ?: t.bank

    val activeAccounts: List<Account> get() = accounts.filter { !it.archived }

    /** Built-in categories plus any the user made, without hidden ones. */
    val categories: List<String>
        get() = (Categorizer.builtIn + categoryStyles.map { it.name } + rules.map { it.category } +
            budgets.map { it.category }.filter { it != Budget.OVERALL } + txns.map { it.category })
            .distinct().filter { it !in hidden }

    /** Categories for spending (no Income, no Transfers), most used first. */
    val spendCategories: List<String>
        get() {
            val use = txns.groupingBy { it.category }.eachCount()
            return categories.filter { it != Categorizer.INCOME && it != Categorizer.TRANSFERS }
                .sortedByDescending { use[it] ?: 0 }
        }

    val incomeCategories: List<String>
        get() = listOf(Categorizer.INCOME) + categories.filter { c ->
            c != Categorizer.INCOME && txns.any { it.category == c && it.direction == "CREDIT" }
        }

    fun locksFor(accountId: Long): List<SavingsLock> = locks.filter { it.accountId == accountId }

    fun children(parent: Txn): List<Txn> = txns.filter { it.splitParentId == parent.id }
}
