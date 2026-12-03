package com.abeernch.ledger

import android.app.Application
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.abeernch.ledger.alerts.Notifier
import com.abeernch.ledger.alerts.DailyWorker
import com.abeernch.ledger.alerts.EveningWorker
import com.abeernch.ledger.alerts.RecurringRunner
import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Rule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

class LedgerApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        CoroutineScope(Dispatchers.IO).launch { ensureSeeded(this@LedgerApp) }

        // Every 6 hours: recurring items and bill reminders. KEEP means an update does not reset the schedule.
        val wm = WorkManager.getInstance(this)
        wm.cancelUniqueWork("daily")   // older versions ran once a day under this name
        val recurring = PeriodicWorkRequestBuilder<DailyWorker>(6, TimeUnit.HOURS).build()
        wm.enqueueUniquePeriodicWork("recurring", ExistingPeriodicWorkPolicy.KEEP, recurring)

        // Each evening around 9 pm: the daily summary (if turned on in Settings).
        val now = java.time.LocalDateTime.now()
        var at = now.toLocalDate().atTime(21, 0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        val delay = java.time.Duration.between(now, at).toMinutes()
        val evening = PeriodicWorkRequestBuilder<EveningWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delay, TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork("evening", ExistingPeriodicWorkPolicy.KEEP, evening)

        CoroutineScope(Dispatchers.IO).launch { RecurringRunner.run(this@LedgerApp) }
    }

    companion object {
        private val seedLock = Mutex()

        /** Puts the default category rules in the database once. */
        suspend fun ensureSeeded(context: Context) = seedLock.withLock {
            val prefs = Prefs(context)
            if (prefs.rulesSeeded) return@withLock
            val rules = Categorizer.defaultRules.map { (k, c) -> Rule(keyword = k, category = c, isUser = false) }
            AppDb.get(context).rules().insertAll(rules)
            prefs.rulesSeeded = true
        }
    }
}
