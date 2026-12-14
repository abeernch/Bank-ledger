package com.abeernch.ledger.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.R
import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.logic.QuickParse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** The + button: four ways to add. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMenuSheet(
    onDismiss: () -> Unit,
    onType: () -> Unit,
    onVoice: () -> Unit,
    onScan: () -> Unit,
    onManual: () -> Unit,
    onRecurring: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile(R.drawable.ic_keyboard, "Enter", "Number pad", MaterialTheme.colorScheme.primary, Modifier.weight(1f)) { onDismiss(); onManual() }
                ActionTile(R.drawable.ic_chat, "Type it", "\"chai 150, taxi 800\"", Color(0xFF2563EB), Modifier.weight(1f)) { onDismiss(); onType() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionTile(R.drawable.ic_mic, "Say it", "Speak your expenses", Color(0xFFDB2777), Modifier.weight(1f)) { onDismiss(); onVoice() }
                ActionTile(R.drawable.ic_camera, "Scan receipt", "Reads total and shop", Color(0xFFEA580C), Modifier.weight(1f)) { onDismiss(); onScan() }
            }
            Surface(
                onClick = { onDismiss(); onRecurring() }, shape = RoundedCornerShape(16.dp),
                color = LedgerTheme.colors.subtle, modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_repeat), null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Recurring or bill", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text("Rent, internet, salary: set once", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Starts the phone's own voice typing and returns what was said. */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
    }
    return {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what you spent, e.g. chai 150, taxi 800")
        try { launcher.launch(i) } catch (e: ActivityNotFoundException) {
            android.widget.Toast.makeText(ctx, "Voice typing is not available on this phone.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

/** Type or speak several entries at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAddSheet(data: AppData, startWithVoice: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val snack = LocalSnack.current
    val haptics = LocalHapticFeedback.current
    var text by remember { mutableStateOf("") }
    var accountId by remember { mutableStateOf(defaultAccount(data, prefs)) }
    val overrides = remember { mutableStateMapOf<Int, String>() }
    var picking by remember { mutableStateOf<Int?>(null) }
    val voice = rememberVoiceInput { said -> text = if (text.isBlank()) said else "$text, $said" }
    LaunchedEffect(Unit) { if (startWithVoice) voice() }

    val rules = remember(data.rules) { data.rules.map { it.keyword to it.category } }
    val items = remember(text, rules, data.accounts) { QuickParse.parse(text, rules, data.activeAccounts.map { it.name }) }
        .mapIndexed { i, q -> overrides[i]?.let { q.copy(category = it) } ?: q }
    val out = items.filter { !it.credit }.sumOf { it.amountMinor }
    val inn = items.filter { it.credit }.sumOf { it.amountMinor }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Quick add", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                text, { text = it; overrides.clear() },
                placeholder = { Text("chai 150, careem 820, +salary 2.5 lakh") },
                minLines = 2, shape = RoundedCornerShape(16.dp),
                trailingIcon = { IconButton(onClick = voice) { Icon(painterResource(R.drawable.ic_mic), "Speak", tint = MaterialTheme.colorScheme.primary) } },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Separate entries with commas or \"and\". Works with 2k, 1.5 lakh, + for money in, and \"yesterday\".",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AccountChips(data, accountId) { accountId = it }

            if (items.isNotEmpty()) {
                LedgerCard(padding = 4.dp) {
                    items.forEachIndexed { i, q ->
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.clickable { picking = i }) { CategoryIcon(q.category, 38.dp) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(q.description, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(q.category, q.accountName, if (q.daysAgo == 1) "Yesterday" else if (q.daysAgo > 1) "${q.daysAgo} days ago" else null).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { picking = i }
                                )
                            }
                            Text(
                                (if (q.credit) "+" else "−") + Format.number(q.amountMinor), fontWeight = FontWeight.SemiBold,
                                color = if (q.credit) LedgerTheme.colors.credit else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (i < items.lastIndex) HorizontalDivider(color = LedgerTheme.colors.cardBorder, modifier = Modifier.padding(horizontal = 10.dp))
                    }
                }
                Text("Tap an icon to change its category.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Button(
                enabled = items.isNotEmpty() && accountId != null,
                onClick = {
                    val toSave = items
                    val acc = accountId!!
                    prefs.lastAccountId = acc
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDismiss()
                    AppScope.launch {
                        val ids = withContext(Dispatchers.IO) { AddActions.saveQuick(ctx, toSave, data, acc) }
                        snack.show("Added ${ids.size} " + if (ids.size == 1) "entry" else "entries", "Undo") {
                            AppScope.launch(Dispatchers.IO) { Actions.deleteIds(ctx, ids) }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp)
            ) {
                Text(
                    if (items.isEmpty()) "Add" else "Add ${items.size} · " +
                        listOfNotNull(if (out > 0) "−${Format.number(out)}" else null, if (inn > 0) "+${Format.number(inn)}" else null).joinToString("  ")
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    picking?.let { i ->
        CategorySheet("Category", data.spendCategories + data.incomeCategories, items.getOrNull(i)?.category, { picking = null }) { c ->
            overrides[i] = c
            picking = null
        }
    }
}

/** Last used account, else Cash, else the first account. */
fun defaultAccount(data: AppData, prefs: Prefs): Long? =
    data.activeAccounts.firstOrNull { it.id == prefs.lastAccountId }?.id
        ?: data.activeAccounts.firstOrNull { it.kind == "CASH" }?.id
        ?: data.activeAccounts.firstOrNull()?.id

@Composable
fun AccountChips(data: AppData, selected: Long?, label: String? = null, exclude: Long? = null, onPick: (Long) -> Unit) {
    Column {
        if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(data.activeAccounts.filter { it.id != exclude }, key = { it.id }) { a ->
                FilterChip(
                    selected = a.id == selected, onClick = { onPick(a.id) },
                    label = { Text(a.name) },
                    leadingIcon = { ColorDot(Color(a.color), 8.dp) }
                )
            }
        }
    }
}

/** Values to start the entry screen with, e.g. from a scanned receipt. */
data class Prefill(
    val amountMinor: Long? = null,
    val payee: String? = null,
    val date: LocalDate? = null,
    val receiptPath: String? = null,
    val credit: Boolean = false
)

/**
 * Add or edit one transaction: amount on a number pad, category grid, account chips.
 * Mode Transfer moves money between two of your accounts.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntrySheet(data: AppData, editing: Txn?, prefill: Prefill? = null, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val snack = LocalSnack.current
    val haptics = LocalHapticFeedback.current

    // 0 = out, 1 = in, 2 = transfer
    var mode by remember { mutableStateOf(if (editing?.direction == "CREDIT" || prefill?.credit == true) 1 else 0) }
    var amount by remember { mutableStateOf((editing?.amountMinor ?: prefill?.amountMinor)?.let { Format.toInput(it) } ?: "") }
    var accountId by remember { mutableStateOf(editing?.accountId ?: defaultAccount(data, prefs)) }
    var toAccountId by remember { mutableStateOf<Long?>(null) }
    var category by remember { mutableStateOf(editing?.category ?: if (prefill?.credit == true) Categorizer.INCOME else null) }
    var payee by remember { mutableStateOf(editing?.counterparty ?: prefill?.payee ?: "") }
    var note by remember { mutableStateOf(editing?.note ?: "") }
    var fundId by remember { mutableStateOf(editing?.fundId) }
    var timestamp by remember {
        mutableStateOf(
            editing?.timestamp ?: prefill?.date?.let { it.atTime(LocalTime.NOON).atZone(Format.zone).toInstant().toEpochMilli() }
                ?: System.currentTimeMillis()
        )
    }
    var dialog by remember { mutableStateOf<String?>(null) }

    // A payee typed before picking a category suggests one.
    val rules = remember(data.rules) { data.rules.map { it.keyword to it.category } }
    val suggested = if (payee.isNotBlank()) QuickParse.guessCategory(payee, mode == 1, rules) else null
    val effectiveCategory = category ?: suggested?.takeIf { it != Categorizer.OTHER } ?: if (mode == 1) Categorizer.INCOME else null

    val minor = Format.parseMinor(amount) ?: 0L
    val valid = minor > 0 && accountId != null && when (mode) {
        2 -> toAccountId != null && toAccountId != accountId
        else -> effectiveCategory != null
    }
    val cats = if (mode == 1) data.incomeCategories else data.spendCategories

    fun save() {
        val acc = accountId ?: return
        prefs.lastAccountId = acc
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onDismiss()
        AppScope.launch {
            if (mode == 2) {
                val ids = withContext(Dispatchers.IO) { Actions.addTransfer(ctx, minor, acc, toAccountId!!, timestamp, note) }
                snack.show("Moved ${Format.money(minor)}", "Undo") { AppScope.launch(Dispatchers.IO) { Actions.deleteIds(ctx, ids) } }
                return@launch
            }
            val e = Actions.Entry(minor, mode == 1, acc, effectiveCategory!!, payee, timestamp, note, fundId, prefill?.receiptPath)
            if (editing != null) {
                withContext(Dispatchers.IO) { Actions.update(ctx, editing, e) }
                snack.show("Saved", null, null)
            } else {
                val id = withContext(Dispatchers.IO) { Actions.addManual(ctx, e) }
                snack.show("Added ${Format.money(minor)} · ${effectiveCategory}", "Undo") {
                    AppScope.launch(Dispatchers.IO) { Actions.deleteIds(ctx, listOf(id)) }
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Segmented(if (editing == null) listOf("Money out", "Money in", "Transfer") else listOf("Money out", "Money in"), mode) {
                    mode = it
                    if (category == Categorizer.INCOME && it == 0) category = null
                }

                // The amount, large
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
                    Text("PKR", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (amount.isEmpty()) "0" else Format.number(minor) + if (amount.endsWith(".")) "." else "",
                        fontSize = 44.sp, fontWeight = FontWeight.Bold,
                        color = when {
                            amount.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                            mode == 1 -> LedgerTheme.colors.credit
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        style = MaterialTheme.typography.displaySmall
                    )
                }

                if (mode == 2) {
                    AccountChips(data, accountId, "From") { accountId = it }
                    AccountChips(data, toAccountId, "To", exclude = accountId) { toAccountId = it }
                    Text("Moves between your own accounts are not counted as spending.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Category", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = { dialog = "category" }) { Text("All") }
                    }
                    val shown = (listOfNotNull(effectiveCategory) + cats).distinct().take(12)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(shown) { c ->
                            Box(Modifier.width(78.dp)) { CategoryCell(c, c == effectiveCategory) { category = c } }
                        }
                    }
                    if (mode == 1 && effectiveCategory != null && effectiveCategory != Categorizer.INCOME && effectiveCategory != Categorizer.TRANSFERS) {
                        Text(
                            "Money back into $effectiveCategory: it lowers $effectiveCategory spending instead of counting as income. Tap All to pick any category.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                        )
                    } else if (mode == 1) {
                        Text("Got money back for something? Pick its category (tap All) and it nets off that spending.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AccountChips(data, accountId, "Account") { accountId = it }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AssistChip(onClick = { dialog = "date" }, label = { Text(Format.dayHeader(timestamp)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_calendar), null, Modifier.size(16.dp)) })
                    if (mode != 2) {
                        AssistChip(onClick = { dialog = "payee" }, label = { Text(payee.ifBlank { if (mode == 1) "From who" else "Paid to" }, maxLines = 1) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_person), null, Modifier.size(16.dp)) })
                    }
                    AssistChip(onClick = { dialog = "note" }, label = { Text(note.ifBlank { "Note" }, maxLines = 1) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_note), null, Modifier.size(16.dp)) })
                    if (mode != 2 && data.funds.any { !it.archived }) {
                        AssistChip(onClick = { dialog = "fund" }, label = { Text(data.fund(fundId)?.name ?: "Fund") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_fund), null, Modifier.size(16.dp)) })
                    }
                    if (prefill?.receiptPath != null) {
                        AssistChip(onClick = {}, label = { Text("Receipt attached") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_receipt), null, Modifier.size(16.dp)) })
                    }
                }
            }

            NumberPad(
                onKey = { k ->
                    amount = when (k) {
                        "⌫" -> amount.dropLast(1)
                        "." -> if (amount.contains('.')) amount else (amount.ifEmpty { "0" } + ".")
                        else -> {
                            val next = if (amount == "0") k else amount + k
                            val decimals = next.substringAfter('.', "")
                            if (next.contains('.') && decimals.length > 2) amount
                            else if (next.substringBefore('.').length > 10) amount
                            else next
                        }
                    }
                },
                onClear = { amount = "" },
                saveLabel = if (editing != null) "Save" else "Add",
                saveEnabled = valid,
                onSave = { save() }
            )
        }
    }

    when (dialog) {
        "category" -> CategorySheet("Category", cats + if (mode == 1) data.spendCategories else data.incomeCategories, effectiveCategory, { dialog = null }) { c ->
            category = c; dialog = null
        }
        "payee" -> TextDialog(if (mode == 1) "From who" else "Paid to", payee, "OK", { dialog = null }) { payee = it.trim(); dialog = null }
        "note" -> TextDialog("Note", note, "OK", { dialog = null }) { note = it; dialog = null }
        "fund" -> PickerDialog("Fund or goal", data.funds.filter { !it.archived }.map { it.name }, data.fund(fundId)?.name, { dialog = null }, noneLabel = "No fund") { name ->
            fundId = data.funds.firstOrNull { it.name == name }?.id; dialog = null
        }
        "date" -> {
            val state = rememberDatePickerState(
                initialSelectedDateMillis = Format.localDate(timestamp).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            )
            DatePickerDialog(
                onDismissRequest = { dialog = null },
                confirmButton = {
                    TextButton(onClick = {
                        state.selectedDateMillis?.let { utc ->
                            val day = Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()
                            val time = Instant.ofEpochMilli(timestamp).atZone(Format.zone).toLocalTime()
                            timestamp = day.atTime(time).atZone(Format.zone).toInstant().toEpochMilli()
                        }
                        dialog = null
                    }) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } }
            ) { DatePicker(state) }
        }
    }
}

/** Calculator-style keypad with a tall Add button. */
@Composable
private fun NumberPad(onKey: (String) -> Unit, onClear: () -> Unit, saveLabel: String, saveEnabled: Boolean, onSave: () -> Unit) {
    val c = LedgerTheme.colors
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "00"))
    Row(Modifier.fillMaxWidth().background(c.subtle).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in r) Key(k, Modifier.weight(1f)) { if (k == "00") { onKey("0"); onKey("0") } else onKey(k) }
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                shape = RoundedCornerShape(14.dp), color = c.card,
                modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
                    .then(Modifier.clickable { onKey("⌫" ) })
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_backspace), "Delete digit") }
            }
            Surface(
                shape = RoundedCornerShape(14.dp), color = c.card,
                modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClear)
            ) {
                Box(contentAlignment = Alignment.Center) { Text("C", fontWeight = FontWeight.SemiBold, fontSize = 18.sp) }
            }
            Button(
                onClick = onSave, enabled = saveEnabled, shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp)
            ) { Text(saveLabel, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = LedgerTheme.colors.card,
        modifier = modifier.height(52.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) { Text(label, fontSize = 22.sp, fontWeight = FontWeight.Medium) }
    }
}
