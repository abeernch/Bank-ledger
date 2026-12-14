package com.abeernch.ledger.ui

import android.content.Context
import android.net.Uri
import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Debt
import com.abeernch.ledger.data.Rule
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.ingest.Ingest
import com.abeernch.ledger.widget.SpendWidget
import java.io.File
import java.util.UUID

/** Every change the screens make to the data. Call from Dispatchers.IO. */
object Actions {

    /** Changing a category also saves a rule, so future payments to the same place get it too. */
    suspend fun recategorize(ctx: Context, t: Txn, category: String) {
        val db = AppDb.get(ctx)
        val name = t.counterparty
        if (name.isNullOrBlank() || t.splitParentId != null) {
            db.txns().update(t.copy(category = category))
        } else {
            val keyword = name.uppercase()
            db.rules().deleteUserRule(keyword)
            db.rules().insert(Rule(keyword = keyword, category = category, isUser = true))
            db.txns().setCategoryFor(name, category)
        }
        SpendWidget.refresh(ctx)
    }

    suspend fun assignFund(ctx: Context, t: Txn, fundId: Long?) {
        AppDb.get(ctx).txns().update(t.copy(fundId = fundId))
    }

    /** Marks or unmarks a transaction as a move between your own accounts. */
    suspend fun setTransfer(ctx: Context, t: Txn, on: Boolean) {
        val category = if (on) Categorizer.TRANSFERS else if (t.direction == "CREDIT") Categorizer.INCOME else Categorizer.OTHER
        AppDb.get(ctx).txns().update(t.copy(isTransfer = on, category = category))
        SpendWidget.refresh(ctx)
    }

    suspend fun setNote(ctx: Context, t: Txn, note: String) {
        AppDb.get(ctx).txns().update(t.copy(note = note.trim().ifEmpty { null }))
    }

    /** What a delete removed, so Undo can put it back. */
    data class Deleted(val txn: Txn, val children: List<Txn>)

    /**
     * Deletes a transaction and its split parts. The receipt photo is kept until the app
     * restarts, so Undo can restore it; orphan photos are harmless and small.
     */
    suspend fun delete(ctx: Context, t: Txn): Deleted {
        val db = AppDb.get(ctx)
        val kids = db.txns().children(t.id)
        db.txns().deleteChildren(t.id)
        db.txns().delete(t)
        SpendWidget.refresh(ctx)
        return Deleted(t, kids)
    }

    suspend fun restore(ctx: Context, d: Deleted) {
        val db = AppDb.get(ctx)
        db.txns().insert(d.txn)
        d.children.forEach { db.txns().insert(it) }
        SpendWidget.refresh(ctx)
    }

    /** One part of a split: amount and category. */
    data class Part(val amountMinor: Long, val category: String, val note: String?)

    /**
     * Splits [t] into parts. The parts carry the totals; the original is kept for the record.
     * An empty [parts] list undoes the split.
     */
    suspend fun split(ctx: Context, t: Txn, parts: List<Part>) {
        val db = AppDb.get(ctx)
        db.txns().deleteChildren(t.id)
        if (parts.isEmpty()) {
            db.txns().update(t.copy(isSplit = false))
        } else {
            parts.forEachIndexed { i, p ->
                db.txns().insert(
                    t.copy(
                        id = 0, amountMinor = p.amountMinor, category = p.category, note = p.note,
                        splitParentId = t.id, isSplit = false, hash = "split-${t.id}-$i-${UUID.randomUUID()}",
                        receiptPath = null, balanceMinor = null, feeMinor = null
                    )
                )
            }
            db.txns().update(t.copy(isSplit = true))
        }
        SpendWidget.refresh(ctx)
    }

    /** Fields of the add / edit form. */
    data class Entry(
        val amountMinor: Long,
        val credit: Boolean,
        val accountId: Long,
        val category: String,
        val counterparty: String?,
        val timestamp: Long,
        val note: String?,
        val fundId: Long?,
        val receiptPath: String? = null
    )

    /** Adds a transaction typed by hand (cash spending, a payment the bank did not text about). Returns its id. */
    suspend fun addManual(ctx: Context, e: Entry): Long {
        val db = AppDb.get(ctx)
        val acc = db.accounts().byId(e.accountId)
        val t = Txn(
            timestamp = e.timestamp, receivedAt = System.currentTimeMillis(),
            bank = acc?.name ?: "Cash", direction = if (e.credit) "CREDIT" else "DEBIT",
            channel = "OTHER", amountMinor = e.amountMinor, counterparty = e.counterparty?.trim()?.ifEmpty { null },
            location = null, accountTail = null, balanceMinor = null, feeMinor = null, reference = null,
            category = e.category, source = Ingest.SOURCE_MANUAL, senderKey = "manual", isGeneric = false,
            rawText = "", hash = "manual-" + UUID.randomUUID(), accountId = e.accountId,
            note = e.note?.trim()?.ifEmpty { null }, fundId = e.fundId, currency = acc?.currency ?: "PKR",
            receiptPath = e.receiptPath
        )
        val id = db.txns().insert(t)
        Ingest.afterInsert(ctx, t.copy(id = id), live = true)
        return id
    }

    /**
     * Money moved between two of your own accounts: one row out of [fromId], one row into [toId],
     * both marked as own transfer so they are not spending or income.
     */
    suspend fun addTransfer(ctx: Context, amountMinor: Long, fromId: Long, toId: Long, timestamp: Long, note: String?): List<Long> {
        val db = AppDb.get(ctx)
        val from = db.accounts().byId(fromId)
        val to = db.accounts().byId(toId)
        val tag = UUID.randomUUID().toString()
        fun row(dir: String, acc: com.abeernch.ledger.data.Account?, other: com.abeernch.ledger.data.Account?) = Txn(
            timestamp = timestamp, receivedAt = System.currentTimeMillis(), bank = acc?.name ?: "Cash", direction = dir,
            channel = "TRANSFER", amountMinor = amountMinor, counterparty = other?.name, location = null, accountTail = null,
            balanceMinor = null, feeMinor = null, reference = null, category = Categorizer.TRANSFERS, source = Ingest.SOURCE_MANUAL,
            senderKey = "manual", isGeneric = false, rawText = "", hash = "transfer-$tag-$dir", accountId = acc?.id,
            note = note?.trim()?.ifEmpty { null }, isTransfer = true, currency = acc?.currency ?: "PKR"
        )
        val ids = listOf(db.txns().insert(row("DEBIT", from, to)), db.txns().insert(row("CREDIT", to, from)))
        com.abeernch.ledger.alerts.SavingsAlerts.checkDip(ctx, fromId)
        SpendWidget.refresh(ctx)
        return ids
    }

    /** Deletes rows by id, for Undo after an add. */
    suspend fun deleteIds(ctx: Context, ids: List<Long>) {
        val db = AppDb.get(ctx)
        for (id in ids) db.txns().byId(id)?.let { db.txns().deleteChildren(it.id); db.txns().delete(it) }
        SpendWidget.refresh(ctx)
    }

    /** Edits any transaction. The original message text is kept unchanged. */
    suspend fun update(ctx: Context, t: Txn, e: Entry) {
        AppDb.get(ctx).txns().update(
            t.copy(
                amountMinor = e.amountMinor, direction = if (e.credit) "CREDIT" else "DEBIT",
                accountId = e.accountId, category = e.category,
                counterparty = e.counterparty?.trim()?.ifEmpty { null }, timestamp = e.timestamp,
                note = e.note?.trim()?.ifEmpty { null }, fundId = e.fundId,
                receiptPath = e.receiptPath ?: t.receiptPath
            )
        )
        SpendWidget.refresh(ctx)
    }

    /** Copies a picked photo into app storage and links it to the transaction. */
    suspend fun attachReceipt(ctx: Context, t: Txn, uri: Uri) {
        val dir = File(ctx.filesDir, "receipts").apply { mkdirs() }
        val file = File(dir, "${t.id}-${System.currentTimeMillis()}.jpg")
        ctx.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
        t.receiptPath?.let { File(it).delete() }
        AppDb.get(ctx).txns().update(t.copy(receiptPath = file.absolutePath))
    }

    suspend fun removeReceipt(ctx: Context, t: Txn) {
        t.receiptPath?.let { File(it).delete() }
        AppDb.get(ctx).txns().update(t.copy(receiptPath = null))
    }

    /** Records a transaction as money lent to (or borrowed from) a person. Returns the new debt's id. */
    suspend fun markAsLoan(ctx: Context, t: Txn, person: String): Long = DebtActions.fromTxn(ctx, t, person)
}

/**
 * Debts and their (partial) repayments. Call from Dispatchers.IO.
 * A debt is settled when its payments add up to its amount; [refresh] keeps settledAt in step.
 */
object DebtActions {

    /** New debt typed by hand. With [accountId], the money is also logged in that account. */
    suspend fun create(ctx: Context, person: String, lent: Boolean, amountMinor: Long, date: Long, note: String?, accountId: Long?): Long {
        val db = AppDb.get(ctx)
        val id = db.debts().insert(
            com.abeernch.ledger.data.Debt(person = person.trim(), direction = if (lent) "LENT" else "BORROWED", amountMinor = amountMinor, date = date, note = note?.trim()?.ifEmpty { null })
        )
        if (accountId != null) {
            val txnId = logMoney(ctx, accountId, amountMinor, credit = !lent, date, person, if (lent) "Lent to ${person.trim()}" else "Borrowed from ${person.trim()}", id)
            db.debts().byId(id)?.let { db.debts().update(it.copy(txnId = txnId)) }
        }
        return id
    }

    /** An existing transaction becomes a new debt (it moved the money). */
    suspend fun fromTxn(ctx: Context, t: Txn, person: String): Long {
        val db = AppDb.get(ctx)
        val id = db.debts().insert(
            com.abeernch.ledger.data.Debt(
                person = person.trim(), direction = if (t.direction == "DEBIT") "LENT" else "BORROWED",
                amountMinor = t.amountMinor, date = t.timestamp, txnId = t.id
            )
        )
        db.txns().update(t.copy(debtId = id))
        SpendWidget.refresh(ctx)
        return id
    }

    /**
     * A repayment towards [debtId]. Either an existing transaction [txn] (e.g. the bank SMS of the
     * repayment), or a typed amount; with [accountId] the typed amount is also logged in that account.
     */
    suspend fun pay(ctx: Context, debtId: Long, amountMinor: Long, date: Long, note: String?, txn: Txn? = null, accountId: Long? = null) {
        val db = AppDb.get(ctx)
        val debt = db.debts().byId(debtId) ?: return
        var txnId = txn?.id
        if (txn != null) db.txns().update(txn.copy(debtId = debtId))
        else if (accountId != null) {
            // Repaying a loan you gave = money in; repaying one you took = money out.
            txnId = logMoney(ctx, accountId, amountMinor, credit = debt.direction == "LENT", date, debt.person,
                if (debt.direction == "LENT") "Repaid by ${debt.person}" else "Repaid to ${debt.person}", debtId)
        }
        db.debtPayments().insert(com.abeernch.ledger.data.DebtPayment(debtId = debtId, amountMinor = amountMinor, date = date, note = note?.trim()?.ifEmpty { null }, txnId = txnId))
        refresh(ctx, debtId)
    }

    /** Pays whatever is left in one go. */
    suspend fun settleRest(ctx: Context, debtId: Long, accountId: Long?) {
        val db = AppDb.get(ctx)
        val debt = db.debts().byId(debtId) ?: return
        val left = com.abeernch.ledger.logic.DebtMath.remaining(debt, db.debtPayments().forDebt(debtId))
        if (left > 0) pay(ctx, debtId, left, System.currentTimeMillis(), "Settled", accountId = accountId)
    }

    /** Removes a payment. A transaction it created is removed too; one it only linked is unlinked. */
    suspend fun deletePayment(ctx: Context, p: com.abeernch.ledger.data.DebtPayment) {
        val db = AppDb.get(ctx)
        db.debtPayments().delete(p)
        p.txnId?.let { id ->
            db.txns().byId(id)?.let { t ->
                if (t.senderKey == "debt") db.txns().delete(t) else db.txns().update(t.copy(debtId = null))
            }
        }
        refresh(ctx, p.debtId)
    }

    /** Deletes a debt and its payments. Bank transactions stay, unlinked; ones it created are removed. */
    suspend fun delete(ctx: Context, d: com.abeernch.ledger.data.Debt) {
        val db = AppDb.get(ctx)
        for (p in db.debtPayments().forDebt(d.id)) deletePayment(ctx, p)
        d.txnId?.let { id -> db.txns().byId(id)?.let { t -> if (t.senderKey == "debt") db.txns().delete(t) } }
        db.txns().clearDebt(d.id)
        db.debts().delete(d)
        SpendWidget.refresh(ctx)
    }

    /** Sets or clears settledAt from the payments. */
    suspend fun refresh(ctx: Context, debtId: Long) {
        val db = AppDb.get(ctx)
        val d = db.debts().byId(debtId) ?: return
        val pays = db.debtPayments().forDebt(debtId)
        val settled = com.abeernch.ledger.logic.DebtMath.isSettled(d, pays)
        val at = if (settled) (d.settledAt ?: pays.maxOfOrNull { it.date } ?: System.currentTimeMillis()) else null
        if (at != d.settledAt) db.debts().update(d.copy(settledAt = at))
        SpendWidget.refresh(ctx)
    }

    /** Logs money that moved for a debt, so the account balance stays right. Not spending or income. */
    private suspend fun logMoney(ctx: Context, accountId: Long, amountMinor: Long, credit: Boolean, date: Long, person: String, note: String, debtId: Long): Long {
        val db = AppDb.get(ctx)
        val acc = db.accounts().byId(accountId)
        return db.txns().insert(
            Txn(
                timestamp = date, receivedAt = System.currentTimeMillis(), bank = acc?.name ?: "Cash",
                direction = if (credit) "CREDIT" else "DEBIT", channel = "TRANSFER", amountMinor = amountMinor,
                counterparty = person.trim(), location = null, accountTail = null, balanceMinor = null, feeMinor = null,
                reference = null, category = Categorizer.TRANSFERS, source = Ingest.SOURCE_MANUAL, senderKey = "debt",
                isGeneric = false, rawText = "", hash = "debt-" + UUID.randomUUID(), accountId = accountId,
                note = note, currency = acc?.currency ?: "PKR", debtId = debtId
            )
        )
    }
}
