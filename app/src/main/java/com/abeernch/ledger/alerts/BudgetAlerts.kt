package com.abeernch.ledger.alerts

import android.content.Context
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.logic.BudgetLine
import com.abeernch.ledger.logic.BudgetMath
import com.abeernch.ledger.logic.Voice
import com.abeernch.ledger.ui.Format
import java.time.LocalDate
import java.time.YearMonth

/**
 * Warns once at 80% and once at 100% of a budget, per period.
 * Checks the category's own budget and the overall budget.
 */
object BudgetAlerts {

    suspend fun check(context: Context, category: String) {
        val prefs = Prefs(context)
        if (!prefs.budgetAlerts) return
        val db = AppDb.get(context)
        val budgets = db.budgets().allNow().filter { it.category == category || it.category == Budget.OVERALL }
        if (budgets.isEmpty()) return

        val today = LocalDate.now()
        val month = YearMonth.now()
        val thisMonth = db.txns().between(Format.monthStart(month), Format.monthEnd(month))
        val prev = month.minusMonths(1)
        val lastMonth = db.txns().between(Format.monthStart(prev), Format.monthEnd(prev))

        for (b in budgets) {
            val line: BudgetLine = when {
                b.period != "MONTHLY" -> {
                    val (from, _) = BudgetMath.window("WEEKLY", today, Format.zone)
                    val recent = db.txns().between(minOf(from, Format.monthStart(month)), Format.monthEnd(month))
                    BudgetMath.shortTerm(listOf(b), recent, today, Format.zone).first()
                }
                b.category == Budget.OVERALL -> {
                    val s = BudgetMath.summarize(listOf(b), thisMonth, lastMonth, 0)
                    BudgetLine("Overall", s.totalMinor, 0, s.spentMinor)
                }
                else -> BudgetMath.summarize(listOf(b), thisMonth, lastMonth, 0).lines.first()
            }
            val level = BudgetMath.thresholdsCrossed(line).maxOrNull() ?: continue
            val periodKey = when (b.period) {
                "DAILY" -> today.toString()
                "WEEKLY" -> "w" + BudgetMath.window("WEEKLY", today, Format.zone).first
                else -> month.toString()
            }
            val key = "${b.category}|$periodKey|$level"
            if (prefs.alertShown(key)) continue
            prefs.markAlertShown(key)
            if (level == 100) prefs.markAlertShown("${b.category}|$periodKey|80")

            val name = if (b.category == Budget.OVERALL) "Overall" else b.category
            val period = when (b.period) { "DAILY" -> "day"; "WEEKLY" -> "week"; else -> "month" }
            val msg = if (level == 100) Voice.budget100(prefs.voice, name, Format.money(-line.leftMinor), period)
            else Voice.budget80(prefs.voice, name, Format.money(line.leftMinor), period)
            Notifier.budget(context, ("budget" + b.category).hashCode(), msg.title, msg.text)
        }
    }
}
