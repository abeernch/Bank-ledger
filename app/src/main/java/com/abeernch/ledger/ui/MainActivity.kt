package com.abeernch.ledger.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.abeernch.ledger.Prefs
import com.abeernch.ledger.R
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.ingest.HistoryImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screens opened on top of the tabs. */
sealed interface Route {
    data object Settings : Route
    data object Review : Route
    data object Rules : Route
    data object People : Route
    data object Categories : Route
    data class FundDetail(val id: Long) : Route
}

private data class Tab(val label: String, val icon: Int)

// Four tabs around a centre + button.
private val tabs = listOf(
    Tab("Home", R.drawable.ic_home),
    Tab("Activity", R.drawable.ic_activity),
    Tab("Plan", R.drawable.ic_budget),
    Tab("Accounts", R.drawable.ic_wallet)
)

class MainActivity : FragmentActivity() {

    private lateinit var prefs: Prefs

    // Re-checked whenever the app comes to the front, since access is granted in system Settings.
    private var smsGranted by mutableStateOf(false)
    private var listenerEnabled by mutableStateOf(false)
    private var notificationsAllowed by mutableStateOf(true)

    private var theme by mutableStateOf("SYSTEM")
    private var appLock by mutableStateOf(false)
    private var locked by mutableStateOf(false)
    private var backgroundedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        theme = prefs.theme
        appLock = prefs.appLock
        locked = appLock && lockAvailable()
        setContent {
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LedgerTheme(dark) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (locked) LockScreen { authenticate { locked = false } } else Root()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        smsGranted = hasPermission(Manifest.permission.RECEIVE_SMS) && hasPermission(Manifest.permission.READ_SMS)
        listenerEnabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        notificationsAllowed = Build.VERSION.SDK_INT < 33 || hasPermission(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Lock again after 30 seconds away.
        if (appLock && backgroundedAt > 0 && System.currentTimeMillis() - backgroundedAt > 30_000 && lockAvailable()) locked = true
    }

    private fun hasPermission(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun lockAvailable(): Boolean =
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** Fingerprint, face, or the phone's PIN/pattern. */
    private fun authenticate(onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Ledger")
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }

    @Composable
    private fun Root() {
        val ctx = this
        val db = remember { AppDb.get(ctx) }
        val txns by db.txns().all().collectAsState(initial = emptyList())
        val accounts by db.accounts().all().collectAsState(initial = emptyList())
        val funds by db.funds().all().collectAsState(initial = emptyList())
        val budgets by db.budgets().all().collectAsState(initial = emptyList())
        val debts by db.debts().all().collectAsState(initial = emptyList())
        val rules by db.rules().all().collectAsState(initial = emptyList())
        val unparsed by db.unparsed().all().collectAsState(initial = emptyList())
        val locks by db.locks().all().collectAsState(initial = emptyList())
        val lockEvents by db.lockEvents().all().collectAsState(initial = emptyList())
        val scheduled by db.scheduled().all().collectAsState(initial = emptyList())
        val categoryStyles by db.categoryStyles().all().collectAsState(initial = emptyList())
        val debtPayments by db.debtPayments().all().collectAsState(initial = emptyList())
        val data = remember(txns, accounts, funds, budgets, debts, rules, unparsed, locks, lockEvents, scheduled, categoryStyles, debtPayments) {
            Palette.custom = categoryStyles.associate { it.name to Palette.CategoryStyle(Palette.iconFor(it.iconKey), androidx.compose.ui.graphics.Color(it.color)) }
            AppData(txns, accounts, funds, budgets, debts, rules, unparsed, locks, lockEvents, scheduled, categoryStyles, debtPayments)
        }

        var tab by rememberSaveable { mutableStateOf(0) }
        val stack = remember { mutableStateListOf<Route>() }
        var openTxnId by remember { mutableStateOf<Long?>(null) }
        var editing by remember { mutableStateOf<Txn?>(null) }
        var adding by remember { mutableStateOf(false) }
        var splitting by remember { mutableStateOf<Txn?>(null) }
        var addMenu by remember { mutableStateOf(false) }
        var quickAdd by remember { mutableStateOf<Boolean?>(null) }     // true = start with voice
        var prefill by remember { mutableStateOf<Prefill?>(null) }
        var recurringNew by remember { mutableStateOf(false) }
        var scanning by remember { mutableStateOf(false) }
        var planSection by rememberSaveable { mutableStateOf(0) }
        var insights by rememberSaveable { mutableStateOf(false) }
        var addBudget by remember { mutableStateOf(false) }
        var onboarding by remember { mutableStateOf(!prefs.onboarded) }
        val snackHost = remember { SnackbarHostState() }
        val snack = remember {
            Snack { message, action, onAction ->
                AppScope.launch {
                    snackHost.currentSnackbarData?.dismiss()
                    val r = snackHost.showSnackbar(message, action, withDismissAction = action == null, duration = SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) onAction?.invoke()
                }
            }
        }

        // Receipt scan: camera photo, then the on-device text reader fills in the entry.
        val scanFile = remember { java.io.File(ctx.cacheDir, "scan.jpg") }
        val scanUri = remember { androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", scanFile) }
        fun readReceipt(uri: android.net.Uri) {
            scanning = true
            AppScope.launch {
                val (info, path) = withContext(Dispatchers.IO) {
                    val path = AddActions.keepReceipt(ctx, uri)
                    val info = try { AddActions.readReceipt(ctx, android.net.Uri.fromFile(java.io.File(path))) } catch (e: Exception) { com.abeernch.ledger.logic.ReceiptInfo(null, null, null) }
                    info to path
                }
                scanning = false
                prefill = Prefill(info.totalMinor, info.merchant?.let { Format.title(it) }, info.date, path)
                adding = true
                if (info.totalMinor == null) snack.show("Couldn't read the total. Type it in; the photo is attached.", null, null)
            }
        }
        val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) readReceipt(scanUri) }
        val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) readReceipt(uri) }
        var scanChoice by remember { mutableStateOf(false) }
        var importing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
        BackHandler(enabled = stack.isEmpty() && tab != 0) { tab = 0 }
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { com.abeernch.ledger.alerts.RecurringRunner.run(ctx) } }

        fun runImport() {
            if (importing) return
            importing = true
            scope.launch {
                val s = withContext(Dispatchers.IO) { HistoryImport.run(ctx) }
                prefs.historyImported = true
                importing = false
                Toast.makeText(ctx, "Scanned ${s.scanned} messages. Logged ${s.logged}, ${s.review} to review.", Toast.LENGTH_LONG).show()
            }
        }

        val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            smsGranted = hasPermission(Manifest.permission.RECEIVE_SMS) && hasPermission(Manifest.permission.READ_SMS)
            if (smsGranted && !prefs.historyImported) runImport()
        }
        val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsAllowed = it }

        val setup = Setup(
            needsSms = !smsGranted,
            needsListener = !listenerEnabled,
            needsNotifications = !notificationsAllowed,
            onSms = { smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)) },
            onListener = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onNotifications = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        )
        val settings = AppSettings(
            theme = theme,
            appLock = appLock,
            lockAvailable = lockAvailable(),
            onTheme = { theme = it; prefs.theme = it },
            onAppLock = { on ->
                // Turning the lock on needs one successful unlock first, so nobody locks themselves out.
                if (on) authenticate { appLock = true; prefs.appLock = true } else { appLock = false; prefs.appLock = false }
            }
        )
        // ---- Guard for savings locks: fingerprint/face or Ledger PIN ----
        var pinAsk by remember { mutableStateOf<PinAsk?>(null) }
        val guard = remember {
            Guard(
                require = { reason, onOk ->
                    if (!prefs.hasPin) pinAsk = PinAsk.Set(onOk)
                    else if (biometricAvailable()) biometricOrPin(reason, onOk) { pinAsk = PinAsk.Verify(reason, onOk) }
                    else pinAsk = PinAsk.Verify(reason, onOk)
                },
                ensurePin = { onOk -> if (prefs.hasPin) onOk() else pinAsk = PinAsk.Set(onOk) },
                changePin = {
                    if (!prefs.hasPin) pinAsk = PinAsk.Set {}
                    else pinAsk = PinAsk.Verify("Enter your current PIN to change it.") { pinAsk = PinAsk.Set {} }
                },
                hasPin = { prefs.hasPin }
            )
        }

        val openTxn: (Txn) -> Unit = { openTxnId = it.id }
        val go: (Route) -> Unit = { stack.add(it) }
        val back: () -> Unit = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

        val top = stack.lastOrNull()
        if (onboarding) {
            Onboarding(setup) { onboarding = false }
            return
        }
        CompositionLocalProvider(LocalGuard provides guard, LocalSnack provides snack) {
            Box(Modifier.fillMaxSize()) {
                if (top != null) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        when (top) {
                            Route.Settings -> SettingsScreen(
                                settings, setup, importing, { if (smsGranted) runImport() else setup.onSms() }, go, back,
                                data.unparsed.size, data
                            ) { stack.clear(); onboarding = true }
                            Route.Review -> ReviewScreen(data, back)
                            Route.Rules -> RulesScreen(data, back)
                            Route.People -> PeopleScreen(data, back)
                            Route.Categories -> CategoriesScreen(data, back)
                            is Route.FundDetail -> FundDetailScreen(top.id, data, back, openTxn)
                        }
                    }
                } else {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        bottomBar = {
                            BottomBar(tab, { tab = it }) { addMenu = true }
                        }
                    ) { padding ->
                        val m = Modifier.padding(padding)
                        when (tab) {
                            0 -> HomeScreen(
                                data, prefs.myName, setup, openTxn, go,
                                onTab = { t -> if (t == 1) insights = false; tab = t },
                                onPlan = { s -> planSection = s; tab = 2 },
                                onAddBudget = { planSection = 0; addBudget = true; tab = 2 },
                                modifier = m
                            )
                            1 -> ActivityScreen(data, openTxn, insights, { insights = it }, m)
                            2 -> BudgetsScreen(data, go, planSection, { planSection = it }, addBudget, { addBudget = false }, m)
                            else -> AccountsScreen(data, go, m)
                        }
                    }
                }

                SnackbarHost(snackHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (top == null) 84.dp else 12.dp))

                if (scanning) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)), contentAlignment = Alignment.Center) {
                        LedgerCard(Modifier.padding(48.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                                Spacer(Modifier.width(16.dp))
                                Text("Reading receipt…")
                            }
                        }
                    }
                }
            }

            // Sheets float over whatever screen is showing.
            openTxnId?.let { id ->
                val t = data.txns.firstOrNull { it.id == id }
                if (t == null) LaunchedEffect(id) { openTxnId = null }   // it was deleted
                else TxnDetailSheet(
                    t, data,
                    onDismiss = { openTxnId = null },
                    onEdit = { openTxnId = null; editing = it },
                    onSplit = { openTxnId = null; splitting = it }
                )
            }
            if (addMenu) AddMenuSheet(
                onDismiss = { addMenu = false },
                onType = { quickAdd = false },
                onVoice = { quickAdd = true },
                onScan = { scanChoice = true },
                onManual = { prefill = null; adding = true },
                onRecurring = { recurringNew = true }
            )
            quickAdd?.let { voice -> QuickAddSheet(data, voice) { quickAdd = null } }
            if (adding || editing != null) EntrySheet(data, editing, prefill) { adding = false; editing = null; prefill = null }
            splitting?.let { SplitSheet(it, data) { splitting = null } }
            if (recurringNew) ScheduledSheet(data, null) { recurringNew = false }
            if (scanChoice) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { scanChoice = false },
                    title = { Text("Scan a receipt") },
                    text = { Text("The total, shop name and date are read on your phone. Nothing is uploaded.") },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            scanChoice = false
                            try { camera.launch(scanUri) } catch (e: android.content.ActivityNotFoundException) {
                                Toast.makeText(ctx, "No camera app found.", Toast.LENGTH_LONG).show()
                            }
                        }) { Text("Take photo") }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            scanChoice = false
                            gallery.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Text("From gallery") }
                    }
                )
            }
        }

        when (val ask = pinAsk) {
            is PinAsk.Verify -> PinDialog(
                title = "Ledger PIN",
                reason = ask.reason,
                onDismiss = { pinAsk = null },
                onForgot = {
                    // Forgot the PIN: prove it is you with the phone's own screen lock, then set a new one.
                    pinAsk = null
                    authenticate { pinAsk = PinAsk.Set(ask.onOk) }
                },
                check = { prefs.checkPin(it) },
                onOk = { pinAsk = null; ask.onOk() }
            )
            is PinAsk.Set -> SetPinDialog(
                title = if (prefs.hasPin) "New Ledger PIN" else "Create a Ledger PIN",
                onDismiss = { pinAsk = null },
                onSet = { prefs.setPin(it); pinAsk = null; ask.onOk() }
            )
            null -> {}
        }
    }

    private fun biometricAvailable(): Boolean =
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    /** Fingerprint or face, with a "Use PIN" button that falls back to the Ledger PIN. */
    private fun biometricOrPin(reason: String, onOk: () -> Unit, onUsePin: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON) onUsePin()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Confirm it is you")
            .setSubtitle(reason)
            .setAllowedAuthenticators(BIOMETRIC_WEAK)
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }
}

/** Four tabs with a raised + in the middle. */
@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit, onAdd: () -> Unit) {
    val c = LedgerTheme.colors
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column {
            androidx.compose.material3.HorizontalDivider(color = c.cardBorder)
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().height(68.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { i, t ->
                    if (i == 2) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.FloatingActionButton(
                                onClick = onAdd,
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                                elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(2.dp, 4.dp),
                                modifier = Modifier.size(56.dp)
                            ) { Icon(painterResource(R.drawable.ic_add), "Add", Modifier.size(26.dp)) }
                        }
                    }
                    val on = tab == i
                    Column(
                        Modifier.weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                            .clickable { onTab(i) }.padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                .background(if (on) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                painterResource(t.icon), null, Modifier.size(22.dp),
                                tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            t.label, style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** Which PIN dialog is showing. */
private sealed interface PinAsk {
    class Verify(val reason: String, val onOk: () -> Unit) : PinAsk
    class Set(val onOk: () -> Unit) : PinAsk
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TintedIcon(R.drawable.ic_lock, MaterialTheme.colorScheme.primary, 72.dp)
        Spacer(Modifier.height(20.dp))
        Text("Ledger is locked", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}
