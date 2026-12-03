package com.abeernch.ledger.alerts

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.logic.BudgetMath
import com.abeernch.ledger.logic.Money
import com.abeernch.ledger.logic.Recurring
import com.abeernch.ledger.logic.Voice
import com.abeernch.ledger.ui.Format
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Runs every few hours: records due recurring items and sends bill reminders,
 * including for repeating payments Ledger spotted on its own.
 */
class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        RecurringRunner.run(applicationContext)

        val prefs = Prefs(applicationContext)
        if (!prefs.billReminders) return Result.success()
        val db = AppDb.get(applicationContext)
        val txns = db.txns().allNow()
        val scheduledNames = db.scheduled().activeNow().map { it.name.uppercase() }
        val tomorrow = LocalDate.now().plusDays(1)
        val due = Recurring.detect(txns, LocalDate.now(), ZoneId.systemDefault())
            .filter { it.nextDate == tomorrow && it.name.uppercase() !in scheduledNames }

        for (item in due) {
            val key = "bill|${item.name}|${item.nextDate}"
            if (prefs.alertShown(key)) continue
            prefs.markAlertShown(key)
            val m = Voice.billSoon(prefs.voice, Format.title(item.name), Format.money(item.typicalMinor), "tomorrow")
            Notifier.bill(applicationContext, key.hashCode(), m.title, m.text)
        }
        return Result.success()
    }
}

/** Runs once each evening: "Today you spent ...". */
class EveningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        if (!prefs.dailySummary) return Result.success()
        val key = "daily|${LocalDate.now()}"
        if (prefs.alertShown(key)) return Result.success()
        prefs.markAlertShown(key)

        val db = AppDb.get(applicationContext)
        val (from, to) = BudgetMath.window("DAILY", LocalDate.now(), Format.zone)
        val spent = Money.spent(db.txns().between(from, to))
        val month = YearMonth.now()
        val prev = month.minusMonths(1)
        val s = BudgetMath.summarize(
            db.budgets().allNow(),
            db.txns().between(Format.monthStart(month), Format.monthEnd(month)),
            db.txns().between(Format.monthStart(prev), Format.monthEnd(prev)),
            Format.daysLeft(month)
        )
        // Daily pace = what was left this morning spread over the days left including today.
        val pace = if (s.hasAny) (s.leftMinor + spent).coerceAtLeast(0) / Format.daysLeft(month).coerceAtLeast(1) else null
        val m = Voice.daily(prefs.voice, Format.money(spent), spent, pace, pace?.let { Format.money(it) })
        Notifier.summary(applicationContext, key.hashCode(), m.title, m.text)
        return Result.success()
    }
}
