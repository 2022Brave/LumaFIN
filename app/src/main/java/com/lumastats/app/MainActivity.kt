package com.lumastats.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumastats.app.ledger.*
import com.lumastats.app.ledger.Result
import com.lumastats.app.storage.SecureStore
import com.lumastats.app.sms.SmsIngress
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.UUID

private val background = Color(0xFF080B12)
private val surface = Color(0xFF151C29)
private val lime = Color(0xFFB9F66B)
private val muted = Color(0xFFA4AFC1)
private val cyan = Color(0xFF65DDE8)
private val chartColors = listOf(lime, cyan, Color(0xFFC1A6FF), Color(0xFFFFA28C), Color(0xFFFFD379))
private fun money(minor: Long, code: String): String = NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
    currency = Currency.getInstance(code)
    minimumFractionDigits = currency.defaultFractionDigits
    maximumFractionDigits = currency.defaultFractionDigits
}.format(BigDecimal.valueOf(minor, Currency.getInstance(code).defaultFractionDigits))
private fun decimal(minor: Long, code: String) = BigDecimal.valueOf(minor, Currency.getInstance(code).defaultFractionDigits).toPlainString()

class MainActivity : ComponentActivity() {
    private val shared = mutableStateOf<String?>(null)
    private lateinit var store: SecureStore
    private val smsRevision = mutableIntStateOf(0)
    private val smsMessage = mutableStateOf("")
    private val smsListener: () -> Unit = { smsRevision.intValue++ }
    private val smsPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        smsRevision.intValue++
        smsMessage.value = when {
            SmsIngress.canRead(this) && SmsIngress.canReceive(this) -> "SMS capture enabled. Importing recent approved alerts."
            SmsIngress.canRead(this) -> "Historical SMS import available. Live signal permission not granted."
            else -> "SMS permission unavailable. Share payment text instead."
        }
        if (SmsIngress.canRead(this)) scanSms(2)
    }
    private fun scanSms(days: Int) {
        SmsIngress.scan(this, days, completed = { smsMessage.value = it; smsRevision.intValue++ })
    }
    override fun onStart() {
        super.onStart()
        SmsIngress.addListener(smsListener)
    }
    override fun onResume() {
        super.onResume()
        smsRevision.intValue++
        if (SmsIngress.settings(this).enabled && SmsIngress.canRead(this)) scanSms(2)
    }
    override fun onStop() {
        SmsIngress.removeListener(smsListener)
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = SecureStore(this)
        if (savedInstanceState == null) acceptIntent(intent)
        val initial = runCatching { store.load() }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = lime, onPrimary = background, secondary = cyan,
                background = background, surface = surface, onSurface = Color.White,
                onBackground = Color.White, surfaceVariant = Color(0xFF222C3A), onSurfaceVariant = muted
            )) {
                if (initial.isFailure) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("The secure expense ledger could not be opened. Existing data has not been overwritten.")
                        }
                    }
                } else LumaScreen(initial.getOrThrow(), shared.value, { shared.value = null }, store,
                    smsRevision.intValue, smsMessage.value, this@MainActivity,
                    requestSms = { senders ->
                        SmsIngress.configure(this@MainActivity, true, senders)
                        smsRevision.intValue++
                        smsPermissions.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                    }, stopSms = { senders ->
                        SmsIngress.configure(this@MainActivity, false, senders)
                        smsMessage.value = "Automatic capture paused."
                        smsRevision.intValue++
                    }, scanSms = ::scanSms)
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); acceptIntent(intent) }
    private fun acceptIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain")
            shared.value = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(8192)
    }
}

private enum class Page(val label: String) { HOME("Overview"), HISTORY("History"), REVIEW("Review"), ADD("Add"), SMS("SMS") }

@Composable
private fun LumaScreen(initial: Snapshot, shared: String?, consume: () -> Unit, store: SecureStore,
                       revision: Int, smsMessage: String, activity: MainActivity,
                       requestSms: (String) -> Unit, stopSms: (String) -> Unit, scanSms: (Int) -> Unit) {
    var snapshot by remember { mutableStateOf(initial) }
    var page by remember { mutableStateOf(Page.HOME) }
    var message by remember { mutableStateOf("") }
    var draftText by remember { mutableStateOf<String?>(null) }
    var correction by remember { mutableStateOf<Review?>(null) }
    var selectedCurrency by remember { mutableStateOf("INR") }
    var selectedTrip by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shared) {
        if (shared != null) { draftText = shared; correction = null; page = Page.ADD; consume() }
    }
    LaunchedEffect(revision) {
        runCatching { store.load() }.onSuccess { snapshot = it }
            .onFailure { message = "Could not refresh secure ledger. Existing data has not been overwritten." }
    }
    fun persist(change: (Snapshot) -> Result): Boolean {
        return runCatching { store.transact(change) }.fold(
            onSuccess = { snapshot = it.snapshot; message = it.message; true },
            onFailure = { message = "Could not securely save. Nothing was changed."; false }
        )
    }
    Scaffold(
        containerColor = background,
        bottomBar = {
            NavigationBar(containerColor = surface) {
                Page.entries.forEach { p ->
                    NavigationBarItem(selected = p == page, onClick = {
                        if (p == Page.ADD && page != Page.ADD) { draftText = null; correction = null }
                        page = p; message = ""
                    }, icon = { Text(when(p) { Page.HOME -> "◉"; Page.HISTORY -> "≡"; Page.REVIEW -> "◇"; Page.ADD -> "+"; Page.SMS -> "✉" }, fontWeight = FontWeight.Bold) },
                    label = { Text(if (p == Page.REVIEW && snapshot.reviews.isNotEmpty()) "Review (${snapshot.reviews.size})" else p.label) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFF31432B), selectedIconColor = lime, selectedTextColor = lime))
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).widthIn(max = 840.dp).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Luma", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text("STATS", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = lime)
                Spacer(Modifier.weight(1f)); Text("LOCAL", color = cyan, style = MaterialTheme.typography.labelSmall)
            }
            if (message.isNotBlank()) Text(message, color = cyan)
            when (page) {
                Page.HOME -> {
                    val currencies = (listOf("INR") + snapshot.entries.map { it.canonical.currency }).distinct()
                    Choice("Currency", currencies, selectedCurrency, { it }) { selectedCurrency = it }
                    val trips = snapshot.entries.map { it.canonical.trip }.filter { it.isNotBlank() }.distinct().sorted()
                    if (trips.isNotEmpty()) Choice("Trip", listOf<String?>(null) + trips, selectedTrip, { it ?: "All expenses" }) { selectedTrip = it }
                    val totals = Ledger.totals(snapshot, selectedCurrency, selectedTrip)
                    Panel {
                        Text("ACTUAL SPENDING", color = muted, style = MaterialTheme.typography.labelMedium)
                        Text(money(totals.net, selectedCurrency), color = lime, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text("${totals.count} settled expenses · ${money(totals.adjustments, selectedCurrency)} returned", color = muted)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { Panel { Text("Income", color = muted); Text(money(totals.income, selectedCurrency), color = cyan, style = MaterialTheme.typography.titleLarge) } }
                        Box(Modifier.weight(1f)) { Panel { Text("Money movement", color = muted); Text(money(totals.movement, selectedCurrency), style = MaterialTheme.typography.titleLarge); Text("Not spending", color = muted, style = MaterialTheme.typography.labelSmall) } }
                    }
                    Panel {
                        Text("Spending by category", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        val categories = Ledger.categories(snapshot, selectedCurrency, selectedTrip)
                        if (categories.isEmpty()) Text("Record an expense to see your breakdown.", color = muted)
                        categories.entries.forEachIndexed { i, entry ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(entry.key); Spacer(Modifier.weight(1f)); Text(money(entry.value, selectedCurrency))
                            }
                            LinearProgressIndicator(progress = { if (totals.net == 0L) 0f else (entry.value.toDouble() / totals.net).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(9.dp), color = chartColors[i % chartColors.size], trackColor = Color(0xFF303B4D))
                        }
                    }
                    if (snapshot.reviews.isNotEmpty()) OutlinedButton(onClick = { page = Page.REVIEW }, modifier = Modifier.fillMaxWidth()) { Text("Resolve ${snapshot.reviews.size} uncounted items") }
                    Button(onClick = { draftText = null; correction = null; page = Page.ADD }, modifier = Modifier.fillMaxWidth()) { Text("Record transaction") }
                    Text("0.1.1 · SMS capture preview", style = MaterialTheme.typography.labelSmall, color = muted)
                }
                Page.HISTORY -> {
                    Text("Activity", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (snapshot.entries.isEmpty()) Text("No transactions yet.", color = muted)
                    snapshot.entries.sortedByDescending { it.canonical.epochMillis }.forEach { e ->
                        val a = e.canonical
                        Panel {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(a.party.ifBlank { a.kind.label }, fontWeight = FontWeight.Bold); Text(a.kind.label, color = muted) }
                                Text(money(a.minor, a.currency), style = MaterialTheme.typography.titleMedium, color = if (a.kind.expense && a.status == Status.SETTLED) lime else Color.White)
                            }
                            Text("${a.status.name.lowercase().replaceFirstChar { it.uppercase() }} · " +
                                when { a.status != Status.SETTLED -> "Excluded"; a.kind.expense -> "Expense"; a.kind.adjustment -> "Linked adjustment"; a.kind == Kind.INCOME -> "Income"; else -> "Not spending" } +
                                " · ${e.evidence.size} record(s)", color = muted, style = MaterialTheme.typography.bodySmall)
                            Text(java.time.Instant.ofEpochMilli(a.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString() + if (a.trip.isNotBlank()) " · ${a.trip}" else "", color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Page.REVIEW -> {
                    Text("Needs review", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Unconfirmed items do not increase your spending totals.", color = muted)
                    if (snapshot.reviews.isEmpty()) Text("You're all caught up.", color = lime)
                    snapshot.reviews.forEach { r ->
                        Panel {
                            Text(r.evidence.party.ifBlank { r.evidence.kind.label } + " · " + money(r.evidence.minor, r.evidence.currency), fontWeight = FontWeight.Bold)
                            Text(r.reason, color = muted)
                            if (r.canKeepSeparate) {
                                r.candidates.forEach { id ->
                                    val candidate = snapshot.entries.find { it.id == id }
                                    if (candidate != null) OutlinedButton(onClick = { persist { Ledger.resolve(it, r.id, targetId = id) } }, modifier = Modifier.fillMaxWidth()) {
                                        Text("Link to ${candidate.canonical.party.ifBlank { candidate.canonical.kind.label }}")
                                    }
                                }
                                Button(onClick = { persist { Ledger.resolve(it, r.id, keepSeparate = true) } }, modifier = Modifier.fillMaxWidth()) { Text("Separate payment") }
                            }
                            TextButton(onClick = { correction = r; draftText = null; page = Page.ADD }) { Text("Correct details") }
                            TextButton(onClick = { persist { Ledger.resolve(it, r.id, dismiss = true) } }) { Text("Dismiss item") }
                        }
                    }
                }
                Page.SMS -> SmsPanel(activity, revision, smsMessage, requestSms, stopSms, scanSms)
                Page.ADD -> key(draftText, correction?.id) {
                    EntryForm(snapshot, draftText, correction) { evidence ->
                        // Corrections replace the unresolved review only after the new draft is checked and saved.
                        var outcome = Outcome.DUPLICATE
                        val ok = persist { latest ->
                            val editId = correction?.id
                            if (editId != null && latest.reviews.none { it.id == editId })
                                Result(latest, Outcome.DUPLICATE, "Review already resolved")
                            else {
                                val base = if (editId != null) latest.copy(reviews = latest.reviews.filterNot { it.id == editId }) else latest
                                Ledger.ingest(base, evidence).also { outcome = it.outcome }
                            }
                        }
                        if (ok) { draftText = null; correction = null; page = if (outcome == Outcome.REVIEW) Page.REVIEW else Page.HOME }
                    }
                }
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(surface, RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
@Composable
private fun <T> Choice(label: String, values: List<T>, value: T, display: (T) -> String, onChange: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, color = muted, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(display(value)); Spacer(Modifier.weight(1f)); Text("⌄") }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                values.forEach { v -> DropdownMenuItem(text = { Text(display(v)) }, onClick = { onChange(v); expanded = false }) }
            }
        }
    }
}
@Composable
private fun EntryForm(snapshot: Snapshot, raw: String?, correction: Review?, submit: (Evidence) -> Unit) {
    val parsed = remember(raw) { raw?.let(SharedText::parse) }
    val prior = correction?.evidence
    var amount by remember { mutableStateOf(prior?.let { decimal(it.minor, it.currency) } ?: parsed?.amount.orEmpty()) }
    var currency by remember { mutableStateOf(prior?.currency ?: "INR") }
    var kind by remember { mutableStateOf(prior?.kind ?: parsed?.kind ?: Kind.PURCHASE) }
    var status by remember { mutableStateOf(prior?.status ?: parsed?.status ?: Status.SETTLED) }
    var party by remember { mutableStateOf(prior?.party?.takeUnless { prior.source == Source.SMS && it.startsWith("Alert from ") }.orEmpty()) }
    var account by remember { mutableStateOf(prior?.account.orEmpty()) }
    var date by remember { mutableStateOf(prior?.let { java.time.Instant.ofEpochMilli(it.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString() } ?: LocalDate.now().toString()) }
    var trip by remember { mutableStateOf(prior?.trip.orEmpty()) }
    var category by remember { mutableStateOf(prior?.category ?: "Other") }
    var reference by remember { mutableStateOf(prior?.reference.orEmpty()) }
    var original by remember { mutableStateOf(prior?.originalId) }
    var error by remember { mutableStateOf("") }
    Text(if (raw != null) "Review shared payment" else if (prior != null) "Correct transaction" else "New transaction", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    if (prior?.source == Source.SMS) Text("Verify the alert in your SMS app. Enter the actual merchant or counterparty; a bank sender is not a merchant.", color = cyan)
    if (raw != null) Text("Check every extracted field. Shared text is not automatically saved and may contain unrelated amounts.", color = cyan)
    if (raw != null) Panel { Text(raw.take(500), color = muted, maxLines = 8) }
    Choice("Type", Kind.entries, kind, { it.label }) { kind = it }
    Choice("Status", Status.entries, status, { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }) { status = it }
    OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(currency, { currency = it.uppercase(Locale.ROOT).take(3) }, label = { Text("Currency (ISO code)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(party, { party = it }, label = { Text("Merchant / counterparty") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(account, { account = it }, label = { Text("Account nickname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(trip, { trip = it }, label = { Text("Trip name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    if (kind.expense) Choice("Category", (listOf("Fuel","Tolls","Food","Stay","Shopping","Transport","Subscriptions","Fees","Other") + category).distinct(), category, { it }) { category = it }
    if (kind.adjustment) {
        val purchases = snapshot.entries.filter { it.canonical.kind.expense && it.canonical.status == Status.SETTLED && it.canonical.currency == currency }
        Choice("Original purchase", listOf<String?>(null) + purchases.map { it.id }, original, { id ->
            purchases.find { it.id == id }?.let { "${it.canonical.party.ifBlank { it.canonical.kind.label }} · ${money(it.canonical.minor, currency)}" } ?: "Select purchase"
        }) { original = it }
    }
    OutlinedTextField(reference, { reference = it }, label = { Text("Verified reference (optional)") }, supportingText = { Text("Use the same namespace and unique ID, e.g. upi:123456789012. Never use card numbers.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    Button(onClick = {
        try {
            require(kind != Kind.UNKNOWN) { "Choose the transaction type." }
            require(party.isNotBlank()) { "Enter the merchant or counterparty." }
            require(!kind.adjustment || original != null) { "Link the original purchase." }
            val day = LocalDate.parse(date)
            val now = System.currentTimeMillis()
            val priorDay = prior?.let { java.time.Instant.ofEpochMilli(it.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate() }
            val epoch = if (prior != null && day == priorDay) prior.epochMillis
                else if (day == LocalDate.now()) now else day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val e = Evidence(prior?.source ?: if (raw != null) Source.SHARED_TEXT else Source.MANUAL,
                prior?.sourceId ?: UUID.randomUUID().toString(), kind, SharedText.minor(amount, currency), currency, party.trim(), account.trim(), epoch,
                status, reference.trim(), if (kind.adjustment) original else null, trip.trim(), if (kind.expense) category else "Other")
            submit(e)
        } catch (_: Exception) { error = "Check the type, amount, currency, merchant, date, original purchase and reference format." }
    }, modifier = Modifier.fillMaxWidth()) { Text("Confirm & record") }
}

@Composable
private fun SmsPanel(activity: MainActivity, revision: Int, message: String,
                     requestSms: (String) -> Unit, stopSms: (String) -> Unit, scanSms: (Int) -> Unit) {
    val settings = remember(revision) { SmsIngress.settings(activity) }
    val canRead = remember(revision) { SmsIngress.canRead(activity) }
    val canReceive = remember(revision) { SmsIngress.canReceive(activity) }
    var senderText by remember { mutableStateOf(settings.approved.sorted().joinToString(", ")) }
    var days by remember { mutableStateOf(30) }
    val approved = BankSms.approvedSenders(senderText)
    Text("Automatic SMS capture", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Panel {
        Text(if (!settings.enabled) "Paused" else if (canRead && canReceive) "Capture enabled" else if (canRead) "History import only" else "Permission unavailable", color = lime, style = MaterialTheme.typography.titleLarge)
        Text("Approve the exact sender IDs shown in your messaging app. Only their matching payment alerts are parsed. OTPs and unrelated messages are ignored, and message bodies are not stored.", color = muted)
        OutlinedTextField(senderText, { senderText = it.take(2000) }, label = { Text("Approved sender IDs (comma-separated)") },
            supportingText = { Text("Copy the complete sender header from the SMS app, not a bank name. ${approved.size} valid ID(s).") },
            modifier = Modifier.fillMaxWidth())
        Button(onClick = { requestSms(senderText) }, enabled = approved.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text("Save senders & enable capture")
        }
        if (settings.enabled) OutlinedButton(onClick = { stopSms(senderText) }, modifier = Modifier.fillMaxWidth()) { Text("Pause automatic capture") }
    }
    Panel {
        Text("Import prior alerts", style = MaterialTheme.typography.titleLarge)
        Text("Capture checks the last two days on resume. You can explicitly import a longer window. New items go to Review and do not inflate spending until confirmed.", color = muted)
        Choice("Lookback", listOf(7, 30, 90), days, { "$it days" }) { days = it }
        Button(onClick = { scanSms(days) }, enabled = settings.enabled && canRead && settings.approved.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Scan approved SMS") }
        if (message.isNotBlank()) Text(message, color = cyan)
    }
    Text("If the Android installer does not grant restricted SMS permissions, share payment text manually. You can revoke permissions in Android app settings at any time.", color = muted)
}
