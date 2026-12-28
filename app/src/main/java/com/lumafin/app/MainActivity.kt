package com.lumafin.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.net.Uri
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Brush
import com.lumafin.app.receipt.ReceiptReader
import com.lumafin.app.receipt.SharedReceipt
import com.lumafin.app.vehicle.VehicleBluetooth
import kotlinx.coroutines.*

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import com.lumafin.app.ledger.Result
import com.lumafin.app.storage.SecureStore
import com.lumafin.app.sms.SmsIngress
import com.lumafin.app.notifications.PaymentNotifications
import com.lumafin.app.update.UpdateEntry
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
    private val shared = mutableStateOf<SharedReceipt?>(null)
    private val importMessage = mutableStateOf("")
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var importJob: Job? = null
    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importReceipt(uri, contentResolver.getType(uri).orEmpty())
    }
    fun chooseReceipt() { documentPicker.launch(arrayOf("image/*", "application/pdf")) }
    private val bluetoothRevision = mutableIntStateOf(0)
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { bluetoothRevision.intValue++ }
    fun requestBluetooth() {
        if (Build.VERSION.SDK_INT >= 31) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }
    fun canBluetooth() = Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    override fun onDestroy() { work.cancel(); super.onDestroy() }
    private fun importReceipt(uri: Uri, mime: String) {
        importJob?.cancel()
        importMessage.value = "Reading receipt locally…"
        importJob = work.launch {
            if (!mime.startsWith("image/") && mime != "application/pdf") {
                importMessage.value = "Choose an image or PDF receipt."; return@launch
            }
            try {
                shared.value = ReceiptReader.read(this@MainActivity, uri, mime)
                importMessage.value = if (shared.value?.text.isNullOrBlank()) "No text detected. Enter the details manually." else "Receipt extracted. Verify before saving."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { importMessage.value = "Could not read receipt. Try a clear image or a PDF of at most 3 pages / 20 MB." }
        }
    }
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
        PaymentNotifications.addListener(smsListener)
    }
    override fun onResume() {
        super.onResume()
        smsRevision.intValue++
        bluetoothRevision.intValue++
        if (SmsIngress.settings(this).enabled && SmsIngress.canRead(this)) scanSms(2)
    }
    override fun onStop() {
        SmsIngress.removeListener(smsListener)
        PaymentNotifications.removeListener(smsListener)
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
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("The secure expense ledger could not be opened. Existing data has not been overwritten.")
                                UpdateEntry(this@MainActivity)
                            }
                        }
                    }
                } else LumaScreen(initial.getOrThrow(), shared.value, { shared.value = null }, store,
                    smsRevision.intValue, smsMessage.value, this@MainActivity, importMessage.value, bluetoothRevision.intValue,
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
        if (intent.action != Intent.ACTION_SEND) return
        val mime = intent.type.orEmpty()
        if (mime == "text/plain") {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(12000) ?: return
            importJob?.cancel()
            shared.value = SharedReceipt(text, ReceiptParser.fingerprint(text.toByteArray(Charsets.UTF_8)), false)
            importMessage.value = "Shared payment received. Verify before saving."
        } else if (mime.startsWith("image/") || mime == "application/pdf") {
            @Suppress("DEPRECATION")
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.getItemAt(0)?.uri
            if (uri != null) importReceipt(uri, mime)
        }
    }
}

private enum class Page(val label: String) { HOME("Overview"), HISTORY("History"), REVIEW("Review"), ADD("Add"), VEHICLE("Vehicle"), SMS("SMS") }

@Composable
private fun LumaScreen(initial: Snapshot, shared: SharedReceipt?, consume: () -> Unit, store: SecureStore,
                       revision: Int, smsMessage: String, activity: MainActivity, importMessage: String, bluetoothRevision: Int,
                       requestSms: (String) -> Unit, stopSms: (String) -> Unit, scanSms: (Int) -> Unit) {
    var snapshot by remember { mutableStateOf(initial) }
    var page by remember { mutableStateOf(Page.HOME) }
    var message by remember { mutableStateOf("") }
    var draftText by remember { mutableStateOf<SharedReceipt?>(null) }
    var correction by remember { mutableStateOf<Review?>(null) }
    var selectedCurrency by remember { mutableStateOf("INR") }
    var selectedTrip by remember { mutableStateOf<String?>(null) }
    var period by remember { mutableStateOf(Period.ALL) }
    var historyQuery by remember { mutableStateOf("") }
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
                Page.entries.filter { it != Page.SMS }.forEach { p ->
                    NavigationBarItem(selected = p == page, onClick = {
                        if (p == Page.ADD && page != Page.ADD) { draftText = null; correction = null }
                        page = p; message = ""
                    }, icon = { Text(when(p) { Page.HOME -> "◉"; Page.HISTORY -> "≡"; Page.REVIEW -> "◇"; Page.ADD -> "+"; Page.VEHICLE -> "⌁"; Page.SMS -> "✉" }, fontWeight = FontWeight.Bold) },
                    label = { Text(if (p == Page.REVIEW && snapshot.reviews.isNotEmpty()) "Review (${snapshot.reviews.size})" else p.label) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFF31432B), selectedIconColor = lime, selectedTextColor = lime))
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
        val scroll = rememberScrollState()
        LaunchedEffect(page) { scroll.scrollTo(0) }
        Column(Modifier.widthIn(max = 840.dp).fillMaxSize().verticalScroll(scroll).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Luma", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text("FIN", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = lime)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { page = Page.SMS }) { Text("Capture") }
                UpdateEntry(activity)
            }
            if (message.isNotBlank()) Text(message, color = cyan)
            if (importMessage.isNotBlank() && (page == Page.ADD || importMessage.startsWith("Reading") || importMessage.startsWith("Could not"))) Text(importMessage, color = cyan)
            when (page) {
                Page.HOME -> {
                    val currencies = remember(snapshot) {
                        (listOf("INR") + snapshot.entries.map { it.canonical.currency } + snapshot.budgets.map { it.currency }).distinct()
                    }
                    val trips = remember(snapshot) {
                        (snapshot.entries.map { it.canonical.trip } + snapshot.budgets.map { it.trip }).filter { it.isNotBlank() }.distinct().sorted()
                    }
                    Text("Your finances", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { activity.chooseReceipt() }, modifier = Modifier.weight(1f)) { Text("Import receipt") }
                        Button(onClick = { draftText = null; correction = null; page = Page.ADD }, modifier = Modifier.weight(1f)) { Text("+ Expense") }
                    }
                    if (snapshot.reviews.isNotEmpty() || snapshot.entries.any { it.canonical.status == Status.PENDING }) {
                        Panel {
                            Text("Needs attention", fontWeight = FontWeight.Bold, color = lime)
                            val pending = snapshot.entries.count { it.canonical.status == Status.PENDING }
                            Text("${snapshot.reviews.size} to review · $pending pending. Not counted as settled spending.", color = muted)
                            Row {
                                TextButton(onClick = { page = Page.REVIEW }) { Text("Review") }
                                TextButton(onClick = { page = Page.HISTORY; historyQuery = "pending" }) { Text("Pending") }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { Choice("Currency", currencies, selectedCurrency, { it }) { selectedCurrency = it } }
                        Box(Modifier.weight(1f)) { Choice("Trip", listOf<String?>(null) + trips, selectedTrip, { it ?: "All expenses" }) { selectedTrip = it } }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Period.entries.forEach { p ->
                            FilterChip(selected = period == p, onClick = { period = p }, label = { Text(p.label) })
                        }
                    }
                    val day = LocalDate.now()
                    val report = remember(snapshot, selectedCurrency, selectedTrip, period, day) {
                        Insights.report(snapshot, selectedCurrency, selectedTrip, period, day)
                    }
                    SpendingDashboard(report, selectedCurrency)
                    BudgetPanel(snapshot, selectedCurrency, selectedTrip) { trip, value ->
                        val ok = persist { latest ->
                            Result(Insights.saveBudget(latest, trip, selectedCurrency, value), Outcome.ADDED,
                                if (value == null) "Budget removed" else "Trip budget saved")
                        }
                        if (ok) selectedTrip = trip
                        ok
                    }
                }
                Page.HISTORY -> {
                    HistoryPanel(snapshot, historyQuery, { historyQuery = it }) { id -> persist { Ledger.confirmPending(it, id) } }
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
                Page.VEHICLE -> VehiclePanel(snapshot, activity, bluetoothRevision,
                    save = { incoming ->
                        persist { latest ->
                            Result(latest.copy(vehicleTrips = VehicleTrips.merge(latest.vehicleTrips, incoming)), Outcome.ADDED, "Vehicle trips saved; balances unchanged.")
                        }
                    }, rename = { id, label ->
                        persist { latest ->
                            val updated = latest.vehicleTrips.map { if (it.id == id) it.copy(label = label.trim()) else it }
                            Result(latest.copy(vehicleTrips = updated), Outcome.ADDED, "Journey trip label updated")
                        }
                    })
                Page.ADD -> key(draftText, correction?.id) {
                    if (draftText == null && correction == null) OutlinedButton(onClick = { activity.chooseReceipt() }, modifier = Modifier.fillMaxWidth()) { Text("Scan image / PDF receipt") }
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
private fun EntryForm(snapshot: Snapshot, receipt: SharedReceipt?, correction: Review?, submit: (Evidence) -> Unit) {
    val raw = receipt?.text
    val parsed = remember(receipt) {
        raw?.let { if (receipt?.fromDocument == true) ReceiptParser.parse(it) else {
            val ranked = ReceiptParser.parse(it)
            val general = SharedText.parse(it)
            if (ranked.amount.isNotBlank()) ranked.copy(kind = general.kind, status = general.status) else general
        } }
    }
    val prior = correction?.evidence
    val hints = remember(receipt) { raw?.let { ReceiptDetails.suggest(it) } ?: ReceiptHints() }
    var amount by remember { mutableStateOf(prior?.let { decimal(it.minor, it.currency) } ?: parsed?.amount.orEmpty()) }
    var currency by remember { mutableStateOf(prior?.currency ?: "INR") }
    var kind by remember { mutableStateOf(prior?.kind ?: parsed?.kind ?: Kind.PURCHASE) }
    var status by remember { mutableStateOf(prior?.status ?: parsed?.status ?: Status.SETTLED) }
    var party by remember { mutableStateOf(prior?.party?.takeUnless { prior.source in setOf(Source.SMS, Source.NOTIFICATION) && it.startsWith("Alert from ") } ?: hints.merchant) }
    var account by remember { mutableStateOf(prior?.account.orEmpty()) }
    var date by remember { mutableStateOf(prior?.let { java.time.Instant.ofEpochMilli(it.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString() } ?: hints.date.ifBlank { LocalDate.now().toString() }) }
    var trip by remember { mutableStateOf(prior?.trip.orEmpty()) }
    var category by remember { mutableStateOf(prior?.category ?: hints.category) }
    var volume by remember { mutableStateOf(prior?.fuelPurchasedMillilitres?.let { BigDecimal.valueOf(it, 3).stripTrailingZeros().toPlainString() } ?: hints.fuelLitres) }
    var reference by remember { mutableStateOf(prior?.reference.orEmpty()) }
    var original by remember { mutableStateOf(prior?.originalId) }
    var error by remember { mutableStateOf("") }
    Text(if (receipt?.fromDocument == true) "Review extracted receipt" else if (raw != null) "Review shared payment" else if (prior != null) "Correct transaction" else "New transaction", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    if (prior?.source in setOf(Source.SMS, Source.NOTIFICATION)) Text("Verify the payment alert in the originating app. Enter the actual merchant or counterparty; an alert source is not a merchant.", color = cyan)
    if (raw != null) Text("Verify amount, date, merchant and payment status. An invoice or due amount is not proof of payment. Nothing is saved until confirmed.", color = cyan)
    if (raw != null) {
        if (hints.merchant.isNotBlank() || hints.date.isNotBlank() || hints.category != "Other")
            Text("Receipt suggestions filled where possible. Confirm every proposed value.", color = lime)
        Panel { Text(raw.take(900), color = muted, maxLines = 12) }
    }
    Choice("Type", Kind.entries, kind, { it.label }) { kind = it }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Status.entries.forEach { state -> FilterChip(selected = status == state, onClick = { status = state },
            label = { Text(state.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
    }
    if (status != Status.SETTLED) Text("Excluded from spending until payment is confirmed.", color = muted, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(amount, { amount = it }, label = { Text("Amount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(currency, { currency = it.uppercase(Locale.ROOT).take(3) }, label = { Text("Currency (ISO code)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(party, { party = it }, label = { Text("Merchant / counterparty") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(account, { account = it }, label = { Text("Account nickname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(trip, { trip = it.take(120) }, label = { Text("Trip name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    if (kind.expense) Choice("Category", (listOf("Fuel","Tolls","Food","Stay","Shopping","Transport","Subscriptions","Fees","Other") + category).distinct(), category, { it }) { category = it }
    if (kind.expense && category.equals("Fuel", true)) OutlinedTextField(volume, { volume = it.take(14) },
        label = { Text("Fuel purchased (litres, optional)") }, supportingText = { Text("Receipt quantity, not fuel consumed while driving.") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
    val knownTrips = remember(snapshot) {
        (snapshot.budgets.map { it.trip } + snapshot.entries.map { it.canonical.trip }).filter { it.isNotBlank() }.distinct().sorted()
    }
    if (knownTrips.isNotEmpty()) Choice("Existing trip", listOf("") + knownTrips, trip.takeIf { it in knownTrips }.orEmpty(),
        { it.ifBlank { "Choose existing or type a new trip above" } }) { if (it.isNotBlank()) trip = it }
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
            val e = Evidence(prior?.source ?: if (receipt?.fromDocument == true) Source.RECEIPT else if (raw != null) Source.SHARED_TEXT else Source.MANUAL,
                prior?.sourceId ?: receipt?.fingerprint ?: UUID.randomUUID().toString(), kind, SharedText.minor(amount, currency), currency, party.trim(), account.trim(), epoch,
                status, reference.trim(), if (kind.adjustment) original else null, trip.trim(), if (kind.expense) category else "Other",
                if (kind.expense && category.equals("Fuel", true) && volume.isNotBlank()) ReceiptDetails.millilitres(volume) else null)
            submit(e)
        } catch (_: Exception) { error = "Check type, amount, currency, merchant, date, reference, original purchase and any fuel quantity." }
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
    Text("Payment capture", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    PaymentNotificationPanel(activity, revision)
    Panel {
        Text(if (!settings.enabled) "Paused" else if (canRead && canReceive) "Capture enabled" else if (canRead) "History import only" else "Permission unavailable", color = lime, style = MaterialTheme.typography.titleLarge)
        Text("Approve the exact sender IDs shown in your messaging app. Only their matching payment alerts are parsed. OTPs and unrelated messages are ignored, and message bodies are not stored.", color = muted)
        OutlinedTextField(senderText, { senderText = it.take(2000) }, label = { Text("Approved sender IDs (comma-separated)") },
            supportingText = { Text("Copy the complete sender header from the SMS app, not a bank name. ${approved.size} valid ID(s).") },
            modifier = Modifier.fillMaxWidth())
        Button(onClick = { requestSms(senderText) }, enabled = approved.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text("Save senders & enable capture")
        }
        if (!canRead) {
            Text("Android restricts SMS access at installation. If Allow is greyed out, use receipt sharing until an installer explicitly grants the restricted permission.", color = cyan)
            OutlinedButton(onClick = {
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName)))
            }, modifier = Modifier.fillMaxWidth()) { Text("Open app permissions") }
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
    Text("If SMS access cannot be granted, try approved payment-app notifications or manually share receipts. Notification access may also be restricted by Android.", color = muted)
}

@Composable
private fun PaymentNotificationPanel(activity: MainActivity, revision: Int) {
    val prefs = remember(revision) { PaymentNotifications.settings(activity) }
    val allowed = remember(revision) { PaymentNotifications.granted(activity) }
    var packageText by remember { mutableStateOf(prefs.packages.sorted().joinToString(", ")) }
    var captureEnabled by remember(revision) { mutableStateOf(prefs.enabled) }
    var selectedApp by remember { mutableStateOf("") }
    var configMessage by remember { mutableStateOf("") }
    val approved = PaymentNotification.approvedPackages(packageText)
    val launchers = remember(revision) {
        runCatching {
            val pm = activity.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .filter { it.activityInfo.packageName != activity.packageName }
                .associate { it.activityInfo.packageName to it.loadLabel(pm).toString().take(70) }
                .toList().sortedBy { it.second.lowercase(Locale.ROOT) }
        }.getOrDefault(emptyList())
    }
    Panel {
        Text("Payment-app notifications", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(if (!captureEnabled) "Paused" else if (allowed) "Listening to approved apps" else "System access required", color = lime)
        Text("Opt in to alerts from selected banking and payment apps. LumaFIN ignores other packages before reading their notifications, filters likely OTPs, and queues payment candidates for review. No notification text is retained.", color = muted)
        Choice("Add an installed app", listOf("") + launchers.map { it.first }, selectedApp, { pkg ->
            launchers.find { it.first == pkg }?.let { "${it.second} · ${it.first}" } ?: "Choose a financial app"
        }) { selectedApp = it }
        if (selectedApp.isNotBlank()) TextButton(onClick = {
            packageText = (approved + selectedApp).take(30).sorted().joinToString(", ")
            selectedApp = ""
        }) { Text("Add to approved list") }
        OutlinedTextField(packageText, { packageText = it.take(6000) }, label = { Text("Approved app package IDs") },
            supportingText = { Text("${approved.size} selected · separate IDs with commas. Select only financial apps.") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            PaymentNotifications.configure(activity, true, packageText); captureEnabled = true
            configMessage = "Saved. Grant LumaFIN notification access in Android settings if required."
            if (!allowed) runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }, enabled = approved.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text(if (allowed) "Save & enable" else "Save & open notification access") }
        OutlinedButton(onClick = {
            PaymentNotifications.configure(activity, false, packageText); captureEnabled = false; configMessage = "Payment notification capture paused."
        }, modifier = Modifier.fillMaxWidth()) { Text("Pause notification capture") }
        if (configMessage.isNotEmpty()) Text(configMessage, color = cyan)
        Text("Permission is broader than this app's filter. Revoke access anytime in Android settings. Redacted, hidden or absent payment alerts cannot be imported.", color = muted, style = MaterialTheme.typography.bodySmall)
    }
}

private val dateLabel = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private fun rangeLabel(b: TrendBucket) = if (b.from == b.through) b.from.format(dateLabel)
    else "${b.from.format(dateLabel)} – ${b.through.format(dateLabel)}"

@Composable
private fun SpendingDashboard(report: InsightReport, currency: String) {
    val totals = report.totals
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF213C2D), Color(0xFF151C29))), RoundedCornerShape(28.dp)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("NET SPENDING", color = muted, style = MaterialTheme.typography.labelMedium)
        Text(money(totals.net, currency), color = lime, style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Black)
        report.range?.let { Text("${it.start} – ${it.end}", color = muted, style = MaterialTheme.typography.bodySmall) }
        Text("${totals.count} settled purchases · ${money(totals.adjustments, currency)} returned", color = muted)
        report.previousNet?.let { prior ->
            val difference = totals.net - prior
            Text(when {
                difference > 0 -> "${money(difference, currency)} more than previous equal period"
                difference < 0 -> "${money(-difference, currency)} less than previous equal period"
                else -> "Unchanged from previous equal period"
            }, color = if (difference > 0) Color(0xFFFFA28C) else cyan, style = MaterialTheme.typography.bodyMedium)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { Panel { Text("Income", color = muted); Text(money(totals.income, currency), color = cyan, style = MaterialTheme.typography.titleMedium) } }
        Box(Modifier.weight(1f)) { Panel { Text("Money movement", color = muted); Text(money(totals.movement, currency), style = MaterialTheme.typography.titleMedium); Text("Not spending", color = muted, style = MaterialTheme.typography.labelSmall) } }
    }
    if (totals.count == 0) {
        Panel {
            Text("Your spending insights", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Record or confirm a paid transaction to unlock trends, categories and merchants. Pending payments, card bill payments and transfers never inflate spending.", color = muted)
        }
        return
    }
    Panel {
        Text("Spending over time", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (report.trend.isEmpty() || report.totals.net == 0L) {
            Text("No net spending in this period.", color = muted)
        } else {
            var selected by remember(report.trend) { mutableIntStateOf(report.trend.indices.maxByOrNull { report.trend[it].minor } ?: 0) }
            val max = report.trend.maxOf { it.minor }
            val current = report.trend[selected]
            Text(money(current.minor, currency), style = MaterialTheme.typography.headlineSmall, color = lime, fontWeight = FontWeight.Bold)
            Text(rangeLabel(current), color = muted)
            Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom) {
                report.trend.forEachIndexed { i, bucket ->
                    val fraction by animateFloatAsState((bucket.minor.toDouble() / max).toFloat().coerceIn(0f, 1f),
                        animationSpec = tween(270), label = "trend")
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { selected = i }
                        .semantics { contentDescription = "${rangeLabel(bucket)}, ${money(bucket.minor, currency)}" },
                        contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(fraction)
                            .background(if (i == selected) lime else cyan.copy(alpha = 0.62f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(report.trend.first().from.format(dateLabel), color = muted, style = MaterialTheme.typography.labelSmall)
                Text(report.trend.last().through.format(dateLabel), color = muted, style = MaterialTheme.typography.labelSmall)
            }
            Text("Tap a bar to inspect its value.", color = muted, style = MaterialTheme.typography.bodySmall)
            Text("Cumulative spending", fontWeight = FontWeight.SemiBold)
            val cumulative = report.trend.runningFold(0L) { sum, b -> sum + b.minor }
            Canvas(Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = "Cumulative spending rises to " + money(totals.net, currency) }) {
                val points = cumulative.mapIndexed { i, value -> Offset(size.width * i / (cumulative.size - 1),
                    (size.height - 5.dp.toPx()) * (1f - (value.toDouble() / totals.net).toFloat()) + 2.dp.toPx()) }
                for (i in 1 until points.size) drawLine(cyan, points[i-1], points[i], 3.dp.toPx())
            }
        }
    }
    if (report.recentDays.isNotEmpty()) DailyHeatmap(report, currency)
    val categories = if (report.categories.size <= 5) report.categories else
        report.categories.take(4) + Segment("Other categories", report.categories.drop(4).sumOf { it.minor })
    Panel {
        Text("Category breakdown", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (report.categories.isEmpty()) Text("Record a settled purchase to see the breakdown.", color = muted)
        else {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(136.dp).semantics { contentDescription = "Category spending chart; exact values listed below" }) {
                    val thickness = 18.dp.toPx()
                    val arcSize = Size(size.width - thickness, size.height - thickness)
                    var angle = -90f
                    categories.forEachIndexed { i, segment ->
                        val sweep = (segment.minor.toDouble() / totals.net * 360).toFloat()
                        drawArc(chartColors[i % chartColors.size], angle, sweep, false,
                            topLeft = Offset(thickness / 2, thickness / 2), size = arcSize, style = Stroke(thickness))
                        angle += sweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${report.categories.size}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("categories", style = MaterialTheme.typography.labelSmall, color = muted)
                }
            }
            categories.forEachIndexed { i, item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(chartColors[i % chartColors.size], RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(item.label, modifier = Modifier.weight(1f))
                    Text(money(item.minor, currency), fontWeight = FontWeight.Medium)
                }
                val fraction by animateFloatAsState((item.minor.toDouble() / totals.net).toFloat().coerceIn(0f, 1f),
                    animationSpec = tween(270), label = "category")
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(7.dp),
                    color = chartColors[i % chartColors.size], trackColor = Color(0xFF303B4D))
            }
        }
    }
    Panel {
        Text("Top merchants", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (report.merchants.isEmpty()) Text("No merchant spending in this period.", color = muted)
        report.merchants.take(5).forEachIndexed { i, item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(item.label, modifier = Modifier.weight(1f), maxLines = 2)
                Text(money(item.minor, currency))
            }
            LinearProgressIndicator(progress = { (item.minor.toDouble() / totals.net).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(5.dp), color = chartColors[i % chartColors.size])
        }
    }
}

@Composable
private fun DailyHeatmap(report: InsightReport, currency: String) {
    val days = report.recentDays
    var selected by remember(days) { mutableStateOf(days.last()) }
    val max = days.maxOf { it.minor }.coerceAtLeast(1L)
    Panel {
        Text("Spending calendar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("${days.first().day.format(dateLabel)} – ${days.last().day.format(dateLabel)}", color = muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(money(selected.minor, currency), color = lime, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(selected.day.format(dateLabel), color = muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${report.spendingDays} spending days", fontWeight = FontWeight.Medium)
                report.range?.let { Text("${money(report.totals.net / it.days, currency)}/day average", color = muted, style = MaterialTheme.typography.bodySmall) }
            }
        }
        days.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                week.forEach { day ->
                    val fraction = (day.minor.toDouble() / max).toFloat().coerceIn(0f, 1f)
                    val color = if (day.minor == 0L) Color(0xFF293443)
                        else androidx.compose.ui.graphics.lerp(Color(0xFF364A37), lime, fraction)
                    Box(Modifier.weight(1f).height(43.dp).background(color, RoundedCornerShape(9.dp))
                        .clickable { selected = day }.semantics { contentDescription = "${day.day}: ${money(day.minor, currency)}" },
                        contentAlignment = Alignment.Center) {
                        Text(day.day.dayOfMonth.toString(), color = if (fraction > .5f) background else Color.White,
                            fontWeight = if (selected == day) FontWeight.Black else FontWeight.Normal, style = MaterialTheme.typography.labelMedium)
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Text("Darker = lower spending · tap a day for details", color = muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun BudgetPanel(snapshot: Snapshot, currency: String, trip: String?, save: (String, Long?) -> Boolean) {
    val existing = snapshot.budgets.find { it.trip == trip && it.currency == currency }
    var name by remember(trip, currency) { mutableStateOf(trip.orEmpty()) }
    var amount by remember(trip, currency, existing) { mutableStateOf(existing?.let { decimal(it.minor, currency) }.orEmpty()) }
    var editing by remember(trip, currency) { mutableStateOf(false) }
    var error by remember(trip, currency) { mutableStateOf("") }
    Panel {
        Text("Trip budget", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (existing != null) {
            val spent = remember(snapshot, trip, currency) { Ledger.totals(snapshot, currency, trip).net }
            val remaining = existing.minor - spent
            Text(existing.trip, color = muted)
            Text(money(if (remaining < 0) -remaining else remaining, currency), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = if (remaining < 0) Color(0xFFFFA28C) else lime)
            Text(if (remaining < 0) "Over budget" else "Remaining", color = muted)
            LinearProgressIndicator(progress = { (spent.toDouble() / existing.minor).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(11.dp), color = if (remaining < 0) Color(0xFFFFA28C) else lime)
            Text("${money(spent, currency)} of ${money(existing.minor, currency)} · All-time trip spending", color = muted)
        } else Text(if (trip == null) "Create a named trip with a budget, or select an existing trip."
            else "Set a budget for $trip. It will track all transactions assigned to this trip.", color = muted)
        if (!editing) OutlinedButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) { Text(if (existing != null) "Edit budget" else "Set trip budget") }
        else {
            if (trip == null) OutlinedTextField(name, { name = it.take(120) }, label = { Text("Trip name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(amount, { amount = it.take(24) }, label = { Text("Budget ($currency)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val value = runCatching { require(name.isNotBlank()); SharedText.minor(amount, currency) }.getOrNull()
                if (value == null) error = "Enter a trip name and a positive amount."
                else if (trip == null && snapshot.budgets.any { it.trip == name.trim() && it.currency == currency })
                    error = "Select that trip above to edit its existing budget."
                else if (save(name.trim(), value)) { editing = false; error = "" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save budget") }
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            Row {
                TextButton(onClick = { editing = false; error = "" }) { Text("Cancel") }
                if (existing != null) TextButton(onClick = { if (save(existing.trip, null)) editing = false }) { Text("Remove budget") }
            }
        }
    }
}

@Composable
private fun HistoryPanel(snapshot: Snapshot, query: String, change: (String) -> Unit, confirm: (String) -> Unit) {
    var confirming by remember { mutableStateOf<Entry?>(null) }
    var applied by remember { mutableStateOf(query) }
    var historyPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(query) { delay(220); applied = query; historyPage = 0 }
    val entries = remember(snapshot, applied) { Insights.history(snapshot, applied, null, null) }
    val lastPage = ((entries.size - 1).coerceAtLeast(0)) / 40
    val visiblePage = historyPage.coerceIn(0, lastPage)
    Text("Activity", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    OutlinedTextField(query, { change(it.take(120)) }, label = { Text("Search merchant, trip, category or type") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    if (query.isNotBlank()) TextButton(onClick = { change("") }) { Text("Clear search") }
    Text("${entries.size} transaction(s)", color = muted)
    if (entries.isEmpty()) Text(if (applied.isBlank()) "No transactions yet." else "No matching transactions. Try another search.", color = muted)
    entries.drop(visiblePage * 40).take(40).forEach { entry ->
        key(entry.id) {
            val a = entry.canonical
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(a.party.ifBlank { a.kind.label }, fontWeight = FontWeight.Bold); Text(a.kind.label, color = muted) }
                    Text(money(a.minor, a.currency), style = MaterialTheme.typography.titleMedium,
                        color = if (a.kind.expense && a.status == Status.SETTLED) lime else Color.White)
                }
                Text("${a.status.name.lowercase().replaceFirstChar { it.uppercase() }} · " +
                    when { a.status != Status.SETTLED -> "Excluded"; a.kind.expense -> "Expense"; a.kind.adjustment -> "Linked adjustment"; a.kind == Kind.INCOME -> "Income"; else -> "Not spending" } +
                    " · ${entry.evidence.size} record(s) · " + entry.evidence.map { it.source.name.lowercase().replace("_", " ") }.distinct().joinToString(", "), color = muted, style = MaterialTheme.typography.bodySmall)
                Text(java.time.Instant.ofEpochMilli(a.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString() +
                    if (a.trip.isNotBlank()) " · ${a.trip}" else "", color = muted, style = MaterialTheme.typography.bodySmall)
                if (a.status == Status.PENDING) OutlinedButton(onClick = { confirming = entry }) { Text("Confirm settled") }
            }
        }
    }
    confirming?.let { entry ->
        AlertDialog(onDismissRequest = { confirming = null }, title = { Text("Confirm payment settled?") },
            text = { Text("Only confirm after verifying actual payment. ${money(entry.canonical.minor, entry.canonical.currency)} · ${entry.canonical.party}.") },
            confirmButton = { Button(onClick = { confirm(entry.id); confirming = null }) { Text("Confirm settled") } },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text("Cancel") } })
    }
    if (lastPage > 0) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        OutlinedButton(onClick = { historyPage = visiblePage - 1 }, enabled = visiblePage > 0) { Text("Previous") }
        Text("${visiblePage + 1} / ${lastPage + 1}", color = muted)
        OutlinedButton(onClick = { historyPage = visiblePage + 1 }, enabled = visiblePage < lastPage) { Text("Next") }
    }
}

@Composable
private fun VehiclePanel(snapshot: Snapshot, activity: MainActivity, revision: Int,
                         save: (List<VehicleTrip>) -> Boolean, rename: (String, String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var peers by remember(revision) { mutableStateOf(runCatching { VehicleBluetooth.peers(activity) }.getOrDefault(emptyList())) }
    var peer by remember { mutableStateOf<VehicleBluetooth.Peer?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var incoming by remember { mutableStateOf<List<VehicleTrip>?>(null) }
    var tripTag by remember { mutableStateOf("") }
    var shareTag by remember { mutableStateOf("") }
    var confirmFuel by remember { mutableStateOf<FuelExport?>(null) }
    var editing by remember { mutableStateOf(false) }
    var distance by remember { mutableStateOf("") }
    var fuel by remember { mutableStateOf("") }
    var manualLabel by remember { mutableStateOf("") }
    val trips = snapshot.vehicleTrips
    val knownTags = (snapshot.entries.map { it.canonical.trip } + snapshot.budgets.map { it.trip }).filter { it.isNotBlank() }.distinct().sorted()
    val fuelExport = remember(snapshot, shareTag) {
        if (shareTag.isBlank()) null else runCatching { FuelExports.build(snapshot, shareTag) }.getOrNull()
    }
    val allMeasured = trips.isNotEmpty() && trips.all { it.fuelMillilitres != null && it.fuelMillilitres > 0 }
    val totalDistance = trips.sumOf { it.distanceMetres }
    val totalFuel = trips.sumOf { it.fuelMillilitres ?: 0 }
    fun fmt(n: Double) = String.format(Locale.ENGLISH, "%.1f", n)
    Text("Vehicle & trips", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Panel {
        Text("DISTANCE LOGGED", color = muted, style = MaterialTheme.typography.labelMedium)
        Text("${fmt(totalDistance / 1000.0)} km", style = MaterialTheme.typography.displaySmall, color = lime, fontWeight = FontWeight.Black)
        Text("${trips.size} recorded journeys", color = muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Fuel used", color = muted)
                Text(if (allMeasured) "${fmt(totalFuel / 1000.0)} L" else "—", style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Text("Average efficiency", color = muted)
                Text(if (allMeasured && totalFuel > 0 && totalDistance > 0) "${fmt(totalDistance.toDouble() / totalFuel)} km/L" else "—", style = MaterialTheme.typography.titleLarge)
            }
        }
        if (!allMeasured) Text("Efficiency requires measured fuel for every included trip. No guessed OBD values.", color = muted)
    }
    Panel {
        Text("LumaOS connection", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Sync completed journeys over secure Bluetooth from a paired LumaOS device with a compatible exporter. Pair in Android settings first.", color = muted)
        if (!activity.canBluetooth()) Button(onClick = { activity.requestBluetooth() }, modifier = Modifier.fillMaxWidth()) { Text("Allow nearby devices") }
        else {
            OutlinedButton(onClick = {
                peers = runCatching { VehicleBluetooth.peers(activity) }.getOrDefault(emptyList())
                peer = null
            }, enabled = !working, modifier = Modifier.fillMaxWidth()) { Text("Refresh paired devices") }
            Choice("Device", listOf<VehicleBluetooth.Peer?>(null) + peers, peer, { it?.name ?: "Select paired LumaOS device" }) { peer = it }
            Button(enabled = peer != null && !working, onClick = {
                val selected = peer ?: return@Button
                working = true; incoming = null; message = "Connecting to ${selected.name}…"
                scope.launch {
                    try {
                        incoming = VehicleBluetooth.fetch(activity, selected.address)
                        message = "${incoming?.size ?: 0} received. Verify before importing."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message = "No compatible LumaOS exporter responded. Check pairing and exporter version." }
                    finally { working = false }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (working) "Connecting…" else "Fetch trips") }
        }
        HorizontalDivider(color = muted.copy(alpha = .2f))
        Text("Send fuel purchases", fontWeight = FontWeight.Bold)
        Text("Choose a named ledger trip. Only its settled fuel purchases, net amounts, dates and optional litres are shared with the selected LumaOS device.", color = muted)
        Choice("Trip to share", listOf("") + knownTags, shareTag, { it.ifBlank { "Select trip" } }) { shareTag = it }
        fuelExport?.let { export ->
            Text("${export.purchases.size} fuel purchase(s)", fontWeight = FontWeight.Bold)
            export.purchases.groupBy { it.currency }.forEach { (currency, rows) ->
                Text(money(rows.fold(0L) { sum, row -> Math.addExact(sum, row.netMinor) }, currency), color = lime)
            }
            Button(enabled = peer != null && !working, onClick = { confirmFuel = export }, modifier = Modifier.fillMaxWidth()) { Text("Review & sync both ways") }
        }
        if (shareTag.isNotBlank() && fuelExport == null) Text("This trip's export is too large or contains invalid data. Nothing will be sent.", color = muted)
        confirmFuel?.let { export ->
            AlertDialog(onDismissRequest = { confirmFuel = null }, title = { Text("Share selected fuel purchases?") },
                text = { Text("Send ${export.purchases.size} records for ${export.trip} to ${peer?.name.orEmpty()}. This replaces the previous fuel snapshot for that trip, including refunds. No account, merchant or other spending details are shared.") },
                confirmButton = { Button(onClick = {
                    val selected = peer ?: return@Button
                    confirmFuel = null; working = true; incoming = null; message = "Syncing with ${selected.name}…"
                    scope.launch {
                        try {
                            incoming = VehicleBluetooth.fetch(activity, selected.address, export)
                            message = "LumaOS acknowledged fuel purchases; ${incoming?.size ?: 0} journeys received."
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = "Sync not confirmed. Check LumaOS v2 exporter and pairing; retrying is safe." }
                        finally { working = false }
                    }
                }) { Text("Share & sync") } },
                dismissButton = { TextButton(onClick = { confirmFuel = null }) { Text("Cancel") } })
        }
        incoming?.let { data ->
            Text("${data.size} journeys · ${fmt(data.sumOf { it.distanceMetres } / 1000.0)} km", fontWeight = FontWeight.Bold)
            Button(onClick = { if (save(data)) { incoming = null; message = "Imported without creating expenses." } },
                enabled = data.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Confirm import") }
            TextButton(onClick = { incoming = null }) { Text("Cancel") }
        }
        if (message.isNotBlank()) Text(message, color = cyan)
    }
    Panel {
        Text("Trip expense analysis", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Choice("Ledger trip", listOf("") + knownTags, tripTag, { it.ifBlank { "Select a named expense trip" } }) { tripTag = it }
        if (tripTag.isNotBlank()) {
            val related = trips.filter { it.label == tripTag }
            val km = related.sumOf { it.distanceMetres } / 1000.0
            val currencies = snapshot.entries.filter { it.canonical.trip == tripTag }.map { it.canonical.currency }.distinct()
            val exported = runCatching { FuelExports.build(snapshot, tripTag) }.getOrNull()
            currencies.forEach { currency ->
                val cost = Ledger.totals(snapshot, currency, tripTag).net
                Text(money(cost, currency), color = lime, style = MaterialTheme.typography.headlineSmall)
                Text(if (related.isNotEmpty() && km > 0) "${money((cost / km).toLong(), currency)} / km · ${fmt(km)} km matched" else "Assign matching trip labels to calculate cost/km", color = muted)
                exported?.purchases?.filter { it.currency == currency }?.let { rows ->
                    val fuelCost = rows.fold(0L) { sum, row -> Math.addExact(sum, row.netMinor) }
                    Text("Fuel purchases: ${money(fuelCost, currency)}", color = cyan)
                    if (rows.isNotEmpty() && rows.all { it.purchasedMillilitres != null })
                        Text("${fmt(rows.sumOf { it.purchasedMillilitres ?: 0L } / 1000.0)} L purchased (not consumed)", color = muted)
                }
            }
            if (currencies.isEmpty()) Text("No expenses tagged to this trip.", color = muted)
        }
        Text("Mileage is measured telemetry; trip cost uses settled ledger expenses only, separately by currency.", color = muted)
    }
    Panel {
        Text("Drive log", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = { editing = !editing }, modifier = Modifier.fillMaxWidth()) { Text(if (editing) "Cancel" else "Add manual drive") }
        if (editing) {
            OutlinedTextField(manualLabel, { manualLabel = it.take(120) }, label = { Text("Ledger trip name (optional)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(distance, { distance = it.take(14) }, label = { Text("Distance (km)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(fuel, { fuel = it.take(14) }, label = { Text("Fuel consumed (L, optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val new = runCatching {
                    val now = System.currentTimeMillis()
                    VehicleTrip(UUID.randomUUID().toString(), now, now, BigDecimal(distance).movePointRight(3).longValueExact(),
                        fuel.takeIf { it.isNotBlank() }?.let { BigDecimal(it).movePointRight(3).longValueExact() }, manualLabel.trim(), "Manual")
                }.getOrNull()
                if (new == null) message = "Enter valid nonnegative distance and fuel."
                else if (save(listOf(new))) { editing = false; distance = ""; fuel = ""; manualLabel = "" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save drive") }
        }
        if (trips.isEmpty()) Text("No journeys yet. Import LumaOS data or add actual measurements manually.", color = muted)
        trips.take(50).forEach { t ->
            HorizontalDivider(color = muted.copy(alpha = .2f))
            Text(t.label.ifBlank { "Journey" }, fontWeight = FontWeight.SemiBold)
            Text("${fmt(t.kilometre)} km · ${t.kilometresPerLitre?.let { "${fmt(it)} km/L" } ?: "Fuel unknown"} · ${t.source}", color = muted)
            Text(java.time.Instant.ofEpochMilli(t.startedAt).atZone(ZoneId.systemDefault()).toLocalDate().toString(), color = muted)
            if (knownTags.isNotEmpty()) Choice("Link ledger trip", (listOf("") + knownTags + t.label).distinct(), t.label,
                { it.ifBlank { "Unlinked" } }) { label -> rename(t.id, label) }
        }
        if (trips.size > 50) Text("Showing the latest 50 of ${trips.size} drives.", color = muted)
    }
}
