package com.abeernch.ledger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.alerts.RecurringRunner
import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Scheduled
import com.abeernch.ledger.logic.Recurring
import com.abeernch.ledger.logic.RecurringItem
import com.abeernch.ledger.logic.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Plan → Bills: recurring items, what is due, and suggestions from payment history. */
@Composable
fun BillsSection(data: AppData) {
    var editing by remember { mutableStateOf<Scheduled?>(null) }
    var adding by remember { mutableStateOf<RecurringItem?>(null) }
    var addingNew by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val active = data.scheduled.filter { it.active }.sortedBy { it.nextDue }
    val paused = data.scheduled.filter { !it.active }
    val names = data.scheduled.map { it.name.uppercase() }.toSet()
    val suggestions = remember(data.txns, data.scheduled) {
        Recurring.detect(data.txns, today, Format.zone).filter { it.name.uppercase() !in names }
    }
    val monthlyOut = active.filter { it.direction == "DEBIT" }.sumOf { Schedule.perMonth(it) }
    val monthlyIn = active.filter { it.direction == "CREDIT" }.sumOf { Schedule.perMonth(it) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LedgerCard(padding = 20.dp) {
            Text("Fixed costs per month", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BigMoney(monthlyOut, MaterialTheme.colorScheme.onSurface)
            if (monthlyIn > 0) Text("Regular income ${Format.money(monthlyIn)} a month", style = MaterialTheme.typography.bodySmall, color = LedgerTheme.colors.credit)
            Text(
                "Cash items are recorded on their due date. Bank bills are marked paid when the bank's message arrives.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        if (active.isEmpty()) {
            LedgerCard {
                EmptyState("No recurring items", "Add rent, internet, school fees or your salary once.")
                Button(onClick = { addingNew = true }, modifier = Modifier.fillMaxWidth()) { Text("Add recurring item") }
            }
        } else {
            SectionHeader("Coming up")
            LedgerCard(padding = 4.dp) {
                active.forEachIndexed { i, s ->
                    ScheduledRow(s, today) { editing = s }
                    if (i < active.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            SectionHeader("Spotted in your payments")
            LedgerCard(padding = 4.dp) {
                suggestions.forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CategoryIcon(r.category, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Format.title(r.name), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("≈ ${Format.number(r.typicalMinor)} around the ${r.dayOfMonth}${Format.ordinal(r.dayOfMonth)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { adding = r }) { Text("Track") }
                    }
                    if (i < suggestions.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder, modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
        }

        if (paused.isNotEmpty()) {
            SectionHeader("Paused")
            LedgerCard(padding = 4.dp) {
                paused.forEach { s -> ScheduledRow(s, today) { editing = s } }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (addingNew) ScheduledSheet(data, null) { addingNew = false }
    editing?.let { s -> ScheduledSheet(data, s) { editing = null } }
    adding?.let { r ->
        ScheduledSheet(
            data, null,
            seed = Scheduled(
                name = Format.title(r.name), amountMinor = r.typicalMinor, direction = "DEBIT", category = r.category,
                frequency = "MONTHLY", anchorDay = r.dayOfMonth, nextDue = r.nextDate.toEpochDay(), mode = "BILL",
                matchKeyword = r.name.uppercase().split(" ").firstOrNull { it.length >= 3 } ?: r.name.uppercase()
            )
        ) { adding = null }
    }
}

@Composable
private fun ScheduledRow(s: Scheduled, today: LocalDate, onClick: () -> Unit) {
    val due = LocalDate.ofEpochDay(s.nextDue)
    val days = due.toEpochDay() - today.toEpochDay()
    Surface(onClick = onClick, color = Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(s.category, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (s.mode == "AUTO") "Auto · " else "Bill · ") + Schedule.frequencyName(s.frequency).lowercase(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    (if (s.direction == "CREDIT") "+" else "") + Format.number(s.amountMinor), fontWeight = FontWeight.SemiBold,
                    color = if (s.direction == "CREDIT") LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface
                )
                if (s.active) {
                    Text(
                        when {
                            days < 0 -> "Overdue ${-days}d"
                            days == 0L -> "Due today"
                            days == 1L -> "Tomorrow"
                            days < 7 -> "In $days days"
                            else -> Format.date(due)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (days <= 1) LedgerTheme.colors.warning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text("Paused", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Create or edit a recurring item. [seed] pre-fills a new item, e.g. from a suggestion. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledSheet(data: AppData, existing: Scheduled?, seed: Scheduled? = null, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val base = existing ?: seed
    var name by remember { mutableStateOf(base?.name ?: "") }
    var amount by remember { mutableStateOf(base?.amountMinor?.let { Format.toInput(it) } ?: "") }
    var credit by remember { mutableStateOf(base?.direction == "CREDIT") }
    var category by remember { mutableStateOf(base?.category ?: Categorizer.BILLS) }
    var accountId by remember { mutableStateOf(base?.accountId ?: data.activeAccounts.firstOrNull { it.kind == "CASH" }?.id ?: data.activeAccounts.firstOrNull()?.id) }
    var frequency by remember { mutableStateOf(base?.frequency ?: "MONTHLY") }
    var day by remember { mutableStateOf((base?.anchorDay ?: LocalDate.now().dayOfMonth).toString()) }
    var mode by remember { mutableStateOf(base?.mode ?: "BILL") }
    var keyword by remember { mutableStateOf(base?.matchKeyword ?: "") }
    var remind by remember { mutableStateOf((base?.remindDaysBefore ?: 1).toString()) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val minor = Format.parseMinor(amount)
    val weekly = frequency == "WEEKLY"
    val anchor = day.toIntOrNull()?.coerceIn(1, if (weekly) 7 else 31)
    val valid = name.isNotBlank() && minor != null && minor > 0 && anchor != null

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (existing == null) "Recurring item" else "Edit ${existing.name}", style = MaterialTheme.typography.titleLarge)
            Segmented(listOf("Payment", "Income"), if (credit) 1 else 0) {
                credit = it == 1
                if (credit) category = Categorizer.INCOME else if (category == Categorizer.INCOME) category = Categorizer.BILLS
            }
            OutlinedTextField(name, { name = it }, label = { Text("Name, e.g. House rent") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                amount, { amount = it }, label = { Text("Amount (PKR)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(12.dp)) {
                CategoryIcon(category, 24.dp)
                Spacer(Modifier.width(10.dp))
                Text(category, Modifier.weight(1f))
            }
            Segmented(listOf("Weekly", "Monthly", "3 months", "Yearly"), listOf("WEEKLY", "MONTHLY", "QUARTERLY", "YEARLY").indexOf(frequency)) {
                val f = listOf("WEEKLY", "MONTHLY", "QUARTERLY", "YEARLY")[it]
                if ((f == "WEEKLY") != weekly) day = "1"
                frequency = f
            }
            OutlinedTextField(
                day, { day = it.filter { c -> c.isDigit() }.take(2) }, singleLine = true,
                label = { Text(if (weekly) "Day of week (1 = Monday … 7 = Sunday)" else "Day of month (1 to 31)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
            )
            AccountChips(data, accountId, "Account") { accountId = it }

            Text("How it is recorded", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Segmented(listOf("Bill (bank pays)", "Auto-record"), if (mode == "AUTO") 1 else 0) { mode = if (it == 1) "AUTO" else "BILL" }
            if (mode == "BILL") {
                OutlinedTextField(
                    keyword, { keyword = it }, singleLine = true,
                    label = { Text("Bank message contains (e.g. IESCO)") },
                    supportingText = { Text("When a payment to this arrives near the due date, the bill is marked paid.") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    remind, { remind = it.filter { c -> c.isDigit() }.take(2) }, singleLine = true,
                    label = { Text("Remind days before") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text("Recorded automatically on the due date. Good for cash rent, a maid's salary, or standing orders without an SMS.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Button(
                enabled = valid,
                onClick = {
                    val first = if (existing != null && existing.frequency == frequency && existing.anchorDay == anchor) LocalDate.ofEpochDay(existing.nextDue)
                        else base?.takeIf { existing == null && it.nextDue > 0 && it.anchorDay == anchor }?.let { LocalDate.ofEpochDay(it.nextDue) }
                        ?: Schedule.first(LocalDate.now(), frequency, anchor!!)
                    val s = (existing ?: Scheduled(name = "", amountMinor = 0, direction = "DEBIT", category = "", frequency = "MONTHLY", anchorDay = 1, nextDue = 0, mode = "BILL")).copy(
                        name = name.trim(), amountMinor = minor!!, direction = if (credit) "CREDIT" else "DEBIT", category = category,
                        accountId = accountId, frequency = frequency, anchorDay = anchor!!, nextDue = first.toEpochDay(), mode = mode,
                        matchKeyword = keyword.trim().ifEmpty { null }, remindDaysBefore = remind.toIntOrNull() ?: 1
                    )
                    onDismiss()
                    AppScope.launch(Dispatchers.IO) {
                        val dao = AppDb.get(ctx).scheduled()
                        if (existing == null) dao.insert(s) else dao.update(s)
                        RecurringRunner.run(ctx)
                    }
                    snack.show("${s.name}: next on ${Format.date(first)}", null, null)
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Save") }

            if (existing != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (existing.mode == "BILL" && existing.active) {
                        OutlinedButton(onClick = {
                            onDismiss()
                            AppScope.launch(Dispatchers.IO) { RecurringRunner.markPaid(ctx, existing, null, LocalDate.now()) }
                            snack.show("${existing.name} marked paid", null, null)
                        }, modifier = Modifier.weight(1f)) { Text("Mark paid") }
                    }
                    OutlinedButton(onClick = {
                        onDismiss()
                        AppScope.launch(Dispatchers.IO) { AppDb.get(ctx).scheduled().update(existing.copy(active = !existing.active)) }
                    }, modifier = Modifier.weight(1f)) { Text(if (existing.active) "Pause" else "Resume") }
                }
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (picking) {
        CategorySheet("Category", if (credit) data.incomeCategories else data.spendCategories, category, { picking = false }) { category = it; picking = false }
    }
    if (confirmDelete && existing != null) {
        ConfirmDialog("Delete ${existing.name}?", "Transactions it already recorded stay in the log.", "Delete", { confirmDelete = false }) {
            AppScope.launch(Dispatchers.IO) { AppDb.get(ctx).scheduled().delete(existing) }
            onDismiss()
        }
    }
}
