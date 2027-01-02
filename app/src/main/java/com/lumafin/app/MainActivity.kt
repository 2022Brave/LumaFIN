package com.lumafin.app

import android.Manifest
import android.view.MotionEvent
import com.lumafin.app.storage.BackupArchive
import com.lumafin.app.storage.BudgetAlerts
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.net.Uri
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Brush
import com.lumafin.app.receipt.ReceiptReader
import com.lumafin.app.receipt.SharedReceipt
import com.lumafin.app.receipt.ReceiptLocation
import com.lumafin.app.receipt.ReceiptVault
import androidx.compose.animation.*
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import com.lumafin.app.storage.Reports
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import java.time.LocalTime
import java.time.Instant
import com.lumafin.app.vehicle.VehicleBluetooth
import com.lumafin.app.car.CarSyncPanel
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.BackEventCompat
import androidx.compose.animation.core.animate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlinx.coroutines.flow.collect
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.selected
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

private val chartColors: List<Color> get() = listOf(lime, cyan, Color(0xFFC4ADF3), Color(0xFFFFA28C), Color(0xFFFFD379))
internal fun money(minor: Long, code: String): String = NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
    currency = Currency.getInstance(code)
    minimumFractionDigits = currency.defaultFractionDigits
    maximumFractionDigits = currency.defaultFractionDigits
}.format(BigDecimal.valueOf(minor, Currency.getInstance(code).defaultFractionDigits))
private fun percentLabel(minor:Long,total:Long):String {
    val pct=if(total>0)minor.toDouble()/total*100 else 0.0
    return if(pct>0 && pct<0.1)"<0.1%" else String.format(Locale.ENGLISH,"%.1f%%",pct)
}
private fun decimal(minor: Long, code: String) = BigDecimal.valueOf(minor, Currency.getInstance(code).defaultFractionDigits).toPlainString()

class MainActivity : ComponentActivity() {
    internal val visualPreview get()=packageName=="com.lumastats.app.preview"
    var salaryDay by mutableIntStateOf(7)
        private set
    var reportDefault by mutableStateOf(Period.THIS_MONTH)
    fun configureSalaryDay(day:Int){salaryDay=day;FinancialPreferences.setSalaryDay(this,day)}
    var manualSmsResult by mutableStateOf("")
        private set
    fun scanSmsRange(range:DateRange) {
        if(visualPreview)return
        manualSmsResult="Scanning ${range.start} – ${range.end}…"
        SmsIngress.scan(this,range.days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),range=range,
            completed={manualSmsResult=if(it.startsWith("${range.start} – ${range.end}"))it else "${range.start} – ${range.end}: $it";smsRevision.intValue++})
    }

    var openFinanceRequest by mutableStateOf(false)
        private set
    fun consumeFinanceRequest(){openFinanceRequest=false}
    var openReviewRequest by mutableStateOf(false)
        private set
    fun consumeReviewRequest(){openReviewRequest=false}
    fun configureSortReminder(enabled:Boolean,hour:Int,minute:Int){
        if(visualPreview)return
        com.lumafin.app.notifications.SortReminders.configure(this,enabled,hour,minute)
        smsRevision.intValue++
        if(enabled&&Build.VERSION.SDK_INT>=33&&!com.lumafin.app.notifications.SortReminders.permitted(this))
            alertPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    internal lateinit var protection:AppProtection
        private set
    internal lateinit var frameBenchmark:FrameBenchmark
        private set
    internal var glassLabOpen by mutableStateOf(false)
    internal lateinit var refresh:RefreshControl
        private set
    internal var glassEnabled by mutableStateOf(true)
        private set
    internal fun configureGlass(value:Boolean){
        glassEnabled=value;GlassPreferences.set(this,value)
    }
    private var backupPassword:CharArray?=null
    var backupBusy by mutableStateOf(false)
        private set
    var backupStatus by mutableStateOf("")
        private set
    private val backupSave=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){ uri -> finishBackupPicker(uri,false) }
    private val backupOpen=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri -> finishBackupPicker(uri,true) }
    var budgetNotificationsEnabled by mutableStateOf(false)
        private set
    private val alertPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){
        budgetNotificationsEnabled=BudgetAlerts.enabled(this)
        smsRevision.intValue++
    }
    fun configureBudgetAlerts(value:Boolean){
        if(visualPreview)return
        BudgetAlerts.setEnabled(this,value);budgetNotificationsEnabled=value
        if(value&&Build.VERSION.SDK_INT>=33&&!BudgetAlerts.permitted(this))alertPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun chooseBackup(restore:Boolean,password:CharArray){
        if(visualPreview){password.fill('\u0000');backupStatus="Backups are disabled in the visual preview.";return}
        if(backupBusy || (protection.enabled&&!protection.unlocked)){password.fill('\u0000');return}
        backupPassword?.fill('\u0000');backupPassword=password;backupBusy=true;backupStatus=""
        try{
            if(restore)backupOpen.launch(arrayOf("application/octet-stream","*/*"))
            else backupSave.launch("LumaFIN-${LocalDate.now()}.lfinbackup")
        }catch(_:Exception){backupPassword?.fill('\u0000');backupPassword=null;backupBusy=false;backupStatus="File picker unavailable."}
    }
    private fun finishBackupPicker(uri:Uri?,restore:Boolean){
        val password=backupPassword;backupPassword=null
        if(uri==null||password==null){password?.fill('\u0000');backupBusy=false;backupStatus=if(uri==null) "Cancelled." else "Session expired; choose the backup again.";return}
        work.launch {
            backupStatus=if(restore)"Authenticating archive and restoring…" else "Encrypting backup…"
            try{
                val count=withContext(Dispatchers.IO){
                    if(restore)contentResolver.openInputStream(uri)?.use{BackupArchive.restore(this@MainActivity,store,it,password)}?:error("File unavailable")
                    else {contentResolver.openOutputStream(uri,"w")?.use{BackupArchive.write(this@MainActivity,store,it,password)}?:error("File unavailable");0}
                }
                backupStatus=if(restore)"Restored $count transaction(s) and saved originals." else "Encrypted backup saved."
                if(restore)smsRevision.intValue++
            }catch(e:CancellationException){throw e}
            catch(_:Exception){backupStatus=if(restore)"Restore not completed. Check passphrase, archive and that the ledger is empty. Existing ledger was not replaced." else "Backup failed. Remove the incomplete file and retry."}
            finally{password.fill('\u0000');backupBusy=false}
        }
    }
    override fun dispatchTouchEvent(event:MotionEvent):Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN||event.actionMasked==MotionEvent.ACTION_MOVE)refresh.boost()
        return super.dispatchTouchEvent(event)
    }
    private val shared = mutableStateOf<SharedReceipt?>(null)
    private val receiptUi = mutableStateOf(ReceiptUi())
    private val receiptMutex = Mutex()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if(uris.isNotEmpty()) importReceipts(uris)
    }
    fun chooseReceipt() {
        if(receiptUi.value.busy)return
        try{documentPicker.launch(arrayOf("image/*","application/pdf"))}
        catch(_:Exception){receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Document picker unavailable. Share a receipt from another app.")}
    }
    fun dismissReceiptStatus() { if (!receiptUi.value.busy) receiptUi.value=ReceiptUi() }
    private val reportMessage = mutableStateOf("")
    val exportStatus: String get() = reportMessage.value
    private data class PendingExport(val range:DateRange?,val zone:ZoneId,val asOf:LocalDate)
    private var pendingExport:PendingExport?=null
    private val csvPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> finishExport(uri,false) }
    private val pdfPicker=registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> finishExport(uri,true) }
    fun chooseReport(pdf:Boolean,range:DateRange?) {
        if(pendingExport!=null)return
        val zone=ZoneId.systemDefault()
        pendingExport=PendingExport(range,zone,LocalDate.now(zone))
        val label=range?.let{"${it.start}-to-${it.end}"}?:"all-dates"
        try{if(pdf) pdfPicker.launch("LumaFIN-$label.pdf") else csvPicker.launch("LumaFIN-$label.csv")}
        catch(_:Exception){pendingExport=null;reportMessage.value="File picker unavailable."}
    }
    private fun finishExport(uri:Uri?,pdf:Boolean){
        val request=pendingExport;pendingExport=null
        if(uri==null)return
        if(request==null){reportMessage.value="Export session expired. Select the reporting range again.";return}
        exportReport(uri,pdf,request)
    }
    private fun exportReport(uri:Uri,pdf:Boolean,request:PendingExport) {
        work.launch {
            reportMessage.value="Preparing report…"
            try {
                withContext(Dispatchers.IO) {
                    val ledger=store.load()
                    contentResolver.openOutputStream(uri,"w")?.use { if(pdf) Reports.pdf(ledger,it,request.range,request.zone,request.asOf) else Reports.csv(ledger,it,request.range,request.zone,request.asOf) } ?: error("File unavailable")
                }
                reportMessage.value="Report saved to your chosen location."
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { reportMessage.value="Export failed. The ledger is unchanged; check the selected file." }
        }
    }
    private val bluetoothRevision = mutableIntStateOf(0)
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { bluetoothRevision.intValue++ }
    fun requestBluetooth() {
        if(visualPreview)return
        if (Build.VERSION.SDK_INT >= 31) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }
    fun canBluetooth() = !visualPreview && (Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
    override fun onDestroy() { protection.destroy(); refresh.pause(); backupPassword?.fill('\u0000'); work.cancel(); super.onDestroy() }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        smsRevision.intValue++
    }
    fun enableReceiptLocation(enabled:Boolean) {
        if(visualPreview)return
        ReceiptLocation.configure(this,enabled)
        if(enabled && !ReceiptLocation.allowed(this)) locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
        smsRevision.intValue++
    }
    private suspend fun persistReceipt(receipt:SharedReceipt,capturedAt:Long,location:CaptureLocation?):ReceiptUi {
        val source=if(receipt.fromDocument)Source.RECEIPT else Source.SHARED_TEXT
        val capture=ReceiptCapture(receipt.fingerprint,source,receipt.text,receipt.mime,capturedAt,
            if(receipt.text.contains(ReceiptRecognition.CONFLICT))null else ReceiptTimes.paymentTime(receipt.text,capturedAt),location)
        val result=withContext(Dispatchers.IO){store.transact{Ledger.captureReceipt(it,capture)}}
        return when(result.outcome){
            Outcome.ADDED->ReceiptUi(ReceiptPhase.SAVED,"Receipt and transaction saved automatically.")
            Outcome.ATTACHED->if(result.snapshot.entries.any{entry->entry.evidence.any{it.source==capture.source&&it.sourceId==capture.fingerprint}})
                ReceiptUi(ReceiptPhase.LINKED,"Receipt linked to existing transaction; counted once.")
                else ReceiptUi(ReceiptPhase.REVIEW,"Original saved with an existing review or dismissed item.")
            Outcome.DUPLICATE->ReceiptUi(ReceiptPhase.DUPLICATE,"Receipt already saved.")
            else->ReceiptUi(ReceiptPhase.REVIEW,"Check Activity or Review for payment amount, date and purpose.")
        }
    }
    fun retryReceipt(capture:ReceiptCapture){
        if(receiptUi.value.busy||!capture.hasAttachment)return
        work.launch{
            receiptMutex.withLock{
                receiptUi.value=ReceiptUi(ReceiptPhase.READING,"Retrying the encrypted original with contrast and orientation recovery.")
                try{
                    val stillUnresolved=withContext(Dispatchers.IO){Ledger.unresolvedReceipts(store.load()).any{it.fingerprint==capture.fingerprint}}
                    if(!stillUnresolved){receiptUi.value=ReceiptUi(ReceiptPhase.DUPLICATE,"Receipt already linked or reviewed.");return@withLock}
                    val read=ReceiptReader.retry(this@MainActivity,capture)
                    val retryCapture=capture.copy(text=read.text,paymentAt=if(read.text.contains(ReceiptRecognition.CONFLICT))null else ReceiptTimes.paymentTime(read.text,capture.capturedAt))
                    if(capture.text.contains(ReceiptRecognition.CONFLICT)||read.text.contains(ReceiptRecognition.CONFLICT)){
                        withContext(Dispatchers.IO){store.transact{Ledger.retainReceiptRetry(it,retryCapture)}}
                        receiptUi.value=ReceiptUi(ReceiptPhase.REVIEW,"OCR evidence needs verification. Original retained; review the available details.")
                        smsRevision.intValue++
                    }else if(retryCapture.evidence()==null){
                        receiptUi.value=ReceiptUi(ReceiptPhase.REVIEW,"Payment details could not be established. Original retained; complete details manually.")
                    }else{
                        receiptUi.value=persistReceipt(read,capture.capturedAt,capture.location)
                        smsRevision.intValue++
                    }
                }catch(e:CancellationException){throw e}
                catch(_:Exception){receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Could not retry the original. Existing data was not changed.")}
            }
        }
    }
    private suspend fun saveReceipt(receipt:SharedReceipt,capturedAt:Long,location:CaptureLocation?){
        receiptUi.value=ReceiptUi(ReceiptPhase.SAVING,"Recording details in the encrypted ledger.")
        receiptUi.value=persistReceipt(receipt,capturedAt,location)
        smsRevision.intValue++
        shared.value=receipt
    }

    /** One bounded sequential import, not a combined OCR document. Holding the
     * same mutex as shared text keeps results and capture navigation ordered. */
    private fun importReceipts(input:List<Uri>,declaredMime:String="",caption:String=""){
        val capturedAt=System.currentTimeMillis()
        work.launch{
            receiptMutex.withLock{
                val location=ReceiptLocation.capture(this@MainActivity,capturedAt)
                val uris=input.distinct()
                if(uris.isEmpty()||input.size>10){
                    receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Choose 1–10 distinct image or PDF receipts at a time.")
                    return@withLock
                }
                val batch=uris.size>1
                var counts=ReceiptBatchCounts()
                var lastSaved:SharedReceipt?=null
                fun progress(detail:String){
                    receiptUi.value=ReceiptUi(ReceiptPhase.BATCH_READING,detail,counts,uris.size)
                }
                for((index,uri) in uris.withIndex()){
                    if(batch)progress("Reading document ${index+1} of ${uris.size} locally.")
                    else receiptUi.value=ReceiptUi(ReceiptPhase.READING,"Opening the original and extracting text on this device.")
                    val outcome=try{
                        val mime=withContext(Dispatchers.IO){
                            require(uri.scheme=="content")
                            val resolved=contentResolver.getType(uri)
                            val type=resolved?.takeUnless{it=="*/*"}?:declaredMime
                            require(type.startsWith("image/")||type=="application/pdf")
                            type
                        }
                        val receipt=ReceiptReader.read(this@MainActivity,uri,mime,if(batch)"" else caption)
                        if(batch){
                            progress("Saving document ${index+1} of ${uris.size} securely.")
                            val result=persistReceipt(receipt,capturedAt,location)
                            lastSaved=receipt
                            when(result.phase){
                                ReceiptPhase.SAVED->ReceiptImportOutcome.RECORDED
                                ReceiptPhase.LINKED->ReceiptImportOutcome.LINKED
                                ReceiptPhase.DUPLICATE->ReceiptImportOutcome.DUPLICATE
                                ReceiptPhase.REVIEW,ReceiptPhase.SORT->ReceiptImportOutcome.REVIEW
                                else->ReceiptImportOutcome.FAILED
                            }
                        }else{
                            saveReceipt(receipt,capturedAt,location)
                            return@withLock
                        }
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){
                        if(!batch){
                            receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Could not import. Choose a valid image or PDF up to 3 pages / 20 MB.")
                            return@withLock
                        }
                        ReceiptImportOutcome.FAILED
                    }
                    counts=counts.add(outcome)
                    progress("${counts.completed} of ${uris.size} documents processed.")
                }
                receiptUi.value=ReceiptUi(ReceiptPhase.BATCH_DONE,
                    "${counts.recorded} recorded · ${counts.linked} matched · ${counts.duplicate} already saved · ${counts.review} need review · ${counts.failed} failed.",
                    counts,uris.size)
                // Navigate to saved receipts once, not after every document.
                if(lastSaved!=null){smsRevision.intValue++;shared.value=lastSaved}
            }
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
        if(visualPreview)return
        SmsIngress.scan(this, days, completed = { smsMessage.value = it; smsRevision.intValue++ })
    }
    override fun onStart() {
        super.onStart()
        SmsIngress.addListener(smsListener)
        PaymentNotifications.addListener(smsListener)
    }
    override fun onResume() {
        super.onResume()
        if(!visualPreview)com.lumafin.app.notifications.SortReminders.ensure(this)
        refresh.start();refresh.boost()
        smsRevision.intValue++
        bluetoothRevision.intValue++
        if (SmsIngress.settings(this).enabled && SmsIngress.canRead(this)) scanSms(2)
    }
    override fun onPause() {
        frameBenchmark.stop(false);protection.lock();refresh.pause();super.onPause()
    }
    override fun onStop() {
        protection.lock(); refresh.pause()
        SmsIngress.removeListener(smsListener)
        PaymentNotifications.removeListener(smsListener)
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        protection=AppProtection(this); refresh=RefreshControl(this); frameBenchmark=FrameBenchmark(this)
        glassEnabled=GlassPreferences.enabled(this)
        salaryDay=FinancialPreferences.salaryDay(this);reportDefault=FinancialPreferences.defaultPeriod(this)
        enableEdgeToEdge()
        protection.configureWindow()
        budgetNotificationsEnabled=BudgetAlerts.enabled(this)
        store = SecureStore(this)
        if (savedInstanceState == null) acceptIntent(intent)
        val initial = runCatching { store.load() }
        val prefs=getSharedPreferences("appearance",MODE_PRIVATE)
        activeFinancePalette=FinancePalettes.firstOrNull { it.name == prefs.getString("palette","Luma Lime") } ?: FinancePalettes.first()
        setContent {
            val palette=activeFinancePalette
            val backdropLayer=rememberGraphicsLayer()
            val scene=remember(backdropLayer){AmbientScene(backdropLayer)}
            val support=glassSupport(this@MainActivity,LocalView.current.isHardwareAccelerated,glassEnabled,refresh.renderPower)
            CompositionLocalProvider(LocalAmbientScene provides scene,LocalGlassSupport provides support){
            MaterialTheme(colorScheme = darkColorScheme(
                primary = lime, onPrimary = heroInk, secondary = cyan,
                background = background, surface = surface, onSurface = ivory,
                onBackground = ivory, surfaceVariant = raised, onSurfaceVariant = muted,
                outline = outline, outlineVariant = outline, secondaryContainer = androidx.compose.ui.graphics.lerp(surface,lime,.20f),
                onSecondaryContainer = lime, surfaceContainer = raised, surfaceContainerHigh = raised
            ), typography = FinanceTypography, shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp))) {
                if(protection.enabled&&!protection.unlocked) LockedScreen(protection)
                else if (initial.isFailure) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("The secure expense ledger could not be opened. Existing data has not been overwritten.")
                                UpdateEntry(this@MainActivity)
                            }
                        }
                    }
                } else LumaScreen(initial.getOrThrow(), shared.value, { shared.value = null }, store,
                    smsRevision.intValue, smsMessage.value, this@MainActivity, receiptUi.value, bluetoothRevision.intValue,
                    palette = palette, choosePalette = { selected -> activeFinancePalette=selected; prefs.edit().putString("palette",selected.name).apply() },
                    requestSms = { senders, detect ->
                        if(!visualPreview){
                            SmsIngress.configure(this@MainActivity, true, senders,detect)
                            smsRevision.intValue++
                            smsPermissions.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                        }
                    }, stopSms = { senders ->
                        SmsIngress.configure(this@MainActivity, false, senders)
                        smsMessage.value = "Automatic capture paused."
                        smsRevision.intValue++
                    }, scanSms = ::scanSms)
            }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent)
        if(glassLabOpen){frameBenchmark.stop(false);glassLabOpen=false}
        acceptIntent(intent)
    }
    private fun acceptIntent(intent: Intent) {
        if(visualPreview)return
        if(intent.action==com.lumafin.app.notifications.SortReminders.OPEN_FINANCE){openFinanceRequest=true;return}
        if(intent.action==com.lumafin.app.notifications.SortReminders.OPEN_REVIEW){openReviewRequest=true;return}
        if(intent.action==Intent.ACTION_SEND_MULTIPLE){
            val uris=runCatching{
                @Suppress("DEPRECATION")
                val streams:List<*>?=intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                val items:List<*> = if(!streams.isNullOrEmpty())streams else intent.clipData?.let{clip->
                    require(clip.itemCount in 1..10)
                    (0 until clip.itemCount).map{clip.getItemAt(it).uri}
                }?:emptyList<Uri>()
                require(items.size in 1..10&&items.all{it is Uri})
                items.map{it as Uri}
            }.getOrNull()
            if(uris!=null)importReceipts(uris,intent.type.orEmpty())
            else work.launch{receiptMutex.withLock{
                receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Share 1–10 valid image or PDF documents, or use Import receipts.")
            }}
            return
        }
        if (intent.action != Intent.ACTION_SEND) return
        val mime = intent.type.orEmpty()
        if (mime == "text/plain") {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(12000) ?: return
            val capturedAt=System.currentTimeMillis()
            work.launch {
                receiptMutex.withLock {
                    val location=ReceiptLocation.capture(this@MainActivity,capturedAt)
                    try { saveReceipt(SharedReceipt(text,ReceiptParser.fingerprint(text.toByteArray(Charsets.UTF_8)),false),capturedAt,location) }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { receiptUi.value=ReceiptUi(ReceiptPhase.ERROR,"Could not save shared payment. Share the original text again.") }
                }
            }
        } else if (mime.startsWith("image/") || mime == "application/pdf") {
            val uri = runCatching{
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.takeIf{it.itemCount>0}?.getItemAt(0)?.uri
            }.getOrNull()
            if (uri != null) importReceipts(listOf(uri),mime,
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(2000).orEmpty())
        }
    }
}

private enum class ReviewQueue(val label:String){ VERIFY("Verify"), CATEGORIZE("Categorize"), RECONCILE("Reconcile") }
private enum class Page(val label: String) { HOME("Overview"), HISTORY("History"), REVIEW("Review"), ADD("Add"), VEHICLE("Vehicle"), SMS("SMS"), FINANCE("Accounts & bills"), SETTINGS("Settings") }

@Composable
private fun LumaScreen(initial: Snapshot, shared: SharedReceipt?, consume: () -> Unit, store: SecureStore,
                       revision: Int, smsMessage: String, activity: MainActivity, receiptUi: ReceiptUi, bluetoothRevision: Int,
                       palette: FinancePalette, choosePalette:(FinancePalette)->Unit,
                       requestSms: (String,Boolean) -> Unit, stopSms: (String) -> Unit, scanSms: (Int) -> Unit) {
    var snapshot by remember { mutableStateOf(initial) }
    var page by remember { mutableStateOf(Page.HOME) }
    val backStack=remember{mutableStateListOf<Page>()}
    var navigationDirection by remember{mutableIntStateOf(1)}
    val predictiveProgress=remember{mutableFloatStateOf(0f)}
    val predictiveEdge=remember{mutableIntStateOf(1)}
    var predictiveOwner by remember{mutableStateOf<Page?>(null)}
    val gestureScope=rememberCoroutineScope()
    var rebound by remember{mutableStateOf<Job?>(null)}
    fun resetPredictive(){
        rebound?.cancel();rebound=null;predictiveProgress.floatValue=0f;predictiveOwner=null
    }
    var editorDirty by remember { mutableStateOf(false) }
    fun navigate(target:Page){
        if(target==page)return
        resetPredictive()
        if(target==Page.ADD)editorDirty=false
        val tabs=listOf(Page.HOME,Page.HISTORY,Page.ADD,Page.REVIEW,Page.VEHICLE)
        navigationDirection=if(target==Page.HOME)-1 else if(page in tabs&&target in tabs)PrecisionMotion.direction(tabs.indexOf(page),tabs.indexOf(target)) else 1
        if(target==Page.HOME)backStack.clear()
        else { backStack.removeAll{it==target || it==page};backStack.add(page) }
        page=target
    }
    var discardEditor by remember {mutableStateOf(false)}
    fun popPage(){
        navigationDirection=-1
        page=if(backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex) else Page.HOME
    }
    fun back(){resetPredictive();if(page==Page.ADD&&editorDirty)discardEditor=true else popPage()}
    fun settleBack(){
        val owner=predictiveOwner
        val start=predictiveProgress.floatValue
        rebound?.cancel()
        rebound=gestureScope.launch{
            animate(start,0f,animationSpec=FinMotion.settle()){value,_->predictiveProgress.floatValue=value.coerceIn(0f,1f)}
            if(predictiveOwner==owner){predictiveProgress.floatValue=0f;predictiveOwner=null}
        }
    }
    PredictiveBackHandler(enabled=(page!=Page.HOME||activity.glassLabOpen) && !discardEditor){events->
        if(activity.glassLabOpen){
            try{events.collect{};activity.frameBenchmark.stop(false);activity.glassLabOpen=false}
            catch(cancelled:CancellationException){throw cancelled}
            return@PredictiveBackHandler
        }
        rebound?.cancel()
        predictiveOwner=page
        try{
            events.collect{event->
                predictiveEdge.intValue=if(event.swipeEdge==BackEventCompat.EDGE_RIGHT)-1 else 1
                predictiveProgress.floatValue=event.progress.coerceIn(0f,1f)
            }
            // Keep the outgoing page's finger-driven transform through its exit;
            // the incoming page starts at its own transition position.
            if(page==Page.ADD&&editorDirty){settleBack();discardEditor=true}else popPage()
        }catch(cancelled:CancellationException){
            settleBack()
            throw cancelled
        }
    }
    if(discardEditor)AlertDialog(onDismissRequest={discardEditor=false},title={Text("Leave editor?")},
        text={Text("Unsaved changes will be discarded. Saved financial records are unchanged.")},
        confirmButton={TextButton(onClick={discardEditor=false;popPage()}){Text("Leave")}},
        dismissButton={TextButton(onClick={discardEditor=false}){Text("Keep editing")}})

    var liveVehicle by remember { mutableStateOf(!activity.visualPreview) }
    var message by remember { mutableStateOf("") }
    var draftText by remember { mutableStateOf<SharedReceipt?>(null) }
    var correction by remember { mutableStateOf<Review?>(null) }
    var editingEntry by remember { mutableStateOf<Entry?>(null) }
    var editingCapture by remember { mutableStateOf<ReceiptCapture?>(null) }
    var selectedCurrency by remember { mutableStateOf("INR") }
    var selectedTrip by remember { mutableStateOf<String?>(null) }
    var period by remember { mutableStateOf(activity.reportDefault) }
    var customRange by remember { mutableStateOf(DateRange(LocalDate.now().minusDays(29),LocalDate.now())) }
    var historyPeriod by remember { mutableStateOf(activity.reportDefault) }
    var historyCustomRange by remember { mutableStateOf(customRange) }
    LaunchedEffect(activity.reportDefault){period=activity.reportDefault;historyPeriod=activity.reportDefault}
    val activeRange=ReportPeriods.range(historyPeriod,LocalDate.now(),activity.salaryDay,historyCustomRange)
    var historyQuery by remember { mutableStateOf("") }
    var historyFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var analyticsTab by remember { mutableStateOf(AnalyticsTab.SUMMARY) }
    var dashboardLayout by remember { mutableStateOf(DashboardPreferences.load(activity)) }
    var editingDashboard by remember { mutableStateOf(false) }
    if(editingDashboard)DashboardEditor(dashboardLayout,{editingDashboard=false}){layout->
        DashboardPreferences.save(activity,layout);dashboardLayout=layout;editingDashboard=false
    }
    var recentReceipt by remember { mutableStateOf<String?>(null) }
    var financeBills by remember{mutableStateOf(false)}
    LaunchedEffect(activity.openFinanceRequest){if(activity.openFinanceRequest){financeBills=true;navigate(Page.FINANCE);activity.consumeFinanceRequest()}}
    LaunchedEffect(activity.openReviewRequest){if(activity.openReviewRequest){navigate(Page.REVIEW);activity.consumeReviewRequest()}}
    LaunchedEffect(page,analyticsTab,period){activity.refresh.boost()}
    LaunchedEffect(shared) {
        if (shared != null) { draftText = null; correction = null; editingEntry = null; editingCapture = null; historyQuery = ""; historyFilter=HistoryFilter.ALL; recentReceipt=shared.fingerprint; navigate(Page.HISTORY); consume() }
    }
    LaunchedEffect(revision) {
        val before=snapshot
        withContext(Dispatchers.IO){runCatching { store.load() }}.onSuccess { if(snapshot===before)snapshot = it }
            .onFailure { message = "Could not refresh secure ledger. Existing data has not been overwritten." }
    }
    fun persist(change: (Snapshot) -> Result): Boolean {
        return runCatching { store.transact(change) }.fold(
            onSuccess = { snapshot = it.snapshot; message = it.message; true },
            onFailure = { message = if(it is IllegalArgumentException) it.message ?: "Check transaction details." else "Could not securely save. Nothing was changed."; false }
        )
    }
    LaunchedEffect(receiptUi.phase) {
        if(receiptUi.phase in setOf(ReceiptPhase.SAVED,ReceiptPhase.LINKED,ReceiptPhase.DUPLICATE,ReceiptPhase.SORT)){
            if(receiptUi.phase in setOf(ReceiptPhase.SAVED,ReceiptPhase.LINKED)) activity.feedback(true)
            delay(5500);activity.dismissReceiptStatus()
        }
    }
    val unresolvedReceiptCount=remember(snapshot){Ledger.unresolvedReceipts(snapshot).size}
    val suspiciousReceipts=remember(snapshot){Ledger.suspectReceiptEntries(snapshot)}
    val suspiciousIds=remember(suspiciousReceipts){suspiciousReceipts.map{it.id}.toSet()}
    val sortableEntries=remember(snapshot,suspiciousIds){snapshot.entries.count{Ledger.needsSorting(it.canonical)&&it.id !in suspiciousIds}}
    var reviewQueue by remember{mutableStateOf(ReviewQueue.VERIFY)}
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Keep navigation state above the lab branch, but remove the financial
    // surfaces while measuring. This is still the activity's measured window.
    if(activity.glassLabOpen){
        GlassValidationScreen(activity)
        return
    }
    val scene=checkNotNull(LocalAmbientScene.current)
    Box(Modifier.fillMaxSize()){
    SceneBackdrop(scene,Modifier.matchParentSize())
    Scaffold(
        modifier=Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = ivory,
        bottomBar = {
            if (!keyboardOpen) {
                Box(Modifier.fillMaxWidth().background(background.copy(alpha=if(LocalGlassSupport.current==GlassSupport.READY).45f else 1f)).navigationBarsPadding().padding(horizontal=12.dp,vertical=6.dp),
                    contentAlignment = Alignment.Center) {
                    val tabs=listOf(Page.HOME,Page.HISTORY,Page.ADD,Page.REVIEW,Page.VEHICLE)
                    Box(Modifier.widthIn(max=560.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .border(1.dp,outline,RoundedCornerShape(24.dp))){
                    HeroBackdrop(Modifier.matchParentSize(),24)
                    Row(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=2.dp)
                        .financeSelectionTrack(tabs.indexOf(page),tabs.size),
                        verticalAlignment = Alignment.CenterVertically) {
                        tabs.forEach { p ->
                            Box(Modifier.weight(1f)) {
                                FinNavItem(
                                    label = when(p) { Page.HOME -> "Home"; Page.HISTORY -> "Activity"; Page.REVIEW -> "Review"; Page.ADD -> "Add"; Page.VEHICLE -> "Vehicle"; Page.SMS -> "Capture"; Page.FINANCE -> "Accounts"; Page.SETTINGS -> "Settings" },
                                    glyph = when(p) { Page.HOME -> Glyph.OVERVIEW; Page.HISTORY -> Glyph.HISTORY; Page.REVIEW -> Glyph.REVIEW; Page.ADD -> Glyph.ADD; Page.VEHICLE -> Glyph.VEHICLE; Page.SMS -> Glyph.CAPTURE; Page.FINANCE -> Glyph.CAPTURE; Page.SETTINGS -> Glyph.SETTINGS },
                                    active = p == page, newItem = p == Page.ADD, badge = if(p == Page.REVIEW) snapshot.reviews.size+sortableEntries+unresolvedReceiptCount+suspiciousReceipts.size else 0,
                                    onClick = {
                                        if(p == Page.HOME && page == Page.HOME) analyticsTab=AnalyticsTab.SUMMARY
                                        if(p == Page.REVIEW && page != Page.REVIEW)reviewQueue=ReviewQueue.VERIFY
                                        if(p == Page.HISTORY && page != Page.HISTORY) {recentReceipt=null;historyFilter=HistoryFilter.ALL;historyQuery=""}
                                        if (p == Page.ADD && page != Page.ADD) { draftText = null; correction = null; editingEntry = null; editingCapture = null }
                                        navigate(p); message = ""; activity.dismissReceiptStatus()
                                    })
                            }
                        }
                    }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding(), contentAlignment = Alignment.TopCenter) {
        val scroll = rememberScrollState()
        LaunchedEffect(page, draftText) { scroll.scrollTo(0) }
        Column(Modifier.widthIn(max = 840.dp).fillMaxSize().verticalScroll(scroll).padding(horizontal=16.dp,vertical=12.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 320.dp
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if(page!=Page.HOME){IconButton(onClick={back()}){Text("‹",style=MaterialTheme.typography.headlineLarge,color=lime,modifier=Modifier.semantics{contentDescription="Back"})}}
                    if (!compact) {
                        Box(Modifier.size(34.dp).background(lime,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                            FinGlyph(Glyph.UP,heroInk,Modifier.size(23.dp))
                        }
                        Spacer(Modifier.width(9.dp))
                    }
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append("Luma")
                        pushStyle(androidx.compose.ui.text.SpanStyle(color=lime)); append("FIN"); pop()
                    }, style=if(compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color=ivory,
                        modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    IconButton(onClick = { navigate(Page.SETTINGS) }) { FinGlyph(Glyph.SETTINGS,lime,Modifier.size(25.dp).semantics { contentDescription = "Settings" }) }
                }
            }
            if(activity.visualPreview) Text("Visual preview · use synthetic records only",color=muted,style=MaterialTheme.typography.bodySmall)
            if (message.isNotBlank()) Text(message, color = cyan)
            ReceiptStatus(receiptUi,activity::chooseReceipt,activity::dismissReceiptStatus)
            AnimatedContent(targetState=page,transitionSpec = {
                val direction=if(predictiveOwner==initialState)-predictiveEdge.intValue else navigationDirection
                ((fadeIn(tween(175,delayMillis=100,easing=LumaEase)) + slideInHorizontally(FinMotion.enterPage()){direction*it/18}) togetherWith
                    (fadeOut(FinMotion.exit())+slideOutHorizontally(FinMotion.exitPage()){-direction*it/12})).using(SizeTransform(clip=true){_,_->snap()})
            },label="Page transition") { shown ->
            DisposableEffect(shown){
                onDispose{if(predictiveOwner==shown&&page!=shown){predictiveProgress.floatValue=0f;predictiveOwner=null}}
            }
            Column(Modifier.fillMaxWidth().graphicsLayer{
                val motion=PrecisionMotion.backTransform(if(shown==predictiveOwner)predictiveProgress.floatValue else 0f,predictiveEdge.intValue)
                translationX=size.width*motion.offsetFraction;scaleX=motion.scale;scaleY=motion.scale;alpha=motion.alpha
            },verticalArrangement=Arrangement.spacedBy(15.dp)) {
            when (shown) {
                Page.HOME -> {
                    val currencies = remember(snapshot) {
                        (listOf("INR") + snapshot.entries.map { it.canonical.currency } + snapshot.budgets.map { it.currency }).distinct()
                    }
                    val trips = remember(snapshot) {
                        (snapshot.entries.map { it.canonical.trip } + snapshot.budgets.map { it.trip }).filter { it.isNotBlank() }.distinct().sorted()
                    }
                    val day = LocalDate.now()
                    val report = remember(snapshot, selectedCurrency, selectedTrip, period, day,activity.salaryDay,customRange) {
                        Insights.report(snapshot, selectedCurrency, selectedTrip, period, day,salaryDay=activity.salaryDay,custom=customRange)
                    }
                    FinSection("Overview", when{
                        report.range==null&&report.requestedRange!=null->"No elapsed days in selected period"
                        report.range!=null&&report.requestedRange!=null&&report.range!=report.requestedRange->"Recorded through "+report.range.end.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
                        else->null
                    })
                    AnalyticsTabs(analyticsTab){analyticsTab=it}
                    if(analyticsTab!=AnalyticsTab.BUDGETS) ReportPeriodControls(period,customRange,activity.salaryDay,{period=it},{customRange=it})
                    if(currencies.size>1 || (analyticsTab!=AnalyticsTab.BUDGETS && trips.isNotEmpty())) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        if(currencies.size>1)Box(Modifier.weight(1f)){Choice("Currency",currencies,selectedCurrency,{it}){selectedCurrency=it}}
                        if(analyticsTab!=AnalyticsTab.BUDGETS && trips.isNotEmpty())Box(Modifier.weight(1.4f)){Choice("Trip",listOf<String?>(null)+trips,selectedTrip,{it?:"All expenses"}){selectedTrip=it}}
                    }
                    AnimatedContent(targetState=analyticsTab,transitionSpec={
                        val direction=PrecisionMotion.direction(initialState.ordinal,targetState.ordinal)
                        ((fadeIn(tween(160,delayMillis=100,easing=LumaEase))+slideInHorizontally(FinMotion.panel()){direction*it/20}) togetherWith
                            (fadeOut(FinMotion.exit())+slideOutHorizontally(FinMotion.exitPage()){-direction*it/16}))
                            .using(SizeTransform(clip=true){_,_->snap()})
                    },label="Analytics view"){tab->
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)){
                            when(tab){
                                AnalyticsTab.SUMMARY->{
                                    SpendingHero(report,selectedCurrency,selectedTrip)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FinAction(onClick = { activity.chooseReceipt() }, enabled=!receiptUi.busy, colors=ButtonDefaults.buttonColors(containerColor=raised,contentColor=ivory),
                                            modifier = Modifier.weight(1f).heightIn(min=52.dp)) {
                                            FinGlyph(Glyph.RECEIPT,lime,Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Import receipts")
                                        }
                                        FinAction(onClick = { draftText = null; correction = null; editingEntry=null; editingCapture=null; navigate(Page.ADD) }, modifier = Modifier.weight(1f).heightIn(min=52.dp)) {
                                            FinGlyph(Glyph.ADD,heroInk,Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Expense")
                                        }
                                    }
                                    val missingReceipts=unresolvedReceiptCount
                                    if (snapshot.reviews.isNotEmpty() || sortableEntries>0 || missingReceipts>0 || suspiciousReceipts.isNotEmpty() || snapshot.entries.any { it.canonical.status == Status.PENDING }) {
                                        val pending = snapshot.entries.count { it.canonical.status == Status.PENDING }
                                        val verifyCount = snapshot.reviews.size+missingReceipts+suspiciousReceipts.size
                                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.lerp(surface,warm,.075f)).padding(12.dp),
                                            verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                                FinGlyph(Glyph.REVIEW,warm); Text("Payments to review",style=MaterialTheme.typography.titleMedium,color=warm)
                                            }
                                            Text("$verifyCount need verification · $sortableEntries to categorize · $pending pending",color=ivory,style=MaterialTheme.typography.bodyMedium)
                                            if(verifyCount>0) Text("Unconfirmed payments stay outside recorded spending.",color=muted,style=MaterialTheme.typography.bodySmall)
                                            if(verifyCount>0||sortableEntries>0) TextButton(onClick = { reviewQueue=if(verifyCount>0)ReviewQueue.VERIFY else ReviewQueue.CATEGORIZE;navigate(Page.REVIEW) },modifier=Modifier.fillMaxWidth()) { Text("Open review") }
                                            if(pending>0) TextButton(onClick = { recentReceipt=null; historyPeriod=Period.ALL; navigate(Page.HISTORY); historyQuery = "";historyFilter=HistoryFilter.PENDING },modifier=Modifier.fillMaxWidth()) { Text("View pending payments") }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                                        TextButton(onClick={editingDashboard=true}){Text("Customize")}
                                    }
                                    dashboardLayout.visible.forEach{widget->key(widget){
                                        when(widget){
                                            DashboardWidget.METRICS->OverviewTiles(report,selectedCurrency)
                                            DashboardWidget.FINANCE->FinancialBookShortcut(snapshot){financeBills=false;navigate(Page.FINANCE)}
                                            DashboardWidget.RECENT->RecentActivity(snapshot,selectedCurrency,selectedTrip,ReportPeriods.range(period,day,activity.salaryDay,customRange),day,onAll={
                                                historyPeriod=period;historyCustomRange=customRange;historyQuery="";historyFilter=HistoryFilter.ALL;recentReceipt=null;navigate(Page.HISTORY)
                                            },onEdit={item->editingEntry=item;correction=null;editingCapture=null;draftText=null;navigate(Page.ADD)})
                                            DashboardWidget.FLOW->MoneyActivityPanel(report,selectedCurrency)
                                            DashboardWidget.BUDGET->DashboardBudgets(snapshot,selectedCurrency,day,RecurringCycle(if(activity.reportDefault==Period.SALARY)activity.salaryDay else null)){analyticsTab=AnalyticsTab.BUDGETS}
                                        }
                                    }}
                                }
                                AnalyticsTab.TRENDS->{
                                    PeriodComparison(report,selectedCurrency)
                                    SpendingDashboard(report,selectedCurrency,snapshot,selectedTrip,tab)
                                    MonthlyInsights(snapshot,selectedCurrency,selectedTrip,day,
                                        RecurringCycle(if(period==Period.SALARY||period==Period.PREVIOUS_SALARY) activity.salaryDay else null),
                                        previousSalary=period==Period.PREVIOUS_SALARY)
                                }
                                AnalyticsTab.BREAKDOWN->SpendingDashboard(report,selectedCurrency,snapshot,selectedTrip,tab)
                                AnalyticsTab.BUDGETS->{
                                    val salaryBasis=activity.reportDefault==Period.SALARY
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        FinPill("Calendar month",!salaryBasis,{FinancialPreferences.setSalaryDefault(activity,false);activity.reportDefault=Period.THIS_MONTH},Modifier.weight(1f))
                                        FinPill("Salary cycle",salaryBasis,{FinancialPreferences.setSalaryDefault(activity,true);activity.reportDefault=Period.SALARY},Modifier.weight(1f))
                                    }
                                    Text("Recurring limits, alerts, default reports and projections use the selected cycle. All recorded expenses in $selectedCurrency are included; trip filters do not change this limit.",color=muted,style=MaterialTheme.typography.bodySmall)
                                    MonthlyBudgetPanel(snapshot,selectedCurrency,day,RecurringCycle(if(activity.reportDefault==Period.SALARY)activity.salaryDay else null)){category,amount->
                                        persist { latest -> Result(MonthlyBudgets.save(latest,category,selectedCurrency,amount),Outcome.ADDED,if(amount==null)"Recurring limit removed" else "Recurring limit saved") }
                                    }
                                    CycleBudgetPace(snapshot,selectedCurrency,day,RecurringCycle(if(activity.reportDefault==Period.SALARY)activity.salaryDay else null))
                                    ForecastPanel(snapshot,selectedCurrency,day,RecurringCycle(if(activity.reportDefault==Period.SALARY)activity.salaryDay else null))
                                    OutlinedButton(onClick={navigate(Page.VEHICLE)},modifier=Modifier.fillMaxWidth()){Text("Manage trip budgets")}
                                }
                            }
                        }
                    }

                }
                Page.HISTORY -> {
                    HistoryPanel(snapshot, activeRange, historyQuery, { historyQuery = it }, historyFilter,{historyFilter=it},activity, recentReceipt,
                        periodControls={ReportPeriodControls(historyPeriod,historyCustomRange,activity.salaryDay,{historyPeriod=it},{historyCustomRange=it})},
                        openReview={ reviewQueue=ReviewQueue.VERIFY;navigate(Page.REVIEW) }, setReceiptIgnored={capture,ignored->persist{Ledger.setReceiptIgnored(it,capture.fingerprint,ignored)}}, confirm = { id -> persist { Ledger.confirmPending(it,id) } },
                        undo = { id -> persist { Ledger.undoEdit(it,id) } },
                        edit = { item -> editingEntry=item; correction=null; editingCapture=null; draftText=null; navigate(Page.ADD) },
                        editReceipt = { capture ->
                            val existing=snapshot.entries.find { entry -> entry.evidence.any { it.sourceId==capture.fingerprint && it.source==capture.source } }
                            val review=snapshot.reviews.find { it.evidence.sourceId==capture.fingerprint && it.evidence.source==capture.source }
                            editingEntry=existing; correction=review; editingCapture=capture
                            draftText=SharedReceipt(capture.text,capture.fingerprint,capture.hasAttachment,capture.mime)
                            navigate(Page.ADD)
                        })
                }
                Page.REVIEW -> {
                    val uncategorized=remember(snapshot,suspiciousIds){snapshot.entries.filter{Ledger.needsSorting(it.canonical)&&it.id !in suspiciousIds}.sortedByDescending{it.canonical.epochMillis}}
                    val reconciliation=remember(snapshot){snapshot.reviews.filter{it.candidates.isNotEmpty()||it.reason.contains("reference",true)}}
                    val verify=remember(snapshot,reconciliation){snapshot.reviews.filterNot{it in reconciliation}}
                    val conflicts=if(reviewQueue==ReviewQueue.RECONCILE)reconciliation else verify
                    val missing=remember(snapshot){Ledger.unresolvedReceipts(snapshot).sortedByDescending{it.capturedAt}}
                    FinSection("Review", "Verify sources before recording spending", Glyph.REVIEW)
                    val counts=listOf(verify.size+missing.size+suspiciousReceipts.size,uncategorized.size,reconciliation.size)
                    FinanceSegments(ReviewQueue.entries.mapIndexed{i,q->"${q.label} · ${counts[i]}"},reviewQueue.ordinal){reviewQueue=ReviewQueue.entries[it]}
                    ReviewHistoryButton(snapshot)
                    if(reviewQueue==ReviewQueue.CATEGORIZE){
                    Text("Confirmed purchases only. Categorization does not change spending totals.",color=muted,style=MaterialTheme.typography.bodySmall)
                    val automatic=remember(snapshot){Ledger.autoCategoryCount(snapshot)}
                    if(automatic>0) Panel {
                        Text("$automatic confirmed purchases can be categorized automatically")
                        FinAction(onClick={persist{Ledger.categorizeExisting(it)}}){Text("Apply categories")}
                    }
                    QuickSortPanel(snapshot,emptyList(),uncategorized,
                        sortReview={r,category,rememberMerchant->persist{Ledger.sortReview(it,r.id,category,rememberMerchant)};activity.dismissReceiptStatus()},
                        sortEntry={entry,category,rememberMerchant->persist{Ledger.sortEntry(it,entry.id,category,rememberMerchant)};activity.dismissReceiptStatus()},
                        editReview={r->correction=r;draftText=null;editingEntry=null;editingCapture=null;navigate(Page.ADD)},
                        editEntry={entry->editingEntry=entry;correction=null;draftText=null;editingCapture=null;navigate(Page.ADD)})
                    } else {
                    if(reviewQueue==ReviewQueue.VERIFY){
                    suspiciousReceipts.forEach{entry->key(entry.id){
                        Panel{
                            Text("Recorded receipt needs amount verification",color=warm,style=MaterialTheme.typography.titleMedium)
                            Text(entry.canonical.party+" · "+money(entry.canonical.minor,entry.canonical.currency))
                            Text("The printed amount in words disagrees with the recorded amount. Totals remain unchanged until you verify and edit.",color=muted)
                            val originals=snapshot.receipts.filter{c->entry.evidence.any{it.sourceId==c.fingerprint&&it.source==c.source}}
                            if(originals.isNotEmpty())ReceiptGalleryButton(activity,originals,0,"View original")
                            FinAction(onClick={editingEntry=entry;correction=null;editingCapture=null;draftText=null;navigate(Page.ADD)}){Text("Verify & edit recorded log")}
                        }
                    }}
                    if(missing.isNotEmpty()){
                        Panel {
                            Text("Saved receipts needing details · ${missing.size}",style=MaterialTheme.typography.titleLarge)
                            Text("Unrecognized receipts are safe in the encrypted vault and excluded from totals.",color=muted)
                        }
                        missing.take(10).forEach{capture->
                            key(capture.fingerprint){Panel{
                                ReceiptLogCard(activity,capture,null,false,false,{},
                                    retry=if(capture.hasAttachment){{activity.retryReceipt(capture)}}else null){
                                    editingEntry=null;correction=null;editingCapture=capture
                                    draftText=SharedReceipt(capture.text,capture.fingerprint,capture.hasAttachment,capture.mime);navigate(Page.ADD)
                                }
                                TextButton(onClick={persist{Ledger.setReceiptIgnored(it,capture.fingerprint,true)}}){Text("Keep original, skip review")}
                            }}
                        }
                        if(missing.size>10) TextButton(onClick={recentReceipt=missing.first().fingerprint;historyFilter=HistoryFilter.ALL;historyQuery="";navigate(Page.HISTORY)}){Text("View all saved receipts")}
                    }
                    }
                    Text(if(reviewQueue==ReviewQueue.RECONCILE)"Compare related payment evidence before linking or correcting." else "Unconfirmed payments stay outside spending totals. Verify their amount, date and purpose.", color = muted)
                    if (conflicts.isEmpty()&&(reviewQueue==ReviewQueue.RECONCILE||missing.isEmpty()&&suspiciousReceipts.isEmpty())) {
                        Text(if(reviewQueue==ReviewQueue.RECONCILE)"No matching conflicts." else "No payments need verification.",style=MaterialTheme.typography.titleMedium)
                    }
                    val groups=remember(snapshot,conflicts){Ledger.reviewGroups(snapshot,conflicts)}
                    var dismissReview by remember { mutableStateOf<Review?>(null) }
                    groups.forEach { group -> key(group.key) {
                        Panel {
                            val sharedReference=group.reference!=null && (group.items.size>1||group.items.any{Ledger.requiresConflictVerification(it)})
                            if(sharedReference){
                                Text("Shared payment reference",style=MaterialTheme.typography.titleLarge,color=warm)
                                Text("${group.items.size} unresolved observation(s) · compare with the original bank/app records",style=MaterialTheme.typography.bodySmall,color=muted)
                                if(group.recorded.isNotEmpty()){
                                    Text("Already recorded · unchanged",color=muted,style=MaterialTheme.typography.labelLarge)
                                    group.recorded.forEach{recorded->
                                        LedgerLine(recorded,onClick={editingEntry=recorded;correction=null;editingCapture=null;draftText=null;navigate(Page.ADD)})
                                    }
                                    HorizontalDivider(color=outline)
                                }
                            }
                            group.items.forEachIndexed { index,r -> key(r.id) {
                            if(index>0)HorizontalDivider(color=outline)
                            Text(r.evidence.party.ifBlank { r.evidence.kind.label },style=MaterialTheme.typography.titleMedium)
                            FinAmount(money(r.evidence.minor,r.evidence.currency),MaterialTheme.typography.headlineMedium)
                            Text("${r.evidence.kind.label} · ${r.evidence.status.name.lowercase(Locale.ROOT).replaceFirstChar{it.titlecase(Locale.ROOT)}}",
                                color=muted,style=MaterialTheme.typography.bodyMedium)
                            Text("${r.evidence.source.name.lowercase(Locale.ROOT).replaceFirstChar{it.titlecase(Locale.ROOT)}} · "+Instant.ofEpochMilli(r.evidence.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm")),color=muted,style=MaterialTheme.typography.bodySmall)
                            if(r.evidence.kind.adjustment)Text("Link the original purchase before this return can reduce spending.",color=warm,style=MaterialTheme.typography.bodyMedium)
                            Text(r.reason, color = muted)
                            PaymentSummary(r.evidence)
                            if(!sharedReference && !r.canKeepSeparate && r.reason.contains("reference",true)){
                                r.candidates.mapNotNull{id->snapshot.entries.find{it.id==id}}.forEach{existing->
                                    val recorded=existing.canonical
                                    HorizontalDivider(color=outline)
                                    Text("Recorded transaction",style=MaterialTheme.typography.labelLarge,color=muted)
                                    Text(recorded.party.ifBlank{recorded.kind.label},style=MaterialTheme.typography.titleMedium)
                                    FinAmount(money(recorded.minor,recorded.currency),MaterialTheme.typography.titleLarge)
                                    Text("${recorded.kind.label} · ${recorded.status.name.lowercase(Locale.ROOT)} · "+Instant.ofEpochMilli(recorded.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate(),
                                        style=MaterialTheme.typography.bodySmall,color=muted)
                                }
                            }
                            snapshot.receipts.firstOrNull { it.fingerprint==r.evidence.sourceId && it.source==r.evidence.source }?.let { capture ->
                                ReceiptAttachment(activity,capture); ReceiptCaptureMetadata(capture)
                            }
                            val receiptSuggestion=Ledger.isReceiptLinkSuggestion(r)
                            if (r.canKeepSeparate || r.reason.startsWith("Possible card settlement") || receiptSuggestion) {
                                if(receiptSuggestion)Text("Link only if this is the same payment. The existing amount, date and category will remain unchanged.",color=muted,style=MaterialTheme.typography.bodyMedium)
                                r.candidates.forEach { id ->
                                    val candidate = snapshot.entries.find { it.id == id }
                                    if (candidate != null) OutlinedButton(onClick = { persist { Ledger.resolveExpected(it,r,target=candidate) } }, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                                        val recorded=candidate.canonical
                                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                            Text("Link to "+recorded.party.ifBlank{recorded.kind.label},style=MaterialTheme.typography.titleMedium)
                                            Text(money(recorded.minor,recorded.currency)+" · "+recorded.kind.label+" · "+recorded.status.name.lowercase(Locale.ROOT),style=MaterialTheme.typography.bodyMedium)
                                            Text(recorded.payment.timeOrigin.label+": "+Instant.ofEpochMilli(recorded.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm")),style=MaterialTheme.typography.bodySmall)
                                            if(recorded.payment.description().isNotBlank())Text(recorded.payment.description(),style=MaterialTheme.typography.bodySmall)
                                            if(recorded.reference.isNotBlank())Text("Reference: "+recorded.reference,style=MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                if(r.canKeepSeparate)Button(onClick = { persist { Ledger.resolveExpected(it,r,keepSeparate=true) } }, modifier = Modifier.fillMaxWidth()) { Text("Separate payment") }
                            }
                            TextButton(onClick = { correction = r; draftText = null; editingEntry = null; editingCapture = null; navigate(Page.ADD) }) { Text(if(Ledger.requiresConflictVerification(r))"Verify & correct" else "Correct details") }
                            TextButton(onClick = { dismissReview=r }) { Text("Dismiss item") }
                            }}
                        }
                    }}
                    dismissReview?.let{r->
                        AlertDialog(onDismissRequest={dismissReview=null},title={Text("Dismiss this observation?")},
                            text={Text("This source will stay excluded on re-import. Existing transactions and other unresolved observations are unchanged.")},
                            confirmButton={TextButton(onClick={persist{Ledger.resolveExpected(it,r,dismiss=true)};dismissReview=null}){Text("Dismiss observation")}},
                            dismissButton={TextButton(onClick={dismissReview=null}){Text("Cancel")}})
                    }
                    }
                }
                Page.SETTINGS -> SettingsPanel(activity,revision,palette,choosePalette,snapshot,{change->persist(change)},period,customRange) { navigate(Page.SMS) }
                Page.FINANCE -> FinancialBookPanel(snapshot,financeBills,{change->persist(change)},{navigate(Page.SMS)},
                    {draftText=null;correction=null;editingEntry=null;editingCapture=null;navigate(Page.ADD)})
                Page.SMS -> if(activity.visualPreview) Text("Automatic SMS and notification capture are disabled in this offline preview.",color=muted) else SmsPanel(activity, revision, smsMessage, requestSms, stopSms, scanSms)
                Page.VEHICLE -> {
                    val vehicleCurrencies=(listOf("INR")+snapshot.budgets.map { it.currency }+snapshot.entries.map { it.canonical.currency }).distinct()
                    val vehicleTrips=(snapshot.budgets.map { it.trip }+snapshot.entries.map { it.canonical.trip }).filter { it.isNotBlank() }.distinct().sorted()
                    FinSection("Trip budgets","Set and manage trip spending limits",Glyph.VEHICLE)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) { Choice("Currency",vehicleCurrencies,selectedCurrency,{ it }) { selectedCurrency=it } }
                        Box(Modifier.weight(1.5f)) { Choice("Trip",listOf<String?>(null)+vehicleTrips,selectedTrip,{ it ?: "New trip" }) { selectedTrip=it } }
                    }
                    BudgetPanel(snapshot, selectedCurrency, selectedTrip) { trip, value ->
                        val ok = persist { latest ->
                            Result(Insights.saveBudget(latest, trip, selectedCurrency, value), Outcome.ADDED,
                                if (value == null) "Budget removed" else "Trip budget saved")
                        }
                        if (ok) selectedTrip = trip
                        ok
                    }
                    ActiveTripPanel(snapshot,selectedTrip,selectedCurrency,
                        start={ days -> selectedTrip?.let { trip -> persist { latest ->
                            Result(ActiveTrips.start(latest,trip,selectedCurrency,System.currentTimeMillis(),days),Outcome.ADDED,"Trip capture started.")
                        } } },
                        stop={ persist { Result(ActiveTrips.stop(it),Outcome.ADDED,"Trip capture stopped.") } })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = liveVehicle, enabled=!activity.visualPreview, onClick = { liveVehicle = true }, label = { Text("Live car link · test") }, modifier = Modifier.weight(1f))
                        FilterChip(selected = !liveVehicle, onClick = { liveVehicle = false }, label = { Text("Completed trips") }, modifier = Modifier.weight(1f))
                    }
                    if (liveVehicle && !activity.visualPreview) CarSyncPanel(store, snapshot)
                    else VehiclePanel(snapshot, activity, bluetoothRevision,
                    save = { incoming ->
                        var overlaps = false
                        val ok = persist { latest ->
                            overlaps = incoming.any { candidate -> latest.carTrips.any { live -> overlapsRecordedJourney(candidate, live) } }
                            if (overlaps) Result(latest, Outcome.REVIEW, "Import not saved: a completed journey overlaps a live recording. Verify which log to keep.")
                            else Result(latest.copy(vehicleTrips = VehicleTrips.merge(latest.vehicleTrips, incoming)), Outcome.ADDED, "Vehicle trips saved; balances unchanged.")
                        }
                        ok && !overlaps
                    }, rename = { id, label ->
                        persist { latest ->
                            val updated = latest.vehicleTrips.map { if (it.id == id) it.copy(label = label.trim()) else it }
                            Result(latest.copy(vehicleTrips = updated), Outcome.ADDED, "Journey trip label updated")
                        }
                    })
                }
                Page.ADD -> key(draftText, correction?.id, editingEntry?.id) {
                    if (draftText == null && correction == null && editingEntry == null) OutlinedButton(onClick = { activity.chooseReceipt() }, enabled=!receiptUi.busy, modifier = Modifier.fillMaxWidth()) { Text("Import images / PDFs") }
                    EntryForm(snapshot, draftText, correction, editingEntry, editingCapture, { if(page==Page.ADD)editorDirty=it }) { evidence, verifiedConflict, expectedRelated ->
                        // Corrections replace the unresolved review only after the new draft is checked and saved.
                        var outcome = Outcome.DUPLICATE
                        val ok = persist { latest ->
                            val expected=correction
                            val existing=editingEntry
                            val result=if(existing != null) Ledger.edit(latest,existing.id,existing.canonical,evidence)
                            else if(expected!=null)Ledger.correctReview(latest,expected,evidence,verifiedConflict,expectedRelated)
                            else Ledger.ingest(latest,evidence)
                            result.also{outcome=it.outcome}
                        }
                        if (ok) { activity.dismissReceiptStatus(); draftText = null; correction = null; editingEntry=null; editingCapture=null;historyQuery="";historyFilter=HistoryFilter.ALL;recentReceipt=null; activity.feedback(true); val destination=if(outcome==Outcome.REVIEW)Page.REVIEW else Page.HISTORY; backStack.removeAll{it==Page.ADD||it==destination}; page=destination }
                    }
                }
            }
            }
            }
        }
        }
    }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(surface).animateContentSize(FinMotion.panel()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> Choice(label: String, values: List<T>, value: T, display: (T) -> String, onChange: (T) -> Unit) {
    if(values.size<=1){
        Column { Text(label,color=muted,style=MaterialTheme.typography.labelMedium);Text(display(value),style=MaterialTheme.typography.bodyMedium) }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, color = muted, style = MaterialTheme.typography.labelMedium)
        Box {
            Surface(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min=50.dp), shape = RoundedCornerShape(14.dp), color = raised, border = androidx.compose.foundation.BorderStroke(1.dp,outline)) {
                Row(Modifier.padding(horizontal=12.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(display(value),modifier=Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
                    FinChevron(expanded)
                }
            }
            if(expanded){
                var query by remember { mutableStateOf("") }
                val filtered=remember(values,query){values.filter{display(it).contains(query.trim(),ignoreCase=true)}}
                ModalBottomSheet(onDismissRequest={expanded=false},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=surface){
                    Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(label,style=MaterialTheme.typography.titleLarge)
                        if(values.size>=9) OutlinedTextField(query,{query=it},label={Text("Search "+label.lowercase(Locale.ROOT))},singleLine=true,modifier=Modifier.fillMaxWidth())
                        if(filtered.isEmpty()) Text("No matching options",color=muted)
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max=400.dp)){
                            items(filtered){v->
                                val selected=v==value
                                Row(Modifier.fillMaxWidth().heightIn(min=52.dp).semantics{this.selected=selected}
                                    .clickable{onChange(v);expanded=false}.padding(horizontal=4.dp,vertical=10.dp),
                                    verticalAlignment=Alignment.CenterVertically){
                                    Text(display(v),modifier=Modifier.weight(1f),color=if(selected)lime else ivory,style=MaterialTheme.typography.bodyLarge)
                                    if(selected) Text("Selected",color=lime,style=MaterialTheme.typography.labelMedium)
                                }
                                HorizontalDivider(color=outline.copy(alpha=.55f))
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun EntryForm(snapshot: Snapshot, receipt: SharedReceipt?, correction: Review?, editing:Entry?, capture:ReceiptCapture?, onDirty:(Boolean)->Unit, submit: (Evidence,Boolean,List<Review>) -> Unit) {
    val raw = receipt?.text
    val parsed = remember(receipt) {
        raw?.let {
            if(it.contains(ReceiptRecognition.CONFLICT)||it.contains("OCR amount conflict",true)||
                ReceiptParser.hasAmbiguousSignedAmount(it)||ReceiptParser.malformedPaymentAmount(it)||ReceiptParser.competingLabelledAmounts(it)||ReceiptParser.writtenAmountConflict(it)||
                PaymentReference.candidates(it).size>1||ReceiptDetails.conflictingMerchants(it)) Draft()
            else if (receipt?.fromDocument == true) ReceiptParser.parse(it) else {
            val ranked = ReceiptParser.parse(it)
            val general = SharedText.parse(it)
            if (ranked.amount.isNotBlank()) ranked.copy(kind = general.kind, status = general.status) else general
        } }
    }
    val prior = editing?.canonical ?: correction?.evidence
    val conflict=raw?.let{it.contains(ReceiptRecognition.CONFLICT)||ReceiptDetails.conflictingMerchants(it)}==true
    val reviewConflict=correction?.let(Ledger::requiresConflictVerification)==true
    val expectedRelated=remember(correction?.id){correction?.let{Ledger.relatedReviews(snapshot,it)}.orEmpty()}
    val staleReview=correction!=null&&(snapshot.reviews.none{it==correction}||Ledger.relatedReviews(snapshot,correction)!=expectedRelated)
    val verifyConflict=conflict||reviewConflict
    val reviewFields=remember(raw,capture){if(conflict)ReceiptRecognition.reviewFields(raw.orEmpty(),capture?.capturedAt?:System.currentTimeMillis()) else ReceiptRecognition.ReviewFields()}
    val hints = remember(receipt,reviewFields) { if(conflict)ReceiptHints(merchant=reviewFields.merchant) else raw?.let { ReceiptDetails.suggest(it) } ?: ReceiptHints() }
    var amount by remember { mutableStateOf(prior?.let { decimal(it.minor, it.currency) } ?: if(conflict)reviewFields.amount else parsed?.amount.orEmpty()) }
    var currency by remember { mutableStateOf(prior?.currency ?: "INR") }
    var kind by remember { mutableStateOf(prior?.kind ?: parsed?.kind ?: if(raw!=null)Kind.UNKNOWN else Kind.PURCHASE) }
    var status by remember { mutableStateOf(prior?.status ?: parsed?.status ?: Status.SETTLED) }
    var party by remember { mutableStateOf(prior?.party ?: hints.merchant) }
    var account by remember { mutableStateOf(prior?.account.orEmpty()) }
    val initialPayment=remember(prior,capture,reviewFields){
        prior?.payment?:if(conflict)reviewFields.payment.copy(
            timeOrigin=if(reviewFields.printedAt!=null)TimeOrigin.PAYMENT else if(capture!=null)TimeOrigin.SHARED else TimeOrigin.UNKNOWN)
        else capture?.evidence()?.payment?:PaymentMetadata(timeOrigin=if(capture!=null)TimeOrigin.SHARED else TimeOrigin.UNKNOWN)
    }
    var paymentApp by remember { mutableStateOf(initialPayment.app) }
    var paymentMode by remember { mutableStateOf(initialPayment.mode) }
    var cardLabel by remember { mutableStateOf(initialPayment.card) }
    var cardSuffix by remember { mutableStateOf(initialPayment.cardSuffix) }
    val initialEpoch=prior?.epochMillis ?: reviewFields.printedAt ?: capture?.paymentAt ?: capture?.capturedAt ?: System.currentTimeMillis()
    var date by remember { mutableStateOf(if(prior!=null||capture!=null)Instant.ofEpochMilli(initialEpoch).atZone(ZoneId.systemDefault()).toLocalDate().toString() else hints.date.ifBlank { LocalDate.now().toString() }) }
    var clock by remember { mutableStateOf(Instant.ofEpochMilli(initialEpoch).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm:ss"))) }
    var trip by remember { mutableStateOf(prior?.trip.orEmpty()) }
    var category by remember { mutableStateOf(prior?.category ?: hints.category) }
    var categoryTouched by remember { mutableStateOf(false) }
    var volume by remember { mutableStateOf(prior?.fuelPurchasedMillilitres?.let { BigDecimal.valueOf(it, 3).stripTrailingZeros().toPlainString() } ?: hints.fuelLitres) }
    var reference by remember { mutableStateOf(prior?.reference ?: if(conflict)reviewFields.reference else raw?.let(PaymentReference::extract).orEmpty()) }
    var original by remember { mutableStateOf(prior?.originalId) }
    var conflictConfirmed by remember(amount,currency,kind,status,party,account,paymentApp,paymentMode,cardLabel,cardSuffix,date,clock,trip,category,volume,reference,original) { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val currentFields=listOf(amount,currency,kind,status,party,account,paymentApp,paymentMode,cardLabel,cardSuffix,date,clock,trip,category,volume,reference,original)
    val initialFields=remember { currentFields }
    SideEffect { onDirty(currentFields!=initialFields) }
    FinSection(if (receipt?.fromDocument == true) "Review receipt" else if (raw != null) "Review payment" else if (prior != null) "Edit transaction" else "New transaction",
        if(raw != null) "Confirm the extracted details before saving." else null,
        if(raw != null) Glyph.RECEIPT else Glyph.ADD)
    if (prior?.source in setOf(Source.SMS, Source.NOTIFICATION)) Text("Verify the payment alert in the originating app. Enter the actual merchant or counterparty.", color = cyan)
    if (raw != null) {
        var expanded by remember { mutableStateOf(false) }
        Panel {
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress { expanded = !expanded },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FinGlyph(Glyph.RECEIPT,lime)
                Text(if(expanded) "Hide source text" else "View original receipt text",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
                FinChevron(expanded)
            }
            AnimatedVisibility(expanded,enter=fadeIn()+expandVertically(FinMotion.panel()),exit=fadeOut()+shrinkVertically(FinMotion.panel())) {
                Text(raw.take(2000),color=muted,style=MaterialTheme.typography.bodySmall)
            }
            if(ReceiptParser.writtenAmountConflict(raw)||conflict)
                Text("OCR evidence disagrees. Suggested fields are unverified; confirm amount, recipient, status, time and any reference or payment details against the original.",color=warm,style=MaterialTheme.typography.bodyMedium)
            if(conflict&&reviewFields.writtenAmounts.isNotEmpty())
                Text("Written amount evidence: "+reviewFields.writtenAmounts.joinToString(" / "){"₹"+it},color=muted,style=MaterialTheme.typography.bodyMedium)
            if(capture?.hasAttachment==true)ReceiptAttachment(LocalContext.current,capture)
            Text("An invoice or amount due is not proof of payment. Nothing is saved until confirmed.", color=muted,style=MaterialTheme.typography.bodySmall)
        }
    }
    Panel {
        Text("Payment amount", color=lime,style=MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(amount, { amount = it;conflictConfirmed=false }, label = { Text("Amount") }, textStyle=MaterialTheme.typography.headlineMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(currency, { currency = it.uppercase(Locale.ROOT).take(3);conflictConfirmed=false }, label = { Text("ISO") }, singleLine = true, modifier = Modifier.width(82.dp))
        }
        TransactionKindPicker(kind){kind=it;conflictConfirmed=false}
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Status.entries.forEach { state -> FilterChip(selected = status == state, onClick = { status = state;conflictConfirmed=false },
                label = { Text(state.name.lowercase().replaceFirstChar { it.uppercase() }) }, shape=RoundedCornerShape(50),
                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=lime,selectedLabelColor=heroInk)) }
        }
        if (status != Status.SETTLED) Text("Excluded from spending until payment is confirmed.", color = warm, style = MaterialTheme.typography.bodySmall)
        else if(kind != Kind.UNKNOWN && !kind.expense && !kind.adjustment && kind != Kind.INCOME) Text("Money movement · not counted as spending.",color=cyan,style=MaterialTheme.typography.bodySmall)
    }
    Panel {
        Text("Transaction details", style=MaterialTheme.typography.titleLarge)
        prior?.let{PaymentSummary(it)}
        OutlinedTextField(party, { party = it;conflictConfirmed=false }, label = { Text("Merchant / counterparty") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PaymentDateTimeFields(date,clock,{date=it;conflictConfirmed=false},{clock=it;conflictConfirmed=false})
        if(prior==null&&capture!=null&&reviewFields.printedAt==null&&capture.paymentAt==null)
            Text("Payment time unknown. Shown time is receipt import; correct it if known.",color=warm,style=MaterialTheme.typography.bodySmall)
        if (kind.expense) Choice("Category", (listOf("Chai","Coffee","Fuel","Tolls","Food","Stay","Shopping","Transport","Subscriptions","Fees","Parking","Personal","Miscellaneous","Groceries","Health","Other") + category).distinct(), category, { it }) { categoryTouched=true;category = it }
        if (kind.expense && category.equals("Fuel", true)) OutlinedTextField(volume, { volume = it.take(14) },
            label = { Text("Fuel purchased (litres, optional)") }, supportingText = { Text("Receipt quantity, not fuel consumed while driving.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
        if(kind.expense && category.equals("Fuel",true) && volume.isNotBlank()){
            val unitPrice=remember(amount,currency,volume){
                runCatching {
                    val minor=SharedText.minor(amount,currency)
                    val millilitres=ReceiptDetails.millilitres(volume)
                    val units=Currency.getInstance(currency).defaultFractionDigits
                    BigDecimal.valueOf(minor,units).divide(BigDecimal.valueOf(millilitres,3),units,java.math.RoundingMode.HALF_UP).toPlainString()
                }.getOrNull()
            }
            if(unitPrice!=null) FinAmount("$currency $unitPrice / L",MaterialTheme.typography.titleMedium,cyan)
        }
    }
    val knownTrips = remember(snapshot) {
        (snapshot.budgets.map { it.trip } + snapshot.entries.map { it.canonical.trip }).filter { it.isNotBlank() }.distinct().sorted()
    }
    val adjustmentMinor=remember(amount,currency){runCatching{SharedText.minor(amount,currency)}.getOrNull()}
    val originalOptions=remember(snapshot,currency,adjustmentMinor,editing?.id,kind){
        if(kind.adjustment)Ledger.adjustmentPurchases(snapshot,currency,adjustmentMinor,editing?.id)else emptyList()
    }
    if(kind.adjustment){
        AdjustmentPurchasePicker(originalOptions,original,currency,adjustmentMinor){original=it}
        val originalEntry=originalOptions.firstOrNull{it.entry.id==original}?.entry
        if(reference.isNotBlank()&&originalEntry!=null&&
            (reference.trim().equals(originalEntry.canonical.reference,true)||originalEntry.evidence.any{it.reference.equals(reference.trim(),true)})){
            Text("This reference belongs to the original purchase. Enter the refund's own reference if known, or leave the reference blank.",color=warm,style=MaterialTheme.typography.bodyMedium)
        }
    }
    var showAdditional by remember { mutableStateOf(false) }
    Panel {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress { showAdditional = !showAdditional },
            verticalAlignment=Alignment.CenterVertically) {
            Text("Account & payment reference", style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            FinChevron(showAdditional)
        }
        AnimatedVisibility(showAdditional,enter=fadeIn()+expandVertically(FinMotion.panel()),exit=fadeOut()+shrinkVertically(FinMotion.panel())) {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(trip, { trip = it.take(120) }, label = { Text("Trip name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (knownTrips.isNotEmpty()) Choice("Existing trip", listOf("") + knownTrips, trip.takeIf { it in knownTrips }.orEmpty(),
                { it.ifBlank { "Choose existing trip" } }) { if (it.isNotBlank()) trip = it }
            Choice("Payment mode",PaymentMode.entries,paymentMode,{it.label.ifBlank{"Unknown"}}){paymentMode=it;conflictConfirmed=false}
            OutlinedTextField(paymentApp,{paymentApp=it.take(80);conflictConfirmed=false},label={Text("Payment app (optional)")},singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(cardLabel,{cardLabel=it.take(80);conflictConfirmed=false},label={Text("Card name (optional)")},supportingText={Text("Issuer or card nickname only. Never enter a full card number.")},singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(cardSuffix,{if(it.length<=4&&it.all(Char::isDigit)){cardSuffix=it;conflictConfirmed=false}},label={Text("Visible card suffix (optional)")},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(account, { account = it;conflictConfirmed=false }, label = { Text("Account nickname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(reference, { reference = it;conflictConfirmed=false }, label = { Text("Verified reference (optional)") }, supportingText = { Text("Use the same namespace and unique ID, e.g. upi:123456789012. Never use card numbers.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        if(!showAdditional) {
            val summary=listOf(paymentApp,paymentMode.label,cardLabel,cardSuffix.takeIf{it.isNotBlank()}?.let{"•••• "+it}.orEmpty(),if(reference.isNotBlank())"Reference present" else "").filter{it.isNotBlank()}.joinToString(" · ")
            if(summary.isNotBlank())Text(summary,color=muted,style=MaterialTheme.typography.bodySmall)
        }
    }
    if(staleReview)Text("This review changed while open. Go back and reopen it before saving.",color=warm,style=MaterialTheme.typography.bodyMedium)
    if(verifyConflict){
        Text(if(reviewConflict)correction!!.reason else "Receipt evidence disagrees; verify the original.",color=warm,style=MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Checkbox(conflictConfirmed,{conflictConfirmed=it},enabled=!staleReview)
            Text("I checked the original payment evidence and confirm these details, status and time.",modifier=Modifier.weight(1f))
        }
    }
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    FinAction(enabled=!staleReview&&(!verifyConflict||conflictConfirmed),onClick = {
        if(kind.adjustment && originalOptions.none{it.entry.id==original}){
            error="Choose an original purchase with enough remaining amount."
            return@FinAction
        }
        if(kind.adjustment && reference.isNotBlank() && originalOptions.any{p->p.entry.id==original&&
            (p.entry.canonical.reference.equals(reference.trim(),true)||p.entry.evidence.any{it.reference.equals(reference.trim(),true)})}){
            error="Use the refund's own reference, not the original purchase reference."
            return@FinAction
        }
        try {
            require(!verifyConflict||conflictConfirmed) { "Verify the payment details against the original before saving." }
            require(kind != Kind.UNKNOWN) { "Choose the transaction type." }
            require(party.isNotBlank()) { "Enter the merchant or counterparty." }
            require(!kind.adjustment || originalOptions.any{it.entry.id==original}) { "Choose a purchase with enough remaining refundable amount." }
            require(cardSuffix.isBlank()||cardSuffix.length in 2..4)
            require(!Regex("""\d{6,}""").containsMatchIn(cardLabel))
            val day = LocalDate.parse(date)
            val epoch = day.atTime(LocalTime.parse(clock)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val e = Evidence(prior?.source ?: if (receipt?.fromDocument == true) Source.RECEIPT else if (raw != null) Source.SHARED_TEXT else Source.MANUAL,
                prior?.sourceId ?: receipt?.fingerprint ?: UUID.randomUUID().toString(), kind, SharedText.minor(amount, currency), currency, party.trim(), account.trim(), epoch,
                status, reference.trim(), if (kind.adjustment) original else null, trip.trim(), if (kind.expense) category else "Other",
                if (kind.expense && category.equals("Fuel", true) && volume.isNotBlank()) ReceiptDetails.millilitres(volume) else null,
                initialPayment.copy(app=paymentApp.trim(),mode=paymentMode,card=cardLabel.trim(),cardSuffix=cardSuffix,
                    timeOrigin=when{
                        conflict&&reviewFields.printedAt==null&&capture?.paymentAt==null&&capture!=null&&epoch/1000==capture.capturedAt/1000->TimeOrigin.SHARED
                        epoch/1000==initialEpoch/1000&&initialPayment.timeOrigin!=TimeOrigin.UNKNOWN->initialPayment.timeOrigin
                        else->TimeOrigin.MANUAL
                    }),
                categoryOrigin=if(kind.expense && (categoryTouched || category!="Other" && (prior==null || prior.category!=category || correction!=null)))CategoryOrigin.USER else prior?.categoryOrigin?:CategoryOrigin.UNSPECIFIED)
            submit(e,conflictConfirmed,expectedRelated)
        } catch (_: Exception) { error = "Check type, amount, currency, merchant, date, reference, original purchase and any fuel quantity." }
    }, modifier = Modifier.fillMaxWidth().heightIn(min=56.dp)) { FinGlyph(Glyph.CHECK,heroInk,Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(if(editing != null) "Save changes" else "Confirm & record") }
}

@Composable
private fun SmsPanel(activity: MainActivity, revision: Int, message: String,
                     requestSms: (String,Boolean) -> Unit, stopSms: (String) -> Unit, scanSms: (Int) -> Unit) {
    val settings = remember(revision) { SmsIngress.settings(activity) }
    val canRead = remember(revision) { SmsIngress.canRead(activity) }
    val canReceive = remember(revision) { SmsIngress.canReceive(activity) }
    var senderText by remember { mutableStateOf(settings.approved.sorted().joinToString(", ")) }
    var detectBanks by remember { mutableStateOf(settings.detectBanks) }
    var importPeriod by remember { mutableStateOf(Period.MONTH) }
    var importRange by remember {mutableStateOf(DateRange(LocalDate.now().minusDays(29),LocalDate.now()))}
    val range=ReportPeriods.range(importPeriod,LocalDate.now(),activity.salaryDay,importRange)!!
    val approved = BankSms.approvedSenders(senderText)
    FinSection("Payment capture","Approved SMS & payment notifications",Glyph.CAPTURE)
    Panel {
        Text(if (!settings.enabled) "Paused" else if (canRead && canReceive) "Capture enabled" else if (canRead) "History import only" else "Permission unavailable", color = lime, style = MaterialTheme.typography.titleLarge)
        Text("Recognized bank alerts only. Raw SMS and OTPs are not retained.", color=muted)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Detect bank senders automatically",modifier=Modifier.weight(1f))
            Switch(checked=detectBanks,onCheckedChange={ detectBanks=it })
        }
        var advancedSenders by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress{advancedSenders=!advancedSenders},verticalAlignment=Alignment.CenterVertically){
            Text("Advanced sender IDs · ${approved.size}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            FinChevron(advancedSenders)
        }
        AnimatedVisibility(advancedSenders,enter=expandVertically(FinMotion.panel())+fadeIn(),exit=shrinkVertically(FinMotion.panel())+fadeOut()){
            OutlinedTextField(senderText, { senderText = it.take(2000) }, label = { Text("Approved sender IDs (comma-separated)") },
                supportingText = { Text("Use complete sender headers, not bank names.") }, modifier = Modifier.fillMaxWidth())
        }
        Button(onClick = { requestSms(senderText,detectBanks) }, enabled = approved.isNotEmpty() || detectBanks, modifier = Modifier.fillMaxWidth()) {
            Text(if(settings.enabled) "Save capture settings" else "Enable SMS capture")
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
        Text("Capture checks the last two days on resume. You can explicitly import a longer window. Clear classified payments create logs; uncertain alerts go to Review.", color = muted)
        Choice("Import range",listOf(Period.TODAY,Period.WEEK,Period.MONTH,Period.THIS_MONTH,Period.SALARY,Period.PREVIOUS_SALARY,Period.CUSTOM),importPeriod,{it.label}){importPeriod=it}
        if(importPeriod==Period.CUSTOM)DateRangeFields(importRange){importRange=it}
        Text(range.displayRange()+" · inbox receipt dates",color=muted)
        Button(onClick = { activity.scanSmsRange(range) }, enabled = settings.enabled && canRead && (settings.approved.isNotEmpty() || settings.detectBanks), modifier = Modifier.fillMaxWidth()) { Text("Scan approved SMS") }
        if(activity.manualSmsResult.isNotBlank())Text("Last requested import: "+activity.manualSmsResult,color=cyan)
        if(message.isNotBlank())Text("Automatic capture: $message",color=muted,style=MaterialTheme.typography.bodySmall)
    }
    PaymentNotificationPanel(activity, revision)
    CaptureDiagnosticsPanel(activity,revision)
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
    var showPackageIds by remember { mutableStateOf(false) }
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
        val knownInstalled=launchers.filter{it.first in PaymentDetails.knownPaymentApps}
        if(knownInstalled.isNotEmpty()){
            Text("Common payment apps",style=MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                knownInstalled.forEach{(pkg,label)->
                    FinPill(PaymentDetails.knownPaymentApps[pkg]?:label,pkg in approved,{
                        packageText=(if(pkg in approved)approved-pkg else approved+pkg).take(30).sorted().joinToString(", ")
                    })
                }
            }
        }
        Choice("Add an installed app", listOf("") + launchers.map { it.first }, selectedApp, { pkg ->
            launchers.find { it.first == pkg }?.second ?: "Choose a financial app"
        }) { selectedApp = it }
        if (selectedApp.isNotBlank()) TextButton(onClick = {
            packageText = (approved + selectedApp).take(30).sorted().joinToString(", ")
            selectedApp = ""
        }) { Text("Add to approved list") }
        Text("${approved.size} approved apps",style=MaterialTheme.typography.titleSmall)
        approved.sorted().forEach{pkg->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(PaymentDetails.knownPaymentApps[pkg]?:launchers.find{it.first==pkg}?.second?:pkg,modifier=Modifier.weight(1f),maxLines=2)
                TextButton(onClick={packageText=(approved-pkg).sorted().joinToString(", ")}){Text("Remove")}
            }
        }
        TextButton(onClick={showPackageIds=!showPackageIds}){Text(if(showPackageIds)"Hide advanced IDs" else "Advanced package IDs");FinChevron(showPackageIds)}
        AnimatedVisibility(showPackageIds){
            OutlinedTextField(packageText, { packageText = it.take(6000) }, label = { Text("Approved app package IDs") },
                supportingText = { Text("Separate IDs with commas. Select only financial apps.") }, modifier = Modifier.fillMaxWidth())
        }
        Button(onClick = {
            PaymentNotifications.configure(activity, true, packageText); captureEnabled = true
            configMessage = if(allowed)"Saved. Listening to approved apps." else "Saved. Grant LumaFIN notification access in Android settings."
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
private fun SpendingHero(report: InsightReport, currency: String, trip: String?) {
    val totals = report.totals
    var ready by remember(report) { mutableStateOf(false) }
    LaunchedEffect(report) { ready=true }
    val chartReveal=animateFloatAsState(if(ready) 1f else 0f,FinMotion.chart(),label="Hero chart sweep")
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .border(1.dp,outline,RoundedCornerShape(20.dp))){
    HeroBackdrop(Modifier.matchParentSize(),cornerDp=20)
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Net spending · $currency",color=muted,style=MaterialTheme.typography.titleMedium)
        FinAmount(money(totals.net,currency),MaterialTheme.typography.displayMedium)
        if(trip!=null)Text(trip,color=muted,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        if (report.trend.isNotEmpty() && report.trend.any{it.minor!=0L}) {
            Text("Cumulative spending · bucket-end totals",color=muted,style=MaterialTheme.typography.bodySmall)
            PrecisionTrendLine(report.trend,chartReveal,lime,Modifier.fillMaxWidth().height(88.dp)
                .semantics{contentDescription="Cumulative net spending: "+money(totals.net,currency)})
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text(report.trend.first().from.format(dateLabel),color=muted,style=MaterialTheme.typography.labelSmall)
                Text(report.trend.last().through.format(dateLabel),color=muted,style=MaterialTheme.typography.labelSmall)
            }
        } else Text("No confirmed net spending",color=muted,style=MaterialTheme.typography.bodySmall)
        report.previousNet?.let { prior ->
            val difference=totals.net-prior
            Text(when {
                difference>0 -> "+${money(difference,currency)} vs recorded previous equal period"
                difference<0 -> "−${money(-difference,currency)} vs recorded previous equal period"
                else -> "Same as previous equal period"
            },color=if(difference>0) warm else cyan,style=MaterialTheme.typography.bodySmall)
        }
        if(totals.adjustments!=0L)Text("Returned: "+money(totals.adjustments,currency),color=cyan,style=MaterialTheme.typography.bodySmall)
    }
    }
}
@Composable
private fun SpendingDashboard(report: InsightReport, currency: String,snapshot:Snapshot,trip:String?,tab:AnalyticsTab) {
    val totals = report.totals
    var ready by remember(report) { mutableStateOf(false) }
    LaunchedEffect(report) { ready=true }
    val chartRevealState=animateFloatAsState(if(ready) 1f else 0f,FinMotion.chart(),label="Chart reveal")

    if (totals.count == 0) {
        Panel {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                FinGlyph(Glyph.OVERVIEW,lime); Text("Spending insights", style = MaterialTheme.typography.titleLarge)
            }
            Text("Record or confirm a paid transaction to unlock trends, categories and merchants.", color = muted)
            Text("Card bill payments and transfers are not expenses.", color=cyan, style=MaterialTheme.typography.bodySmall)
        }
        return
    }
    if(tab==AnalyticsTab.TRENDS){
    Panel {
        Text("Spending over time", style = MaterialTheme.typography.titleLarge)
        if (report.trend.isEmpty() || report.totals.net == 0L) {
            Text("No net spending in this period.", color = muted)
        } else {
            var selected by remember(report.trend) { mutableIntStateOf(report.trend.indices.maxByOrNull { report.trend[it].minor } ?: 0) }
            val max = report.trend.maxOf { it.minor }.coerceAtLeast(1L)
            val current = report.trend[selected]
            FinAmount(money(current.minor,currency),MaterialTheme.typography.headlineSmall,lime)
            Text(rangeLabel(current), color = muted)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text("Scale",color=muted,style=MaterialTheme.typography.labelMedium)
                Text(money(max,currency),color=ivory,style=MaterialTheme.typography.labelMedium)
            }
            Box(Modifier.fillMaxWidth().height(146.dp)) {
            Canvas(Modifier.matchParentSize()) { for (i in 0..4) { val y=size.height*i/4f; drawLine(outline,Offset(0f,y),Offset(size.width,y),1.dp.toPx()) } }
            Row(Modifier.fillMaxWidth().fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom) {
                report.trend.forEachIndexed { i, bucket ->
                    val fraction=rememberUpdatedState((bucket.minor.toDouble() / max).toFloat().coerceIn(0f,1f))
                    Box(Modifier.weight(1f).fillMaxHeight().finPress(role=androidx.compose.ui.semantics.Role.RadioButton) { selected = i }
                        .semantics { contentDescription = "${rangeLabel(bucket)}, ${money(bucket.minor, currency)}"; this.selected=i==selected },
                        contentAlignment = Alignment.BottomCenter) {
                        val bar=animateColorAsState(if(i==selected) lime else androidx.compose.ui.graphics.lerp(raised,lime,.24f),FinMotion.change(),label="Bar selection")
                        PrecisionBar(fraction,bar,Modifier.fillMaxSize())
                    }
                }
            }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(report.trend.first().from.format(dateLabel), color = muted, style = MaterialTheme.typography.labelSmall)
                Text(report.trend.last().through.format(dateLabel), color = muted, style = MaterialTheme.typography.labelSmall)
            }
            Text("Tap a bar to inspect its value.", color = muted, style = MaterialTheme.typography.bodySmall)
            Text("Cumulative spending", fontWeight = FontWeight.SemiBold)
            PrecisionTrendLine(report.trend,chartRevealState,cyan,Modifier.fillMaxWidth().height(72.dp)
                .semantics{contentDescription="Cumulative spending: "+money(totals.net,currency)})
        }
    }
    if (report.recentDays.isNotEmpty()) DailyHeatmap(report, currency,snapshot,trip)
    return
    }
    // A ranked ledger is more legible than a donut plus duplicate bars.
    // Values and fractions update atomically; the chart never invents points.
    Column(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text("Category breakdown",style=MaterialTheme.typography.titleLarge)
        FinAmount(money(totals.net,currency),MaterialTheme.typography.headlineMedium)
        if (report.categories.isEmpty()||totals.net<=0L) Text("No net category spending in this period.", color=muted)
        else report.categories.forEachIndexed { i,item ->
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(item.label,style=MaterialTheme.typography.bodyLarge)
                        Text(percentLabel(item.minor,totals.net),style=MaterialTheme.typography.bodySmall,color=muted)
                    }
                    FinAmount(money(item.minor,currency),MaterialTheme.typography.titleMedium)
                }
                val fraction=(item.minor.toDouble()/totals.net).toFloat().coerceIn(0f,1f)
                LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(5.dp),
                    color=if(i==0)lime else cyan,trackColor=outline)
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
            FinProgress(if(totals.net>0L)(item.minor.toDouble()/totals.net).toFloat() else 0f,chartColors[i % chartColors.size])
        }
    }
}

@Composable
private fun DailyHeatmap(report: InsightReport, currency: String,snapshot:Snapshot,trip:String?) {
    val days = report.recentDays
    var picked by remember(report.range) { mutableStateOf(days.last().day) }
    val selected = days.firstOrNull { it.day==picked } ?: days.last()
    val max = days.maxOf { it.minor }.coerceAtLeast(1L)
    var details by remember(report.range) { mutableStateOf(false) }
    Panel {
        Text("Spending calendar", style=MaterialTheme.typography.titleLarge)
        Text("${days.first().day.format(dateLabel)} – ${days.last().day.format(dateLabel)}",color=muted)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                FinAmount(money(selected.minor,currency),MaterialTheme.typography.headlineSmall,lime)
                Text(selected.day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")),color=muted)
            }
            Text("${report.spendingDays} spending days",style=MaterialTheme.typography.labelMedium,color=muted)
        }
        val slots=List<DaySpend?>(days.first().day.dayOfWeek.value-1){null}+days
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            listOf("M","T","W","T","F","S","S").forEach{label->
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(label,color=muted,style=MaterialTheme.typography.labelSmall)}
            }
        }
        slots.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                (week+List<DaySpend?>(7-week.size){null}).forEach { day ->
                    if(day==null) Spacer(Modifier.weight(1f))
                    else key(day.day) {
                        val fraction=(day.minor.toDouble()/max).toFloat().coerceIn(0f,1f)
                        val active=day.day==selected.day
                        val fill by animateColorAsState(if(active) lime else if(day.minor==0L) raised else
                            androidx.compose.ui.graphics.lerp(raised,lime,fraction*.75f),FinMotion.change(),label="Day fill")
                        val ink by animateColorAsState(if(active||fraction>.65f) heroInk else ivory,FinMotion.change(),label="Day ink")
                        val ring by animateColorAsState(if(active) ivory else Color.Transparent,FinMotion.change(),label="Day ring")
                        Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(10.dp)).background(fill)
                            .border(2.dp,ring,RoundedCornerShape(10.dp)).finPress(role=androidx.compose.ui.semantics.Role.RadioButton){picked=day.day;details=true}
                            .semantics { contentDescription="${day.day}: ${money(day.minor,currency)}"; this.selected=active },
                            contentAlignment=Alignment.Center){
                            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                                Text(day.day.dayOfMonth.toString(),color=ink,style=MaterialTheme.typography.labelMedium,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal)
                                if(day.minor>0L) Box(Modifier.size(4.dp).background(ink,CircleShape))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress { details=!details },verticalAlignment=Alignment.CenterVertically){
            Text(if(details)"Hide day breakdown" else "View day breakdown",modifier=Modifier.weight(1f),color=lime)
            FinChevron(details)
        }
        AnimatedVisibility(details,enter=fadeIn()+expandVertically(FinMotion.panel()),exit=fadeOut()+shrinkVertically(FinMotion.panel())){
            val cutoff=report.observedThrough?:LocalDate.now()
            val dayDetails=remember(snapshot,currency,trip,selected.day,cutoff){Insights.dayDetails(snapshot,currency,trip,selected.day,asOf=cutoff)}
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                HorizontalDivider(color=outline)
                Text("${dayDetails.totals.count} settled purchase(s)",style=MaterialTheme.typography.titleMedium)
                Text("Gross ${money(dayDetails.totals.gross,currency)} · returned ${money(dayDetails.totals.adjustments,currency)}",style=MaterialTheme.typography.bodySmall,color=muted)
                if(dayDetails.purchases.isEmpty()) Text("No settled purchases on this day.",color=muted)
                dayDetails.purchases.take(8).forEach { entry ->
                    val e=entry.canonical
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        FinGlyph(categoryGlyph(e),cyan,Modifier.size(22.dp))
                        Column(Modifier.weight(1f)){
                            Text(e.party.ifBlank{e.kind.label},maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(e.category,color=muted,style=MaterialTheme.typography.labelSmall)
                        }
                        Text(money(e.minor,currency),style=MaterialTheme.typography.titleSmall)
                    }
                }
                if(dayDetails.purchases.size>8) Text("Showing 8 of ${dayDetails.purchases.size} purchases. All are included in the total.",color=muted,style=MaterialTheme.typography.bodySmall)
                Text("Purchase amounts are before linked returns. Net spending above includes returns; card bills and transfers are excluded.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
        }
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
            FinProgress((spent.toDouble()/existing.minor).toFloat(),if(remaining<0) warm else lime)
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
private fun HistoryPanel(snapshot: Snapshot, range:DateRange?, query: String, change: (String) -> Unit, filter:HistoryFilter,changeFilter:(HistoryFilter)->Unit,activity:MainActivity, recentReceipt:String?, periodControls:@Composable ()->Unit, openReview:()->Unit, setReceiptIgnored:(ReceiptCapture,Boolean)->Unit, confirm: (String) -> Unit, undo:(String)->Unit, edit:(Entry)->Unit, editReceipt:(ReceiptCapture)->Unit) {
    var confirming by remember { mutableStateOf<Entry?>(null) }
    var receiptOnly by remember { mutableStateOf(recentReceipt != null) }
    var receiptQuery by remember { mutableStateOf("") }
    var appliedReceipt by remember { mutableStateOf("") }
    LaunchedEffect(receiptQuery){delay(180);appliedReceipt=receiptQuery}
    var receiptLimit by remember { mutableIntStateOf(20) }
    LaunchedEffect(recentReceipt) { if(recentReceipt!=null){receiptOnly=true;receiptQuery="";appliedReceipt="";receiptLimit=20} }
    var applied by remember { mutableStateOf(query) }
    var historyPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(query) { delay(220); applied = query; historyPage = 0 }
    LaunchedEffect(filter,range){historyPage=0}
    val entries = remember(snapshot, applied,filter,range) { Insights.filteredHistory(snapshot,applied,filter,range) }
    val lastPage = ((entries.size - 1).coerceAtLeast(0)) / 40
    val visiblePage = historyPage.coerceIn(0, lastPage)
    FinSection("Activity",if(receiptOnly)"${snapshot.receipts.size} saved receipts" else "${entries.size} transactions",Glyph.HISTORY)
    val sortPosted=remember(snapshot){snapshot.entries.count{Ledger.needsSorting(it.canonical)}}
    val sortUnposted=0
    val verify=remember(snapshot){snapshot.reviews.size+Ledger.unresolvedReceipts(snapshot).size+Ledger.suspectReceiptEntries(snapshot).size}
    if(sortPosted+sortUnposted+verify>0) Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress(onClick=openReview),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        FinGlyph(Glyph.REVIEW,warm,Modifier.size(20.dp))
        Text("${sortPosted+sortUnposted} to categorize · $verify to verify",modifier=Modifier.weight(1f),color=warm,style=MaterialTheme.typography.bodyMedium)
        Text("Review",color=lime,style=MaterialTheme.typography.labelLarge)
    }
    FinanceSegments(listOf("Transactions","Receipts · ${snapshot.receipts.size}"),if(receiptOnly)1 else 0){receiptOnly=it==1}
    if(receiptOnly) Text("All saved receipts · independent of transaction dates",color=muted,style=MaterialTheme.typography.bodySmall)
    else periodControls()
    OutlinedTextField(if(receiptOnly)receiptQuery else query,{text->
        if(receiptOnly){receiptQuery=text.take(120);receiptLimit=20}else change(text.take(120))
    },placeholder={Text(if(receiptOnly)"Search receipts" else "Search transactions")},
        leadingIcon={FinGlyph(Glyph.SEARCH,muted)},trailingIcon={
            if((if(receiptOnly)receiptQuery else query).isNotBlank())IconButton(onClick={if(receiptOnly){receiptQuery="";receiptLimit=20}else change("")},modifier=Modifier.semantics{contentDescription="Clear search"}){Text("×",color=ivory)}
        },shape=RoundedCornerShape(12.dp),singleLine=true,modifier=Modifier.fillMaxWidth())
    if(!receiptOnly) Choice("Transaction type",HistoryFilter.entries,filter,{it.label},changeFilter)
    if (receiptOnly) {
        val captures=remember(snapshot,appliedReceipt){Insights.receiptHistory(snapshot,appliedReceipt)}
        if(captures.isEmpty()) Text("No saved receipts match this search.",color=muted)
        if(captures.isNotEmpty()) ReceiptGalleryButton(activity,captures,captures.indexOfFirst{it.fingerprint==recentReceipt}.coerceAtLeast(0),"Browse receipts · ${captures.size}")
        captures.take(receiptLimit).forEach { capture ->
            key(capture.fingerprint,capture.source){
            val linked=snapshot.entries.firstOrNull { e -> e.evidence.any { it.sourceId==capture.fingerprint && it.source==capture.source } }
            val queued=snapshot.reviews.any { it.evidence.sourceId==capture.fingerprint && it.evidence.source==capture.source }
            val dismissed=snapshot.dismissed.any { it.sourceId==capture.fingerprint && it.source==capture.source }
            Panel {
                ReceiptLogCard(activity,capture,linked,queued,dismissed,openReview,retry=if(linked==null&&!queued&&!dismissed&&capture.hasAttachment&&!capture.ignoredForReview){{activity.retryReceipt(capture)}}else null) { editReceipt(capture) }
                if(linked==null&&!queued&&!dismissed)TextButton(onClick={setReceiptIgnored(capture,!capture.ignoredForReview)}){Text(if(capture.ignoredForReview)"Return to review" else "Keep original, skip review")}
            }
            }
        }
        if(captures.size>receiptLimit) TextButton(onClick={ receiptLimit+=20 }) { Text("Show more receipts") }
        return
    }
    if(query.isNotBlank()||filter!=HistoryFilter.ALL)TextButton(onClick={change("");changeFilter(HistoryFilter.ALL)}){Text("Clear filters")}
    if (entries.isEmpty()) Panel {
        FinGlyph(Glyph.HISTORY,lime,Modifier.size(32.dp))
        Text(if (applied.isBlank()&&filter==HistoryFilter.ALL) "No transactions yet." else "No matching transactions",style=MaterialTheme.typography.titleLarge)
        Text(if(applied.isBlank()&&filter==HistoryFilter.ALL) "Share a receipt or add a transaction to get started." else "Try another search or filter.",color=muted)
    }
    val pageEntries=entries.drop(visiblePage * 40).take(40)
    pageEntries.forEachIndexed { index, entry ->
        key(entry.id) {
            val a = entry.canonical
            val date=Instant.ofEpochMilli(a.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
            if(index==0 || Instant.ofEpochMilli(pageEntries[index-1].canonical.epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()!=date)
                Text(date.format(DateTimeFormatter.ofPattern("EEEE, d MMM yyyy")),style=MaterialTheme.typography.labelLarge,color=muted)
            var expanded by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                LedgerLine(entry,expanded=expanded,onClick={expanded=!expanded})
                AnimatedVisibility(expanded,enter=fadeIn(FinMotion.change())+expandVertically(FinMotion.panel()),exit=fadeOut(FinMotion.exit())+shrinkVertically(FinMotion.exit())) {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(when { a.status != Status.SETTLED -> "Excluded"; a.kind.expense -> "Expense"; a.kind.adjustment -> "Linked adjustment"; a.kind == Kind.INCOME -> "Income"; else -> "Not spending" } +
                    " · ${entry.evidence.size} record(s) · " + entry.evidence.map { it.source.name.lowercase().replace("_", " ") }.distinct().joinToString(", "), color = muted, style = MaterialTheme.typography.bodySmall)
                Text(java.time.Instant.ofEpochMilli(a.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss")) +
                    if (a.trip.isNotBlank()) " · ${a.trip}" else "", color = muted, style = MaterialTheme.typography.bodySmall)
                PaymentSummary(a)
                val attached=snapshot.receipts.filter { capture -> entry.evidence.any { ev -> ev.sourceId==capture.fingerprint && ev.source==capture.source } }
                if(attached.isNotEmpty()) {
                    attached.firstOrNull{it.location!=null}?.let{ReceiptCaptureMetadata(it)}
                    ReceiptGalleryButton(activity,attached,0,"View saved receipts (${attached.size})")
                }
                AuditTrail(entry,undo)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={ edit(entry) }) { Text("Edit log") }
                    if (a.status == Status.PENDING) OutlinedButton(onClick = { confirming = entry }) { Text("Confirm settled") }
                }
                }
                }
                HorizontalDivider(color=outline.copy(alpha=.65f))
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
    var peers by remember(revision) { mutableStateOf(if(activity.visualPreview) emptyList<VehicleBluetooth.Peer>() else runCatching { VehicleBluetooth.peers(activity) }.getOrDefault(emptyList())) }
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
    val measuredCount = trips.count { it.fuelMillilitres != null }
    val allMeasured = trips.isNotEmpty() && measuredCount == trips.size
    val totalDistance = trips.sumOf { it.distanceMetres }
    val totalFuel = trips.sumOf { it.fuelMillilitres ?: 0 }
    fun fmt(n: Double) = String.format(Locale.ENGLISH, "%.1f", n)
    FinSection("Vehicle & trips","LumaOS · journey expenses",Glyph.VEHICLE)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp,outline,RoundedCornerShape(20.dp))){
        HeroBackdrop(Modifier.matchParentSize(),cornerDp=20)
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            FinGlyph(Glyph.VEHICLE,cyan); Text("Distance logged",color=muted,style=MaterialTheme.typography.titleMedium)
        }
        FinAmount("${fmt(totalDistance / 1000.0)} km", MaterialTheme.typography.displayMedium,lime)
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
        if(trips.isNotEmpty()){
            Text("Measured fuel · $measuredCount of ${trips.size} journeys",color=muted,style=MaterialTheme.typography.bodySmall)
            FinProgress(measuredCount.toFloat()/trips.size,cyan,Modifier.semantics{
                contentDescription="$measuredCount of ${trips.size} journeys have recorded fuel"
            })
        }
        if (!allMeasured) Text("Full-log fuel and efficiency require a measurement for every journey.", color = muted,style=MaterialTheme.typography.bodySmall)
        }
    }
    TripEstimatePanel()
    Panel {
        Text("Completed journey sync", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Sync completed journeys over secure Bluetooth from a paired LumaOS device with a compatible exporter. Pair in Android settings first. Do not also import a journey recorded live.", color = muted)
        if (activity.visualPreview) Text("Bluetooth sync is disabled in the visual preview.",color=muted)
        else if (!activity.canBluetooth()) Button(onClick = { activity.requestBluetooth() }, modifier = Modifier.fillMaxWidth()) { Text("Allow nearby devices") }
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
