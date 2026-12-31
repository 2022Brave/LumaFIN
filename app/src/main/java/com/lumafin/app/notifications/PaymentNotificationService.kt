package com.lumafin.app.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.lumafin.app.ledger.Ledger
import com.lumafin.app.ledger.PaymentNotification
import com.lumafin.app.ledger.SmsFinancialBook
import com.lumafin.app.ledger.SmsSignals
import com.lumafin.app.ledger.Result
import com.lumafin.app.ledger.Outcome
import com.lumafin.app.storage.SecureStore
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

data class PaymentNotificationSettings(val enabled: Boolean, val packages: Set<String>)
object PaymentNotifications {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val worker = ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS, ArrayBlockingQueue(100), ThreadPoolExecutor.AbortPolicy())
    fun settings(context: Context): PaymentNotificationSettings {
        val p = context.getSharedPreferences("payment_notifications", Context.MODE_PRIVATE)
        return PaymentNotificationSettings(p.getBoolean("enabled", false), PaymentNotification.approvedPackages(p.getString("packages", "").orEmpty()))
    }
    fun configure(context: Context, enabled: Boolean, packages: String) {
        context.getSharedPreferences("payment_notifications", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled).putString("packages", PaymentNotification.approvedPackages(packages).joinToString(",")).apply()
    }
    fun granted(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 27) {
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, PaymentNotificationService::class.java)) == true
    } else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    fun received(context: Context, sbn: StatusBarNotification) {
        val app = context.applicationContext
        val current = settings(app)
        // Never inspect notification extras for non-approved packages or before opt-in.
        if (!current.enabled || sbn.packageName !in current.packages || !granted(app)) return
        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.length > 2000 || body.length > 6000) return
        val pkg = sbn.packageName
        val key=sbn.key;val posted=sbn.postTime
        try{worker.execute {
            val latest = settings(app)
            if (!latest.enabled || pkg !in latest.packages || !granted(app)) return@execute
            CaptureDiagnostics.notification(app,"inspected")
            runCatching {
                val assessment=PaymentNotification.assess(pkg,title,body,key,posted,latest.packages)
                val event=assessment.event
                val unresolved=assessment.unresolved
                if(event==null&&unresolved==null)return@execute
                if(event!=null)CaptureDiagnostics.notification(app,"recognized")
                val result=SecureStore(app).transact { before->
                    val sourceId=event?.sourceId?:requireNotNull(unresolved).sourceId
                    if(before.unreadPayments.any{it.sourceId==sourceId&&it.dismissed})
                        Result(before,Outcome.DUPLICATE,"Payment alert dismissed")
                    else if(event!=null){
                        val captured=Ledger.captureAlerts(before,listOf(event))
                        captured.copy(snapshot=SmsFinancialBook.capture(captured.snapshot,emptyList(),setOf(sourceId)))
                    }else{
                        val after=SmsFinancialBook.capture(before,listOf(SmsSignals(unresolved=unresolved)),emptySet())
                        Result(after,if(after==before)Outcome.DUPLICATE else Outcome.REVIEW,"Payment alert needs verification")
                    }
                }
                if (result.outcome != com.lumafin.app.ledger.Outcome.DUPLICATE) {
                    CaptureDiagnostics.notification(app,"stored")
                    main.post { listeners.forEach { it() } }
                }else CaptureDiagnostics.notification(app,"duplicate")
            }.onFailure{CaptureDiagnostics.notification(app,"errors")}
            // Never log raw notification content, IDs, or exceptions containing them.
        }}catch(_:java.util.concurrent.RejectedExecutionException){CaptureDiagnostics.notification(app,"overflow")}
    }
}
class PaymentNotificationService : NotificationListenerService() {
    override fun onListenerConnected(){
        super.onListenerConnected()
        // Android only exposes notifications still active. The source fingerprint
        // makes reconnection delivery idempotent, not a complete historical import.
        runCatching{activeNotifications.orEmpty().sortedByDescending{it.postTime}.take(100).forEach{
            PaymentNotifications.received(this,it)
        }}
    }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { PaymentNotifications.received(this, sbn) }
    }
}
