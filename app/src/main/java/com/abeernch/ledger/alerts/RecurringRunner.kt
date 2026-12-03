package com.abeernch.ledger.alerts

import android.content.Context
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Scheduled
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.ingest.Ingest
import com.abeernch.ledger.logic.Schedule
import com.abeernch.ledger.logic.Voice
import com.abeernch.ledger.ui.Format
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs recurring items. Called when the app opens and by the background worker,
 * so items are recorded even if the app was not opened for weeks.
 */
object RecurringRunner {

    private val lock = Mutex()

    suspend fun run(context: Context) = lock.withLock {
        val db = AppDb.get(context)
        val prefs = Prefs(context)
        val today = LocalDate.now()
        for (s in db.scheduled().activeNow()) {
            if (s.mode == "AUTO") {
                val dates = Schedule.dueDates(s, today)
                if (dates.isEmpty()) continue
                var lastId: Long? = null
                for (d in dates) lastId = record(context, s, d)
                val after = Schedule.next(dates.last(), s.frequency, s.anchorDay)
                db.scheduled().update(s.copy(nextDue = after.toEpochDay(), lastPaidDay = dates.last().toEpochDay(), lastTxnId = lastId))
                if (prefs.billReminders) {
                    val m = Voice.autoRecorded(prefs.voice, s.name, Format.money(s.amountMinor))
                    Notifier.bill(context, ("auto" + s.id + dates.last()).hashCode(), m.title, m.text)
                }
            } else {
                // BILL: remind before the due date, once per due date.
                val due = LocalDate.ofEpochDay(s.nextDue)
                val daysTo = due.toEpochDay() - today.toEpochDay()
                if (!prefs.billReminders || daysTo < 0 || daysTo > s.remindDaysBefore) continue
                val key = "sched|${s.id}|${s.nextDue}"
                if (prefs.alertShown(key)) continue
                prefs.markAlertShown(key)
                val m = Voice.billSoon(prefs.voice, s.name, Format.money(s.amountMinor), Format.dayHeader(due))
                Notifier.bill(context, key.hashCode(), m.title, m.text)
            }
        }
    }

    /** Creates the transaction for one due date of an AUTO item. */
    suspend fun record(context: Context, s: Scheduled, day: LocalDate): Long {
        val db = AppDb.get(context)
        val acc = s.accountId?.let { db.accounts().byId(it) }
        val ts = day.atTime(LocalTime.of(9, 0)).atZone(Format.zone).toInstant().toEpochMilli()
        val t = Txn(
            timestamp = ts, receivedAt = System.currentTimeMillis(), bank = acc?.name ?: "Cash",
            direction = s.direction, channel = "OTHER", amountMinor = s.amountMinor, counterparty = s.name,
            location = null, accountTail = null, balanceMinor = null, feeMinor = null, reference = null,
            category = s.category, source = Ingest.SOURCE_MANUAL, senderKey = "recurring",
            isGeneric = false, rawText = "", hash = "recurring-${s.id}-${day.toEpochDay()}",
            accountId = s.accountId, fundId = s.fundId, note = "Recurring", currency = acc?.currency ?: "PKR"
        )
        val id = db.txns().insert(t)
        if (id > 0) Ingest.afterInsert(context, t.copy(id = id), live = false)
        return id
    }

    /** Marks a BILL paid now, optionally by an existing transaction, and moves it to the next due date. */
    suspend fun markPaid(context: Context, s: Scheduled, txnId: Long?, paidDay: LocalDate) {
        val next = Schedule.next(LocalDate.ofEpochDay(s.nextDue), s.frequency, s.anchorDay)
        AppDb.get(context).scheduled().update(s.copy(nextDue = next.toEpochDay(), lastPaidDay = paidDay.toEpochDay(), lastTxnId = txnId))
    }

    /**
     * A new bank message may pay a bill: if so, mark it paid and give the
     * transaction the bill's category and fund. Returns the updated transaction.
     */
    suspend fun matchBill(context: Context, t: Txn): Txn {
        val db = AppDb.get(context)
        val day = Format.localDate(t.timestamp)
        val bill = db.scheduled().activeNow().firstOrNull { Schedule.pays(it, t, day) } ?: return t
        markPaid(context, bill, t.id, day)
        val updated = t.copy(category = bill.category, fundId = t.fundId ?: bill.fundId)
        db.txns().update(updated)
        return updated
    }
}
