package com.abeernch.ledger.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.data.Fund
import com.abeernch.ledger.logic.Balances
import com.abeernch.ledger.logic.BudgetLine
import com.abeernch.ledger.logic.BudgetMath
import com.abeernch.ledger.logic.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.YearMonth

@Composable
fun BudgetsScreen(data: AppData, onGo: (Route) -> Unit, section: Int, onSection: (Int) -> Unit, addBudget: Boolean = false, onAddBudgetShown: () -> Unit = {}, modifier: Modifier = Modifier) {
    // section: 0 budgets, 1 bills, 2 funds, 3 goals (kept by MainActivity so Home can open Bills directly)
    var newBill by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var editBudget by remember { mutableStateOf<Budget?>(null) }
    var newBudget by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(addBudget) { if (addBudget) { newBudget = true; onAddBudgetShown() } }
    var editFund by remember { mutableStateOf<Fund?>(null) }
    var newFundKind by remember { mutableStateOf<String?>(null) }

    val from = Format.monthStart(month)
    val to = Format.monthEnd(month)
    val prev = month.minusMonths(1)
    val monthTxns = remember(data.txns, month) { Money.inRange(data.txns, from, to) }
    val prevTxns = remember(data.txns, month) { Money.inRange(data.txns, Format.monthStart(prev), Format.monthEnd(prev)) }
    val summary = remember(data.txns, data.budgets, month) {
        BudgetMath.summarize(data.budgets, monthTxns, prevTxns, Format.daysLeft(month))
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = Gutter)) {
        item {
            TabTitle("Plan") {
                CircleIconButton(R.drawable.ic_add, "Add") {
                    when (section) {
                        0 -> newBudget = true
                        1 -> newBill = true
                        2 -> newFundKind = "FUND"
                        else -> newFundKind = "GOAL"
                    }
                }
            }
        }
        item {
            Segmented(listOf("Budgets", "Bills", "Funds", "Goals"), section, Modifier.fillMaxWidth().padding(bottom = 12.dp)) { onSection(it) }
        }

        when (section) {
            0 -> {
                val shortTerm = BudgetMath.shortTerm(data.budgets, data.txns, java.time.LocalDate.now(), Format.zone)
                val overall = data.budgets.firstOrNull { it.category == Budget.OVERALL && it.period == "MONTHLY" }
                item { Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) { MonthSwitcher(month) { month = it } } }
                if (!summary.hasAny && shortTerm.isEmpty()) {
                    item {
                        LedgerCard {
                            EmptyState("No budgets yet", "Set one limit for all spending, or limits per category: daily, weekly or monthly.")
                            androidx.compose.material3.Button(onClick = { newBudget = true }, modifier = Modifier.fillMaxWidth()) { Text("Set a budget") }
                        }
                    }
                } else {
                    if (summary.hasAny) item { BudgetHero(summary) { overall?.let { editBudget = it } } }
                    if (shortTerm.isNotEmpty()) {
                        item { SectionHeader("Today and this week") }
                        item {
                            LedgerCard(padding = 4.dp) {
                                shortTerm.forEach { line ->
                                    BudgetRow(line) { editBudget = data.budgets.firstOrNull { it.category == line.category } }
                                }
                            }
                        }
                    }
                    if (summary.lines.isNotEmpty()) {
                        item { SectionHeader("Monthly by category") }
                        item {
                            LedgerCard(padding = 4.dp) {
                                summary.lines.forEach { line ->
                                    BudgetRow(line) { editBudget = data.budgets.firstOrNull { it.category == line.category } }
                                }
                            }
                        }
                    }
                    if (summary.unbudgetedMinor > 0 && overall == null) {
                        item {
                            Text(
                                "Spending in categories without a budget: ${Format.money(summary.unbudgetedMinor)}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            }
            1 -> item { BillsSection(data) }
            2, 3 -> {
                val kind = if (section == 2) "FUND" else "GOAL"
                val list = data.funds.filter { it.kind == kind }
                item {
                    Text(
                        if (kind == "FUND") "A fund tracks spending for one purpose, like a wedding or a trip. Assign payments to it from any transaction."
                        else "A goal tracks money you are saving towards a target. Assign deposits to it, or set what is already saved.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                if (list.isEmpty()) {
                    item { LedgerCard { EmptyState(if (kind == "FUND") "No funds yet" else "No goals yet", "Tap + to create one.") } }
                }
                list.forEach { f ->
                    item(key = "f-${f.id}") {
                        FundCard(f, data) { onGo(Route.FundDetail(f.id)) }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(100.dp)) }
    }

    if (newBudget || editBudget != null) {
        BudgetDialog(
            existing = editBudget,
            categories = data.spendCategories.filter { c -> editBudget != null || data.budgets.none { it.category == c } },
            onDismiss = { newBudget = false; editBudget = null }
        )
    }
    if (newBill) ScheduledSheet(data, null) { newBill = false }
    if (newFundKind != null || editFund != null) {
        FundDialog(existing = editFund, kind = editFund?.kind ?: newFundKind!!, onDismiss = { newFundKind = null; editFund = null })
    }
}

@Composable
private fun BudgetHero(s: com.abeernch.ledger.logic.BudgetSummary, onEditOverall: () -> Unit) {
    val over = s.leftMinor < 0
    LedgerCard(padding = 20.dp, onClick = if (s.overallLimitMinor != null) onEditOverall else null) {
        Text(
            (if (over) "Over budget" else "Left to spend") + if (s.overallLimitMinor != null) " · overall budget" else "",
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        BigMoney(kotlin.math.abs(s.leftMinor), if (over) LedgerTheme.colors.warning else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(12.dp))
        Bar(s.fraction)
        Spacer(Modifier.height(8.dp))
        Row {
            Text("${Format.number(s.spentMinor)} of ${Format.number(s.totalMinor)} used", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (s.perDayMinor > 0) Text("≈ ${Format.number(s.perDayMinor)} a day · ${s.daysLeft} days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BudgetRow(line: BudgetLine, onClick: () -> Unit) {
    androidx.compose.material3.Surface(onClick = onClick, color = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIcon(line.category, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (line.category == Budget.OVERALL) "All spending" else line.category) +
                            when (line.period) { "DAILY" -> " · today"; "WEEKLY" -> " · this week"; else -> "" },
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (line.isOver) "${Format.number(-line.leftMinor)} over" else "${Format.number(line.leftMinor)} left" +
                            if (line.carryMinor > 0) " · ${Format.number(line.carryMinor)} carried over" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (line.isOver) LedgerTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(Format.number(line.spentMinor), fontWeight = FontWeight.SemiBold)
                Text(" / ${Format.number(line.availableMinor)}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(10.dp))
            Bar(line.fraction, color = if (line.category == Budget.OVERALL) MaterialTheme.colorScheme.primary else Palette.category(line.category).color)
        }
    }
}

@Composable
private fun FundCard(f: Fund, data: AppData, onClick: () -> Unit) {
    val isGoal = f.kind == "GOAL"
    val value = if (isGoal) com.abeernch.ledger.logic.Locks.goalSaved(f, data.txns, data.locks) else Balances.fundSpent(f, data.txns)
    val count = data.txns.count { it.fundId == f.id }
    LedgerCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(if (isGoal) R.drawable.ic_goal else R.drawable.ic_fund, Color(f.color), 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (isGoal) "Saved" else "Spent") + " · $count transactions",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(Format.money(value), fontWeight = FontWeight.SemiBold)
        }
        f.targetMinor?.let { target ->
            Spacer(Modifier.height(12.dp))
            Bar(if (target > 0) value.toFloat() / target else 0f, color = Color(f.color))
            Spacer(Modifier.height(6.dp))
            Text(
                if (isGoal) "${percent(value, target)}% of ${Format.money(target)}" else "${Format.money(target - value)} left of ${Format.money(target)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun percent(v: Long, of: Long): Int = if (of > 0) (v * 100 / of).toInt() else 0

@Composable
private fun BudgetDialog(existing: Budget?, categories: List<String>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberAppScope()
    var category by remember { mutableStateOf(existing?.category ?: Budget.OVERALL) }
    var amount by remember { mutableStateOf(existing?.let { Format.toInput(it.limitMinor) } ?: "") }
    var rollover by remember { mutableStateOf(existing?.rollover ?: false) }
    var period by remember { mutableStateOf(existing?.period ?: "MONTHLY") }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val minor = Format.parseMinor(amount)
    val label = if (category == Budget.OVERALL) "All spending" else category

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New budget" else "Edit budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (existing == null) {
                    Segmented(listOf("All spending", "One category"), if (category == Budget.OVERALL) 0 else 1) {
                        if (it == 0) category = Budget.OVERALL else picking = true
                    }
                    if (category != Budget.OVERALL) {
                        androidx.compose.material3.OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                            CategoryIcon(category, 24.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(category)
                        }
                    }
                } else {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
                Segmented(listOf("Day", "Week", "Month"), listOf("DAILY", "WEEKLY", "MONTHLY").indexOf(period)) {
                    period = listOf("DAILY", "WEEKLY", "MONTHLY")[it]
                }
                OutlinedTextField(
                    amount, { amount = it }, singleLine = true,
                    label = { Text(when (period) { "DAILY" -> "Daily limit (PKR)"; "WEEKLY" -> "Weekly limit (PKR)"; else -> "Monthly limit (PKR)" }) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                if (period == "MONTHLY" && category != Budget.OVERALL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Roll over unused", style = MaterialTheme.typography.bodyMedium)
                            Text("Add last month's leftover to this month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(rollover, { rollover = it })
                    }
                }
                if (category == Budget.OVERALL && period == "MONTHLY") {
                    Text("Home shows what is left of this each month, with a safe amount per day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (existing != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Remove budget", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = minor != null && minor > 0 && category.isNotBlank(),
                onClick = {
                    val b = Budget(category, minor!!, rollover && period == "MONTHLY", period)
                    scope.launch(Dispatchers.IO) { AppDb.get(ctx).budgets().put(b) }
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (picking) {
        CategorySheet("Budget for", categories, category, { picking = false }) { c ->
            category = c
            picking = false
        }
    }
    if (confirmDelete && existing != null) {
        ConfirmDialog("Remove the $label budget?", "Transactions are not affected.", "Remove", { confirmDelete = false }) {
            scope.launch(Dispatchers.IO) { AppDb.get(ctx).budgets().delete(existing) }
            onDismiss()
        }
    }
}

/** Create or edit a fund (spending pot) or goal (savings target). */
@Composable
fun FundDialog(existing: Fund?, kind: String, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberAppScope()
    val isGoal = kind == "GOAL"
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var target by remember { mutableStateOf(existing?.targetMinor?.let { Format.toInput(it) } ?: "") }
    var start by remember { mutableStateOf(existing?.startMinor?.takeIf { it != 0L }?.let { Format.toInput(it) } ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: Palette.swatches[if (isGoal) 2 else 5]) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text((if (existing == null) "New " else "Edit ") + if (isGoal) "goal" else "fund") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    target, { target = it }, singleLine = true,
                    label = { Text(if (isGoal) "Target amount (optional)" else "Budget for this fund (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                if (isGoal) {
                    OutlinedTextField(
                        start, { start = it }, singleLine = true, label = { Text("Already saved") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                    )
                }
                SwatchRow(color) { color = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    val f = Fund(
                        id = existing?.id ?: 0, name = name.trim(), kind = kind, color = color,
                        targetMinor = Format.parseMinor(target)?.takeIf { it > 0 },
                        startMinor = Format.parseMinor(start) ?: 0L,
                        note = existing?.note, archived = existing?.archived ?: false
                    )
                    scope.launch(Dispatchers.IO) {
                        val dao = AppDb.get(ctx).funds()
                        if (existing == null) dao.insert(f) else dao.update(f)
                    }
                    onDismiss()
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
