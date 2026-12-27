package com.lumastats.app.sms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import com.lumastats.app.ledger.BankSms
import com.lumastats.app.ledger.Evidence
import com.lumastats.app.ledger.Ledger
import com.lumastats.app.ledger.Outcome
import com.lumastats.app.ledger.Result
import com.lumastats.app.storage.SecureStore
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

data class SmsSettings(val enabled: Boolean, val approved: Set<String>)
object SmsIngress {
    private val scanning = AtomicBoolean(false)
    private val registered = CopyOnWriteArraySet<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private const val DAY = 86_400_000L
    private const val ROW_LIMIT = 1000
    fun settings(context: Context): SmsSettings {
        val p = context.getSharedPreferences("sms_options", Context.MODE_PRIVATE)
        return SmsSettings(p.getBoolean("enabled", false), BankSms.approvedSenders(p.getString("approved", "").orEmpty()))
    }
    fun configure(context: Context, enabled: Boolean, senders: String) {
        context.getSharedPreferences("sms_options", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled)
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
    fun scan(context: Context, days: Int, deferMillis: Long = 0, completed: (String) -> Unit = {}, finished: () -> Unit = {}) {
        val app = context.applicationContext
        if (!settings(app).enabled || !canRead(app)) {
            main.post { completed("SMS access is disabled or unavailable.") }; finished(); return
        }
        if (!scanning.compareAndSet(false, true)) {
            main.post { completed("An SMS scan is already running.") }; finished(); return
        }
        Thread {
            try {
                if (deferMillis > 0) Thread.sleep(deferMillis)
                val prefs = settings(app)
                if (!prefs.enabled || prefs.approved.isEmpty() || !canRead(app)) {
                    main.post { completed("Add approved bank sender IDs and enable SMS access.") }
                    return@Thread
                }
                val rows = ArrayList<Evidence>()
                val since = System.currentTimeMillis() - days.coerceIn(1, 90) * DAY
                val senderList = prefs.approved.sorted()
                val marks = senderList.joinToString(",") { "?" }
                val projection = arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY)
                val selection = "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.ADDRESS} IN ($marks)"
                val args = (listOf(since.toString()) + senderList).toTypedArray()
                var inspected = 0
                var truncated = false
                val cursor = app.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, projection, selection, args, "${Telephony.Sms.DATE} DESC")
                    ?: error("Inbox unavailable")
                cursor.use {
                    while (it.moveToNext()) {
                        if (inspected++ >= ROW_LIMIT) { truncated = true; break }
                        val providerId = it.getLong(0)
                        val sender = it.getString(1).orEmpty()
                        val receivedAt = it.getLong(2)
                        val body = it.getString(3).orEmpty()
                        BankSms.candidate(sender, body, "inbox:$providerId:$receivedAt", receivedAt, prefs.approved)
                            ?.let(rows::add)
                    }
                }
                // Respect settings/permission changes made during a scan.
                val current = settings(app)
                if (!current.enabled || current.approved != prefs.approved || !canRead(app)) {
                    main.post { completed("SMS settings changed; no alerts imported.") }; return@Thread
                }
                var added = 0
                val secure = SecureStore(app)
                secure.transact { latest ->
                    var next = latest
                    for (row in rows.sortedBy { it.epochMillis }) {
                        val r = Ledger.queueSms(next, row)
                        next = r.snapshot
                        if (r.outcome == Outcome.REVIEW) added++
                    }
                    Result(next, if (added > 0) Outcome.REVIEW else Outcome.DUPLICATE, "SMS scan")
                }
                val summary = "$added new payment alert(s) awaiting review." +
                    if (truncated) " Scan capped at $ROW_LIMIT recent matching SMS rows." else ""
                main.post {
                    if (added > 0) registered.forEach { it() }
                    completed(summary)
                }
            } catch (_: Exception) {
                // Never put SMS bodies, account details, or exception payloads in logs.
                main.post { completed("SMS scan could not complete. Check permission and secure storage.") }
            } finally {
                scanning.set(false)
                finished()
            }
        }.start()
    }
}

class SmsSignalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION ||
            !SmsIngress.settings(context).enabled || !SmsIngress.canRead(context)) return
        val pending = goAsync()
        SmsIngress.scan(context, days = 2, deferMillis = 800, finished = { pending.finish() })
    }
}
