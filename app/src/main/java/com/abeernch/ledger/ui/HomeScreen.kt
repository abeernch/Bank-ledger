package com.abeernch.ledger.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.logic.Balances
import com.abeernch.ledger.logic.BudgetMath
import com.abeernch.ledger.logic.Money
import com.abeernch.ledger.logic.Recurring
import java.time.LocalDate
import java.time.YearMonth

/** What the app needs to know about missing permissions. */
data class Setup(
    val needsSms: Boolean,
    val needsListener: Boolean,
    val needsNotifications: Boolean,
    val onSms: () -> Unit,
    val onListener: () -> Unit,
    val onNotifications: () -> Unit
) {
    val any: Boolean get() = needsSms || needsListener || needsNotifications
}

/** One thing coming up soon: a scheduled item or a payment Ledger spotted. */
private data class Upcoming(val name: String, val amountMinor: Long, val date: LocalDate, val category: String, val credit: Boolean)

@Composable
fun HomeScreen(
    data: AppData,
    myName: String,
    setup: Setup,
    onOpenTxn: (Txn) -> Unit,
    onGo: (Route) -> Unit,
    onTab: (Int) -> Unit,
    onPlan: (Int) -> Unit,
    onAddBudget: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    var period by rememberSaveable { mutableIntStateOf(2) }   // 0 today, 1 week, 2 month
    val today = LocalDate.now()
    val month = YearMonth.now()
    val prev = month.minusMonths(1)

    val (pFrom, pTo) = BudgetMath.window(listOf("DAILY", "WEEKLY", "MONTHLY")[period], today, Format.zone)
    val periodTxns = remember(data.txns, period) { Money.inRange(data.txns, pFrom, pTo) }
    val monthTxns = remember(data.txns) { Money.inRange(data.txns, Format.monthStart(month), Format.monthEnd(month)) }
    val prevTxns = remember(data.txns) { Money.inRange(data.txns, Format.monthStart(prev), Format.monthEnd(prev)) }
    val summary = remember(data.txns, data.budgets) { BudgetMath.summarize(data.budgets, monthTxns, prevTxns, Format.daysLeft(month)) }
    val spent = Money.spent(periodTxns)
    val earned = Money.earned(periodTxns)
    val byCategory = remember(periodTxns) { BudgetMath.spendByCategory(periodTxns).entries.sortedByDescending { it.value }.map { it.key to it.value } }

    val upcoming = remember(data.txns, data.scheduled) {
        val horizon = today.plusDays(14)
        val sched = data.scheduled.filter { it.active }.map {
            Upcoming(it.name, it.amountMinor, LocalDate.ofEpochDay(it.nextDue), it.category, it.direction == "CREDIT")
        }
        val names = data.scheduled.map { it.name.uppercase() }.toSet()
        val spotted = Recurring.detect(data.txns, today, Format.zone).filter { it.name.uppercase() !in names }
            .map { Upcoming(Format.title(it.name), it.typicalMinor, it.nextDate, it.category, false) }
        (sched + spotted).filter { !it.date.isAfter(horizon) }.sortedBy { it.date }
    }
    val overBudgets = summary.lines.filter { it.isOver } + BudgetMath.shortTerm(data.budgets, data.txns, today, Format.zone).filter { it.isOver }
    val owedToMe = data.owedToMe
    val recent = Money.visible(data.txns).take(5)
    val firstName = myName.split(" ").firstOrNull { it.isNotBlank() }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = Gutter)) {
        item {
            TabTitle(
                title = if (firstName != null) "${Format.greeting()}, ${Format.title(firstName)}" else Format.greeting(),
                subtitle = Format.todayLong()
            ) { CircleIconButton(R.drawable.ic_settings, "Settings") { onGo(Route.Settings) } }
        }
        if (setup.any) item { SetupBanner(setup) }
        item { Segmented(listOf("Today", "This week", "This month"), period, Modifier.fillMaxWidth().padding(vertical = 8.dp)) { period = it } }

        // ---- Hero ----
        item {
            LedgerCard(padding = 20.dp) {
                val c = LedgerTheme.colors
                // Left to spend = money in minus money out for the chosen period.
                val left = Money.leftToSpend(periodTxns)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (left >= 0) "Left to spend" else "Spent more than came in",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)
                    )
                    if (period == 2) Pill("${Format.daysLeft(month)} days left", c.accentSoft, MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                AnimatedMoney(kotlin.math.abs(left), if (left < 0) c.warning else MaterialTheme.colorScheme.onSurface)
                val perDay = if (period == 2 && left > 0 && Format.daysLeft(month) > 0) left / Format.daysLeft(month) else 0L
                if (perDay > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text("≈ ${Format.number(perDay)} a day for the rest of the month", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
                // The budget is its own bar, measured against money out.
                if (period == 2 && summary.hasAny) {
                    Spacer(Modifier.height(14.dp))
                    Row {
                        Text("Budget", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        val bl = summary.leftMinor
                        Text(
                            if (bl >= 0) "${Format.number(summary.spentMinor)} of ${Format.number(summary.totalMinor)} · ${Format.number(bl)} left"
                            else "${Format.number(-bl)} over ${Format.number(summary.totalMinor)}",
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                            color = if (bl < 0) c.warning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Bar(summary.fraction)
                } else if (period == 2) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onAddBudget) { Text("Set a monthly budget") }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MiniStat("Money in", Format.money(earned), c.credit, Modifier.weight(1f))
                    MiniStat("Money out", Format.money(spent), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                }
            }
        }

        // ---- Savings locks: what is actually free ----
        if (data.locks.isNotEmpty()) {
            item {
                val pkr = data.activeAccounts.filter { it.currency == "PKR" }
                val locked = data.locks.filter { l -> pkr.any { it.id == l.accountId } }.sumOf { it.amountMinor }
                val available = pkr.sumOf { Balances.account(it, data.txns) } - locked
                LedgerCard(Modifier.padding(top = 10.dp), onClick = { onTab(3) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TintedIcon(R.drawable.ic_lock, MaterialTheme.colorScheme.primary, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Available to use", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Format.money(available), style = MaterialTheme.typography.titleMedium, color = if (available < 0) LedgerTheme.colors.warning else MaterialTheme.colorScheme.onSurface)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Locked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Format.money(locked), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }

        // ---- Where it went ----
        if (byCategory.isNotEmpty()) {
            item { SectionHeader("Where it went", "Insights") { onTab(1) } }
            item {
                LedgerCard(onClick = { onTab(1) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val top = byCategory.take(5)
                        val rest = byCategory.drop(5).sumOf { it.second }
                        Donut(top + if (rest > 0) listOf("Other" to rest) else emptyList(), 120.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(Format.moneyShort(spent), style = MaterialTheme.typography.titleMedium)
                                Text("spent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for ((cat, v) in top) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ColorDot(Palette.category(cat).color, 8.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(cat, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${(v * 100 / spent.coerceAtLeast(1))}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- Coming up ----
        if (upcoming.isNotEmpty()) {
            item { SectionHeader("Coming up", "Bills") { onPlan(1) } }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (u in upcoming) {
                        val days = u.date.toEpochDay() - today.toEpochDay()
                        LedgerCard(Modifier.width(150.dp), onClick = { onPlan(1) }, padding = 14.dp) {
                            CategoryIcon(u.category, 32.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(u.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (u.credit) "+" else "") + Format.money(u.amountMinor), style = MaterialTheme.typography.bodySmall, color = if (u.credit) LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface)
                            Text(
                                when { days < 0 -> "Overdue"; days == 0L -> "Today"; days == 1L -> "Tomorrow"; else -> "In $days days" },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (days <= 1) LedgerTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // ---- Needs a look ----
        val alerts = buildList {
            if (data.unparsed.isNotEmpty()) add(AlertItem(R.drawable.ic_warning, true, "${data.unparsed.size} messages could not be read", "Review them so nothing is missed") { onGo(Route.Review) })
            for (l in overBudgets) add(AlertItem(Palette.category(l.category).icon, true, "${if (l.category == com.abeernch.ledger.data.Budget.OVERALL) "Overall" else l.category} is over budget", "${Format.money(-l.leftMinor)} over " + when (l.period) { "DAILY" -> "today"; "WEEKLY" -> "this week"; else -> "this month" }) { onPlan(0) })
            if (owedToMe > 0) add(AlertItem(R.drawable.ic_person, false, "People owe you ${Format.money(owedToMe)}", "Open People & debts") { onGo(Route.People) })
        }
        if (alerts.isNotEmpty()) {
            item { SectionHeader("Needs a look") }
            item {
                LedgerCard(padding = 4.dp) {
                    for (a in alerts) AlertRow(a.icon, if (a.warn) LedgerTheme.colors.warning else MaterialTheme.colorScheme.primary, a.title, a.body, a.onClick)
                }
            }
        }

        item { SectionHeader("Recent", "See all") { onTab(1) } }
        item {
            if (recent.isEmpty()) {
                LedgerCard {
                    EmptyState("Nothing logged yet", "Bank messages appear here as they arrive. Tap + to add cash spending.")
                }
            } else {
                LedgerCard(padding = 4.dp) {
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        recent.forEachIndexed { i, t ->
                            SwipeTxnRow(t, data, { onOpenTxn(t) }, { deleteWithUndo(ctx, AppScope, snack, it) }, showDivider = i < recent.lastIndex)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(100.dp)) }
    }
}

private class AlertItem(val icon: Int, val warn: Boolean, val title: String, val body: String, val onClick: () -> Unit)

/** "PKR" small, number large. */
@Composable
fun BigMoney(minor: Long, color: Color, currency: String = "PKR") {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(currency, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        Spacer(Modifier.width(6.dp))
        Text(Format.number(minor), style = MaterialTheme.typography.displaySmall, color = color)
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = LedgerTheme.colors.subtle) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1)
        }
    }
}

@Composable
private fun AlertRow(icon: Int, color: Color, title: String, body: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(icon, color, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A slim reminder when setup was skipped or access was later removed. */
@Composable
private fun SetupBanner(s: Setup) {
    val missing = listOfNotNull(
        if (s.needsSms) "bank texts" else null,
        if (s.needsListener) "bank app notifications" else null,
        if (s.needsNotifications) "alerts" else null
    )
    Surface(
        onClick = if (s.needsSms) s.onSms else if (s.needsListener) s.onListener else s.onNotifications,
        shape = RoundedCornerShape(16.dp), color = LedgerTheme.colors.warning.copy(alpha = 0.12f),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(R.drawable.ic_warning, LedgerTheme.colors.warning, 32.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Allow ${missing.joinToString(" and ")}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Tap to turn on, so nothing is missed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
