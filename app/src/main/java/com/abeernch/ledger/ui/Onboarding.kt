package com.abeernch.ledger.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.R
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Budget
import com.abeernch.ledger.logic.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * First-run setup in four short steps: what Ledger does, access, about you, a budget.
 * Every step can be skipped; Settings has all of it later.
 */
@Composable
fun Onboarding(setup: Setup, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(prefs.myName) }
    var voice by remember { mutableStateOf(prefs.voice) }
    var budget by remember { mutableStateOf("") }

    fun finish() {
        prefs.myName = name
        prefs.voice = voice
        Format.parseMinor(budget)?.takeIf { it > 0 }?.let { b ->
            AppScope.launch(Dispatchers.IO) { AppDb.get(ctx).budgets().put(Budget(Budget.OVERALL, b)) }
        }
        prefs.onboarded = true
        onDone()
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(horizontal = 24.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                repeat(4) { i ->
                    Box(
                        Modifier.height(6.dp).width(if (i == step) 28.dp else 10.dp).clip(CircleShape)
                            .background(if (i <= step) MaterialTheme.colorScheme.primary else LedgerTheme.colors.subtle)
                    )
                }
            }
            TextButton(onClick = { finish() }) { Text("Skip") }
        }

        AnimatedContent(step, Modifier.weight(1f), label = "step") { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.height(24.dp))
                when (s) {
                    0 -> {
                        TintedIcon(R.drawable.ic_wallet, MaterialTheme.colorScheme.primary, 72.dp)
                        Text("Your money, logged for you", style = MaterialTheme.typography.headlineMedium)
                        Feature(R.drawable.ic_chat, "Reads bank texts and app alerts", "Every debit and credit is logged with amount, place and time.")
                        Feature(R.drawable.ic_mic, "Add cash in seconds", "Type or say \"chai 150, rickshaw 300\". Or scan a receipt.")
                        Feature(R.drawable.ic_budget, "Budgets, bills and savings", "Know what is safe to spend today and what is due next.")
                        Feature(R.drawable.ic_lock, "Private by design", "No internet access. Nothing leaves your phone.")
                    }
                    1 -> {
                        Text("Let Ledger read your bank messages", style = MaterialTheme.typography.headlineMedium)
                        Text("Only messages that look like bank alerts are kept. Your chats and other texts are ignored.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Access("Bank texts (SMS)", "Also imports your past bank messages", !setup.needsSms, setup.onSms)
                        Access("Bank app notifications", "For banks that alert through their app", !setup.needsListener, setup.onListener)
                        Access("Alerts and reminders", "Budget warnings and bill reminders", !setup.needsNotifications, setup.onNotifications)
                        Text(
                            "If Android says a setting is restricted: open App info for Ledger, tap ⋮, choose Allow restricted settings, then come back.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    2 -> {
                        Text("About you", style = MaterialTheme.typography.headlineMedium)
                        OutlinedTextField(
                            name, { name = it }, label = { Text("Your name as banks write it") }, singleLine = true,
                            supportingText = { Text("Money you send to yourself is then not counted as spending.") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("How should Ledger talk to you?", style = MaterialTheme.typography.titleMedium)
                        for (v in Voice.all) {
                            Surface(
                                onClick = { voice = v }, shape = RoundedCornerShape(16.dp),
                                color = if (voice == v) LedgerTheme.colors.accentSoft else LedgerTheme.colors.card,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(voice == v, { voice = v })
                                    Column {
                                        Text(Voice.name(v), fontWeight = FontWeight.SemiBold)
                                        Text(Voice.sample(v), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        Text("A monthly budget", style = MaterialTheme.typography.headlineMedium)
                        Text("One number for all spending. Home then shows what is left and a safe amount per day. You can add category budgets later.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            budget, { budget = it }, label = { Text("Monthly budget (PKR)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth()
                        )
                        Text("Leave empty to skip.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) OutlinedButton(onClick = { step-- }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Back") }
            Button(onClick = { if (step < 3) step++ else finish() }, modifier = Modifier.weight(2f).height(52.dp)) {
                Text(if (step < 3) "Continue" else "Start using Ledger")
            }
        }
    }
}

@Composable
private fun Feature(icon: Int, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        TintedIcon(icon, MaterialTheme.colorScheme.primary, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Access(title: String, body: String, granted: Boolean, onAllow: () -> Unit) {
    LedgerCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            if (granted) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(LedgerTheme.colors.credit.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_check), "Allowed", tint = LedgerTheme.colors.credit, modifier = Modifier.size(18.dp))
                }
            } else {
                Button(onClick = onAllow) { Text("Allow") }
            }
        }
    }
}
