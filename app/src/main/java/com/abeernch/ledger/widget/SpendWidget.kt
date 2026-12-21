package com.abeernch.ledger.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.abeernch.ledger.R
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.logic.Money
import com.abeernch.ledger.ui.Format
import com.abeernch.ledger.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.YearMonth

/**
 * Home-screen widget.
 * Shows what is left this month: money in minus money out.
 */
class SpendWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                draw(context, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {

        /** Call after transactions change. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SpendWidget::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch { draw(context, manager, ids) }
        }

        private suspend fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val db = AppDb.get(context)
            val month = YearMonth.now()
            val txns = db.txns().between(Format.monthStart(month), Format.monthEnd(month))
            val spent = Money.spent(txns)
            val earned = Money.earned(txns)

            val label: String
            val main: String
            // Same as Home: money in minus money out this month.
            val left = Money.leftToSpend(txns)
            label = if (left >= 0) "Left to spend" else "Spent more than came in"
            main = Format.money(kotlin.math.abs(left))

            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_spend)
                views.setTextViewText(R.id.widget_label, "${Format.monthShort(month)} · $label")
                views.setTextViewText(R.id.widget_main, main)
                views.setTextViewText(R.id.widget_sub, "Out ${Format.moneyShort(spent)}   ·   In ${Format.moneyShort(earned)}")
                views.setOnClickPendingIntent(R.id.widget_root, open)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
