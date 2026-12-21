package com.abeernch.ledger.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Txn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

/** Full details of one transaction, with every action. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TxnDetailSheet(
    t: Txn,
    data: AppData,
    onDismiss: () -> Unit,
    onEdit: (Txn) -> Unit,
    onSplit: (Txn) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberAppScope()
    val snack = LocalSnack.current
    var dialog by remember { mutableStateOf<String?>(null) }   // which dialog is open
    val children = data.children(t)
    // A credit can repay money you lent; a debit can repay money you borrowed.
    val repayable = data.openDebts.filter { it.direction == if (t.direction == "CREDIT") "LENT" else "BORROWED" }
    val parent = t.splitParentId?.let { id -> data.txns.firstOrNull { it.id == id } }

    fun io(block: suspend () -> Unit) = scope.launch(Dispatchers.IO) { block() }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) io { Actions.attachReceipt(ctx, t, uri) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryIcon(if (t.isSplit) "Other" else t.category, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(Format.title(t.counterparty ?: Format.channelName(t.channel)), style = MaterialTheme.typography.titleLarge)
                    Text(Format.full(t.timestamp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Amount(t, big = true)
            if (t.isTransfer) Text("Move between your own accounts. Not counted as spending or income.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.isSplit) Text("Split into ${children.size} parts. The parts are counted, not this total.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (com.abeernch.ledger.logic.Money.isRefund(t)) Text("Money back into ${t.category}: it lowers ${t.category} spending (never below zero). Anything beyond that counts as income.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (t.debtId != null) Text("Loan money: not counted as spending or income.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (parent != null) Text("Part of a split from ${Format.title(parent.counterparty ?: "a payment")}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Actions
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!t.isSplit) ActionChip(R.drawable.ic_shopping, "Category") { dialog = "category" }
                ActionChip(R.drawable.ic_fund, if (t.fundId != null) "Change fund" else "Assign to fund") { dialog = "fund" }
                if (parent == null) ActionChip(R.drawable.ic_split, if (t.isSplit) "Edit split" else "Split") { onSplit(t) }
                ActionChip(R.drawable.ic_note, if (t.note != null) "Edit note" else "Note") { dialog = "note" }
                ActionChip(R.drawable.ic_receipt, if (t.receiptPath != null) "Replace receipt" else "Receipt") {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (parent == null) ActionChip(R.drawable.ic_transfer, if (t.isTransfer) "Not own transfer" else "Own transfer") {
                    io { Actions.setTransfer(ctx, t, !t.isTransfer) }
                }
                if (parent == null && t.debtId == null) {
                    ActionChip(R.drawable.ic_person, if (t.direction == "DEBIT") "Lent to someone" else "Borrowed") { dialog = "loan" }
                    if (repayable.isNotEmpty()) ActionChip(R.drawable.ic_check, "Loan repayment") { dialog = "repay" }
                }
                ActionChip(R.drawable.ic_edit, "Edit") { onEdit(t) }
            }

            HorizontalDivider(color = LedgerTheme.colors.cardBorder)
            InfoRow("Account", data.accountName(t) + (t.accountTail?.let { "  ••$it" } ?: ""))
            if (!t.isSplit) InfoRow("Category", t.category, onClick = { dialog = "category" })
            InfoRow("Fund", data.fund(t.fundId)?.name ?: "None", onClick = { dialog = "fund" })
            InfoRow("Type", Format.channelName(t.channel) + if (t.direction == "CREDIT") " · money in" else " · money out")
            t.location?.let { InfoRow("Location", Format.title(it)) }
            t.balanceMinor?.let { InfoRow("Balance after", Format.money(it)) }
            t.feeMinor?.let { InfoRow("Fee", Format.money(it)) }
            t.reference?.let { InfoRow("Reference", it) }
            data.debts.firstOrNull { it.id == t.debtId }?.let { d ->
                val left = data.remaining(d)
                InfoRow(
                    if (d.txnId == t.id) (if (d.direction == "LENT") "Lent to" else "Borrowed from") else "Repayment for",
                    Format.title(d.person) + if (left == 0L) " · settled" else " · ${Format.number(left)} left",
                    onClick = { dialog = "debt" }
                )
            }
            InfoRow("Source", when (t.source) {
                "MANUAL" -> "Added by hand"
                "IMPORT" -> "SMS history"
                "NOTIFICATION" -> "Bank app"
                else -> "SMS"
            } + if (t.isGeneric) " · general rules" else "")

            if (t.note != null) {
                Text("Note", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                Text(t.note, style = MaterialTheme.typography.bodyMedium)
            }

            if (children.isNotEmpty()) {
                Text("Parts", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
                children.forEachIndexed { i, c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CategoryIcon(c.category, 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(c.category + (c.note?.let { " · $it" } ?: ""), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(Format.number(c.amountMinor), fontWeight = FontWeight.SemiBold)
                    }
                    if (i < children.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder)
                }
            }

            t.receiptPath?.let { path ->
                Text("Receipt", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                ReceiptImage(path)
                TextButton(onClick = { io { Actions.removeReceipt(ctx, t) } }) { Text("Remove receipt") }
            }

            if (t.rawText.isNotBlank()) {
                Text("Original message", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                SelectionContainer {
                    Text(t.rawText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { onDismiss(); deleteWithUndo(ctx, scope, snack, t) }, modifier = Modifier.fillMaxWidth()) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    when (dialog) {
        "category" -> CategorySheet(
            "Category", if (t.direction == "CREDIT") data.incomeCategories + data.spendCategories else data.spendCategories + data.incomeCategories,
            t.category, { dialog = null }
        ) { c ->
            dialog = null
            io { Actions.recategorize(ctx, t, c) }
            snack.show("Moved to $c. Future payments to this payee too.", null, null)
        }
        "fund" -> PickerDialog("Assign to fund or goal", data.funds.filter { !it.archived }.map { it.name }, data.fund(t.fundId)?.name, { dialog = null }, noneLabel = "No fund") { name ->
            dialog = null
            io { Actions.assignFund(ctx, t, data.funds.firstOrNull { it.name == name }?.id) }
        }
        "note" -> TextDialog("Note", t.note ?: "", "Save", { dialog = null }) { text ->
            dialog = null
            io { Actions.setNote(ctx, t, text) }
        }
        "repay" -> {
            val labels = repayable.map { d -> "${Format.title(d.person)} · ${Format.number(data.remaining(d))} left" }
            PickerDialog(if (t.direction == "CREDIT") "Who paid you back?" else "Whom did you pay back?", labels, null, { dialog = null }) { pick ->
                dialog = null
                val d = repayable.getOrNull(labels.indexOf(pick))
                if (d != null) {
                    val apply = minOf(t.amountMinor, data.remaining(d))
                    io { DebtActions.pay(ctx, d.id, apply, t.timestamp, null, txn = t) }
                    val left = data.remaining(d) - apply
                    snack.show(if (left == 0L) "${Format.title(d.person)} settled" else "${Format.money(left)} still to go", null, null)
                }
            }
        }
        "debt" -> t.debtId?.let { id -> DebtSheet(id, data) { dialog = null } }
        "loan" -> TextDialog(
            if (t.direction == "DEBIT") "Who did you lend to?" else "Who did you borrow from?",
            Format.title(t.counterparty ?: ""), "Save", { dialog = null }
        ) { person ->
            dialog = null
            if (person.isNotBlank()) {
                io { Actions.markAsLoan(ctx, t, person) }
                snack.show("Saved as a loan. Record repayments under People & debts.", null, null)
            }
        }
    }
}

@Composable
private fun ActionChip(icon: Int, label: String, onClick: () -> Unit) {
    FilterChip(
        selected = false, onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(16.dp)) }
    )
}

@Composable
private fun ReceiptImage(path: String) {
    var bmp by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bmp = withContext(Dispatchers.IO) {
            // Decode at a reduced size so large photos do not use much memory.
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }
    }
    bmp?.let {
        Image(
            it, "Receipt photo", contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(16.dp))
        )
    }
}

@Composable
fun TextDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Split one payment into parts with their own categories. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitSheet(t: Txn, data: AppData, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberAppScope()

    class PartState(amount: String, category: String) {
        var amount by mutableStateOf(amount)
        var category by mutableStateOf(category)
    }

    val existing = data.children(t)
    val parts = remember {
        mutableStateListOf<PartState>().apply {
            if (existing.isNotEmpty()) existing.forEach { add(PartState(Format.toInput(it.amountMinor), it.category)) }
            else {
                add(PartState(Format.toInput(t.amountMinor), t.category))
                add(PartState("", Categorizer.OTHER))
            }
        }
    }
    var picking by remember { mutableStateOf<Int?>(null) }

    val sum = parts.sumOf { Format.parseMinor(it.amount) ?: 0L }
    val remaining = t.amountMinor - sum
    val valid = remaining == 0L && parts.all { (Format.parseMinor(it.amount) ?: 0L) > 0 } && parts.size >= 2

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Split ${Format.money(t.amountMinor)}", style = MaterialTheme.typography.titleLarge)
            Text("Give each part an amount and a category. Parts must add up to the total.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            parts.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        p.amount, { p.amount = it }, singleLine = true, label = { Text("Amount") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { picking = i }, modifier = Modifier.weight(1.3f).height(56.dp), shape = RoundedCornerShape(12.dp)) {
                        Text(p.category, maxLines = 1)
                    }
                    if (parts.size > 2) {
                        IconButton(onClick = { parts.removeAt(i) }) { Icon(painterResource(R.drawable.ic_close), "Remove part") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { parts.add(PartState(if (remaining > 0) Format.toInput(remaining) else "", Categorizer.OTHER)) }) { Text("+ Add part") }
                Spacer(Modifier.weight(1f))
                Text(
                    if (remaining == 0L) "Adds up" else if (remaining > 0) "${Format.number(remaining)} left" else "${Format.number(-remaining)} too much",
                    color = if (remaining == 0L) LedgerTheme.colors.credit else LedgerTheme.colors.warning,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Button(
                enabled = valid,
                onClick = {
                    val list = parts.map { Actions.Part(Format.parseMinor(it.amount)!!, it.category, null) }
                    scope.launch(Dispatchers.IO) { Actions.split(ctx, t, list) }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text("Save split") }
            if (existing.isNotEmpty()) {
                OutlinedButton(onClick = { scope.launch(Dispatchers.IO) { Actions.split(ctx, t, emptyList()) }; onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Undo split")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    picking?.let { i ->
        CategorySheet("Category", data.spendCategories, parts[i].category, { picking = null }) { c ->
            parts[i].category = c
            picking = null
        }
    }
}

/** Deletes now and offers Undo, instead of asking "are you sure?" first. */
fun deleteWithUndo(ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, snack: Snack, t: Txn) {
    scope.launch {
        val gone = withContext(Dispatchers.IO) { Actions.delete(ctx, t) }
        snack.show("Deleted ${Format.title(t.counterparty ?: "transaction")}", "Undo") {
            scope.launch(Dispatchers.IO) { Actions.restore(ctx, gone) }
        }
    }
}
