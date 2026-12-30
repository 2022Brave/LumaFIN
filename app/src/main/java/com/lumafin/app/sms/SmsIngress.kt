package com.lumafin.app.sms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import com.lumafin.app.ledger.SmsIntelligence
import com.lumafin.app.ledger.SmsSignals
import com.lumafin.app.ledger.SmsFinancialBook
import com.lumafin.app.ledger.BankSms
import com.lumafin.app.ledger.AlertReason
import com.lumafin.app.notifications.CaptureDiagnostics
import com.lumafin.app.notifications.SmsScanReport
import com.lumafin.app.ledger.Evidence
import com.lumafin.app.ledger.Ledger
import com.lumafin.app.storage.SecureStore
import com.lumafin.app.ledger.DateRange
import com.lumafin.app.ledger.ReportPeriods
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

data class SmsSettings(val enabled: Boolean, val approved: Set<String>, val detectBanks: Boolean = false)
object SmsIngress {
    private val scanning = AtomicBoolean(false)
    private val pendingLiveScan=AtomicBoolean(false)
    private val registered = CopyOnWriteArraySet<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val DAY = 86_400_000L
    private const val ROW_LIMIT = 3000
    fun settings(context: Context): SmsSettings {
        val p = context.getSharedPreferences("sms_options", Context.MODE_PRIVATE)
        return SmsSettings(p.getBoolean("enabled", false), BankSms.approvedSenders(p.getString("approved", "").orEmpty()), p.getBoolean("detect_banks",false))
    }
    fun configure(context: Context, enabled: Boolean, senders: String, detectBanks:Boolean = settings(context).detectBanks) {
        context.getSharedPreferences("sms_options", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled).putBoolean("detect_banks",detectBanks)
            .putString("approved", BankSms.approvedSenders(senders).joinToString(","))
            .apply()
    }
    fun canRead(context: Context) = context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    fun canReceive(context: Context) = context.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    fun addListener(listener: () -> Unit) { registered.add(listener) }
    fun removeListener(listener: () -> Unit) { registered.remove(listener) }

    /** Both live notifications and history import read the same SMS-provider rows.
     * The provider may write a row shortly after the system broadcast; app resume
     * catches up missed signals. No PDU/raw message is persisted or logged. */
    fun scan(context: Context, days: Int, deferMillis: Long = 0, completed: (String) -> Unit = {}, finished: () -> Unit = {}, liveSignal:Boolean=false, range:DateRange?=null) {
        val app = context.applicationContext
        if (!settings(app).enabled || !canRead(app)) {
            main.post { completed("SMS access is disabled or unavailable.") }; finished(); return
        }
        if (!scanning.compareAndSet(false, true)) {
            if(liveSignal){pendingLiveScan.set(true);if(!scanning.get()&&pendingLiveScan.getAndSet(false))scan(app,2,800,liveSignal=true)}
            main.post { completed("An SMS scan is already running.") }; finished(); return
        }
        val scope=range?.let{"${it.start} – ${it.end}"} ?: "Rolling ${days.coerceIn(1,90)} days"
        Thread {
            try {
                if (deferMillis > 0) Thread.sleep(deferMillis)
                val prefs = settings(app)
                if (!prefs.enabled || (prefs.approved.isEmpty() && !prefs.detectBanks) || !canRead(app)) {
                    main.post { completed("Add approved bank sender IDs and enable SMS access.") }
                    return@Thread
                }
                val rows = ArrayList<Evidence>()
                val signals = ArrayList<SmsSignals>()
                val now=System.currentTimeMillis()
                val bounds=range?.let{ReportPeriods.bounds(it)} ?: (now-days.coerceIn(1,90)*DAY to now+1)
                val since=bounds.first
                val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY)
                val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ?"
                val args = arrayOf(since.toString(),bounds.second.toString())
                var matched = 0
                var inspected = 0
                var truncated = false
                val reasons=mutableMapOf<AlertReason,Int>()
                val cursor = app.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, projection, selection, args, "${Telephony.Sms.DATE} DESC")
                    ?: error("Inbox unavailable")
                cursor.use {
                    while (it.moveToNext()) {
                        if (range==null && inspected >= ROW_LIMIT) { truncated = true; break }
                        inspected++
                        val providerId = it.getLong(0)
                        val sender = it.getString(1).orEmpty()
                        val receivedAt = it.getLong(2)
                        if(!BankSms.senderAllowed(sender,prefs.approved,prefs.detectBanks)) { reasons[AlertReason.UNAPPROVED]=(reasons[AlertReason.UNAPPROVED]?:0)+1;continue }
                        matched++
                        val body = it.getString(3).orEmpty()
                        val assessment=BankSms.assess(sender, body, "inbox:$providerId:$receivedAt", receivedAt,
                            prefs.approved + sender.trim().uppercase(java.util.Locale.ROOT))
                        reasons[assessment.reason]=(reasons[assessment.reason]?:0)+1
                        assessment.evidence?.let(rows::add)
                        val signal=SmsIntelligence.observations(sender,body,"inbox:$providerId:$receivedAt",receivedAt,assessment)
                        if(signal.accounts.isNotEmpty()||signal.bills.isNotEmpty()||signal.unresolved!=null)signals.add(signal)
                    }
                }
                // Respect settings/permission changes made during a scan.
                val current = settings(app)
                if (!current.enabled || current != prefs || !canRead(app)) {
                    main.post { completed("SMS settings changed; no alerts imported.") }; return@Thread
                }
                var added = 0
                var review = 0
                var linked = 0
                var updated = false
                val secure = SecureStore(app)
                secure.transact { latest ->
                    val dismissedUnread=latest.unreadPayments.filter{it.dismissed}.map{it.sourceId}.toHashSet()
                    val eligible=rows.filterNot{it.sourceId in dismissedUnread}
                    val paymentResult=Ledger.captureAlerts(latest, eligible.sortedBy { it.epochMillis })
                    val observed=SmsFinancialBook.capture(paymentResult.snapshot,signals,eligible.map{it.sourceId}.toSet())
                    paymentResult.copy(snapshot=observed).also {
                        val oldEntries=latest.entries.associateBy{entry->entry.id}
                        val oldReviews=latest.reviews.map{review->review.id}.toSet()
                        added=it.snapshot.entries.count{entry->entry.id !in oldEntries}
                        review=it.snapshot.reviews.count{item->item.id !in oldReviews}
                        linked=it.snapshot.entries.sumOf{entry->
                            val previous=oldEntries[entry.id]
                            if(previous==null)0 else entry.evidence.count{ev->previous.evidence.none{old->old.key==ev.key}}
                        }
                        updated=it.snapshot!=latest
                    }
                }
                CaptureDiagnostics.recordSms(app,SmsScanReport(System.currentTimeMillis(),(range?.days?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?:days.coerceIn(1,90)),inspected,matched,reasons,added+review+linked,truncated,false,scope,range!=null))
                val summary = "$scope: $added new logs · $review new review items · $linked linked alerts · $matched approved SMS · ${rows.size} recognized · ${signals.count{it.accounts.isNotEmpty()||it.bills.isNotEmpty()}} account/bill messages." +
                    if (truncated) " Scan capped at $ROW_LIMIT recent inbox rows." else ""
                main.post {
                    if (updated) registered.forEach { it() }
                    completed(summary)
                }
            } catch (_: Exception) {
                CaptureDiagnostics.recordSms(app,SmsScanReport(System.currentTimeMillis(),(range?.days?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()?:days.coerceIn(1,90)),0,0,emptyMap(),0,false,true,scope,range!=null))
                // Never put SMS bodies, account details, or exception payloads in logs.
                main.post { completed("SMS scan could not complete. Check permission and secure storage.") }
            } finally {
                scanning.set(false)
                finished()
                if(pendingLiveScan.getAndSet(false))scan(app,2,800,liveSignal=true)
            }
        }.start()
    }
}

class SmsSignalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION ||
            !SmsIngress.settings(context).enabled || !SmsIngress.canRead(context)) return
        val pending = goAsync()
        SmsIngress.scan(context, days = 2, deferMillis = 800, finished = { pending.finish() },liveSignal=true)
    }
}
