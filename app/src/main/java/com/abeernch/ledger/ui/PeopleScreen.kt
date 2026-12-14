package com.abeernch.ledger.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.data.Debt
import com.abeernch.ledger.logic.DebtMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Money lent and borrowed: who owes what, with part payments. */
@Composable
fun PeopleScreen(data: AppData, onBack: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Long?>(null) }

    val openDebts = data.debts.filter { data.remaining(it) > 0 }
    val settled = data.debts.filter { data.remaining(it) == 0L }
    val byPerson = DebtMath.byPerson(data.debts, data.debtPayments)

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("People & debts", onBack) { CircleIconButton(R.drawable.ic_add, "New debt") { adding = true } }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = Gutter)) {
            item {
                LedgerCard(padding = 20.dp) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text("Owed to you", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Format.money(data.owedToMe), style = MaterialTheme.typography.titleLarge, color = LedgerTheme.colors.credit)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("You owe", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(Format.money(data.iOwe), style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    Text(
                        "Loans are kept out of spending and income. Record each repayment, in full or in parts.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            }
            if (byPerson.isNotEmpty()) {
                item { SectionHeader("By person") }
                item {
                    LedgerCard(padding = 4.dp) {
                        byPerson.forEachIndexed { i, (person, net) ->
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                TintedIcon(R.drawable.ic_person, MaterialTheme.colorScheme.primary, 36.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(Format.title(person), fontWeight = FontWeight.SemiBold)
                                    Text(if (net > 0) "Owes you" else "You owe", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(Format.money(kotlin.math.abs(net)), fontWeight = FontWeight.SemiBold, color = if (net > 0) LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface)
                            }
                            if (i < byPerson.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder, modifier = Modifier.padding(horizontal = 12.dp))
                        }
                    }
                }
            }
            item { SectionHeader("Open") }
            item {
                if (openDebts.isEmpty()) LedgerCard { EmptyState("All settled", "Tap + to add a loan, or open a transfer and choose Lent or Borrowed.") }
                else DebtList(openDebts, data) { open = it.id }
            }
            if (settled.isNotEmpty()) {
                item { SectionHeader("Settled") }
                item { DebtList(settled, data) { open = it.id } }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (adding) NewDebtSheet(data) { adding = false }
    open?.let { id -> DebtSheet(id, data) { open = null } }
}

@Composable
private fun DebtList(list: List<Debt>, data: AppData, onClick: (Debt) -> Unit) {
    LedgerCard(padding = 4.dp) {
        list.forEachIndexed { i, d ->
            val left = data.remaining(d)
            val paid = d.amountMinor - left
            Surface(onClick = { onClick(d) }, color = Color.Transparent) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Format.title(d.person), fontWeight = FontWeight.Medium)
                            Text(
                                (if (d.direction == "LENT") "Lent" else "Borrowed") + " ${Format.money(d.amountMinor)} · " + Format.date(d.date) + (d.note?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (left == 0L) "Settled" else Format.money(left), fontWeight = FontWeight.SemiBold,
                                color = if (left == 0L) MaterialTheme.colorScheme.onSurfaceVariant else if (d.direction == "LENT") LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface
                            )
                            if (left > 0 && paid > 0) Text("left", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (paid > 0 && left > 0) {
                        Spacer(Modifier.height(8.dp))
                        Bar(paid.toFloat() / d.amountMinor, color = LedgerTheme.colors.credit)
                        Text("${Format.number(paid)} of ${Format.number(d.amountMinor)} paid back", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (i < list.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

/** One debt: progress, every payment, and buttons to record more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebtSheet(debtId: Long, data: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    val d = data.debts.firstOrNull { it.id == debtId }
    var paying by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (d == null) {
        androidx.compose.runtime.LaunchedEffect(debtId) { onDismiss() }
        return
    }
    val left = data.remaining(d)
    val paid = d.amountMinor - left
    val payments = data.paymentsFor(d)
    val lent = d.direction == "LENT"

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(R.drawable.ic_person, MaterialTheme.colorScheme.primary, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(Format.title(d.person), style = MaterialTheme.typography.titleLarge)
                    Text((if (lent) "You lent " else "You borrowed ") + Format.money(d.amountMinor) + " on " + Format.date(d.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(if (left == 0L) "Settled" else if (lent) "Still owes you" else "You still owe", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BigMoney(left, if (left > 0 && lent) LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(10.dp))
            Bar(if (d.amountMinor > 0) paid.toFloat() / d.amountMinor else 0f, color = LedgerTheme.colors.credit)
            Text("${Format.money(paid)} paid back of ${Format.money(d.amountMinor)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            d.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }

            if (left > 0) {
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { paying = true }, modifier = Modifier.weight(1f)) { Text("Record payment") }
                    OutlinedButton(onClick = {
                        AppScope.launch(Dispatchers.IO) { DebtActions.settleRest(ctx, d.id, null) }
                        snack.show("${Format.title(d.person)} settled", null, null)
                    }, modifier = Modifier.weight(1f)) { Text("Settle all") }
                }
            } else Spacer(Modifier.height(16.dp))

            Text("Payments", style = MaterialTheme.typography.labelLarge)
            if (payments.isEmpty()) Text("None yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            payments.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Format.money(p.amountMinor), fontWeight = FontWeight.SemiBold)
                        Text(
                            Format.date(p.date) + (p.note?.let { " · $it" } ?: "") + (p.txnId?.let { id -> data.txns.firstOrNull { it.id == id }?.let { " · ${data.accountName(it)}" } } ?: ""),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        AppScope.launch(Dispatchers.IO) { DebtActions.deletePayment(ctx, p) }
                        snack.show("Payment removed", null, null)
                    }) { Icon(painterResource(R.drawable.ic_delete), "Remove payment") }
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { confirmDelete = true }) { Text("Delete this debt", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (paying) PaymentSheet(d, left, data) { paying = false }
    if (confirmDelete) {
        ConfirmDialog("Delete this debt?", "Its payments go too. Bank transactions stay in your log.", "Delete", { confirmDelete = false }) {
            AppScope.launch(Dispatchers.IO) { DebtActions.delete(ctx, d) }
            onDismiss()
        }
    }
}

/** Record part (or all) of what is owed. Optionally log the money in an account. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaymentSheet(d: Debt, left: Long, data: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var logIt by remember { mutableStateOf(false) }
    var accountId by remember { mutableStateOf(data.activeAccounts.firstOrNull { it.kind == "CASH" }?.id ?: data.activeAccounts.firstOrNull()?.id) }
    val minor = Format.parseMinor(amount)
    val valid = minor != null && minor > 0 && minor <= left

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).imePadding().navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (d.direction == "LENT") "${Format.title(d.person)} paid back" else "You paid back ${Format.title(d.person)}", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                amount, { amount = it }, label = { Text("Amount (PKR)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(if (minor != null && minor > left) "More than the ${Format.money(left)} left" else "${Format.money(left)} left") },
                isError = minor != null && minor > left,
                textStyle = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (frac in listOf(4, 2)) {
                    androidx.compose.material3.AssistChip(onClick = { amount = Format.toInput(left / frac) }, label = { Text(if (frac == 2) "Half" else "Quarter") })
                }
                androidx.compose.material3.AssistChip(onClick = { amount = Format.toInput(left) }, label = { Text("All ${Format.number(left)}") })
            }
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Also add to an account", style = MaterialTheme.typography.bodyMedium)
                    Text("For cash. Leave off if a bank message already logged it; link that message from its own screen instead.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(logIt, { logIt = it })
            }
            if (logIt) AccountChips(data, accountId) { accountId = it }
            Button(
                enabled = valid,
                onClick = {
                    val m = minor!!
                    onDismiss()
                    AppScope.launch(Dispatchers.IO) { DebtActions.pay(ctx, d.id, m, System.currentTimeMillis(), note, accountId = if (logIt) accountId else null) }
                    snack.show(if (m == left) "${Format.title(d.person)} settled" else "${Format.money(left - m)} still to go", null, null)
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Save payment") }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** New loan typed by hand. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewDebtSheet(data: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val snack = LocalSnack.current
    var lent by remember { mutableStateOf(true) }
    var person by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var logIt by remember { mutableStateOf(false) }
    var accountId by remember { mutableStateOf(data.activeAccounts.firstOrNull { it.kind == "CASH" }?.id ?: data.activeAccounts.firstOrNull()?.id) }
    val minor = Format.parseMinor(amount)
    val people = data.debts.map { Format.title(it.person.trim()) }.distinct()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).imePadding().navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("New debt", style = MaterialTheme.typography.titleLarge)
            Segmented(listOf("I lent", "I borrowed"), if (lent) 0 else 1) { lent = it == 0 }
            OutlinedTextField(person, { person = it }, label = { Text("Person") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (people.isNotEmpty() && person.isBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    people.take(4).forEach { p -> androidx.compose.material3.AssistChip(onClick = { person = p }, label = { Text(p) }) }
                }
            }
            OutlinedTextField(
                amount, { amount = it }, label = { Text("Amount (PKR)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Also add to an account", style = MaterialTheme.typography.bodyMedium)
                    Text("For cash. If a bank transfer already logged it, open that transfer and choose Lent or Borrowed instead.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(logIt, { logIt = it })
            }
            if (logIt) AccountChips(data, accountId) { accountId = it }
            Button(
                enabled = person.isNotBlank() && minor != null && minor > 0,
                onClick = {
                    val m = minor!!
                    val p = person
                    onDismiss()
                    AppScope.launch(Dispatchers.IO) { DebtActions.create(ctx, p, lent, m, System.currentTimeMillis(), note, if (logIt) accountId else null) }
                    snack.show("Saved: ${Format.title(p)} " + if (lent) "owes you ${Format.money(m)}" else "is owed ${Format.money(m)}", null, null)
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Save") }
            Spacer(Modifier.height(16.dp))
        }
    }
}
