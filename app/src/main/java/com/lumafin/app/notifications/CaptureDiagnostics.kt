package com.lumafin.app.notifications

import android.content.Context
import com.lumafin.app.ledger.AlertReason

/** Aggregate local operational counts only. Never persist sender, body,
 * notification ID, merchant, amount, account, location, or reference. */
data class SmsScanReport(val at:Long,val days:Int,val rows:Int,val approved:Int,val reasons:Map<AlertReason,Int>,val changed:Int,val capped:Boolean,val failed:Boolean,val scope:String="",val manual:Boolean=false)
data class NotificationCaptureReport(val at:Long,val inspected:Long,val recognized:Long,val stored:Long,val duplicate:Long,val errors:Long,val overflow:Long)
object CaptureDiagnostics {
    private val lock=Any()
    private fun prefs(c:Context)=c.getSharedPreferences("capture_diagnostics_v1",Context.MODE_PRIVATE)
    fun recordSms(c:Context,report:SmsScanReport)=synchronized(lock){
        val prefix=if(report.manual)"manual_" else "sms_"
        val p=prefs(c).edit().putLong(prefix+"at",report.at).putInt(prefix+"days",report.days).putInt(prefix+"rows",report.rows)
            .putInt(prefix+"approved",report.approved).putInt(prefix+"changed",report.changed).putBoolean(prefix+"capped",report.capped)
            .putBoolean(prefix+"failed",report.failed).putString(prefix+"scope",report.scope)
        AlertReason.entries.forEach{p.putInt(prefix+it.name,report.reasons[it]?:0)}
        p.apply()
    }
    fun sms(c:Context,manual:Boolean=false):SmsScanReport?=synchronized(lock){
        val p=prefs(c);val prefix=if(manual)"manual_" else "sms_";val at=p.getLong(prefix+"at",0)
        if(at<=0)null else SmsScanReport(at,p.getInt(prefix+"days",0),p.getInt(prefix+"rows",0),p.getInt(prefix+"approved",0),
            AlertReason.entries.associateWith{p.getInt(prefix+it.name,0)},p.getInt(prefix+"changed",0),p.getBoolean(prefix+"capped",false),
            p.getBoolean(prefix+"failed",false),p.getString(prefix+"scope","").orEmpty(),manual)
    }
    fun notification(c:Context,event:String)=synchronized(lock){
        require(event in setOf("inspected","recognized","stored","duplicate","errors","overflow"))
        val p=prefs(c);val key="notice_"+event
        p.edit().putLong("notice_at",System.currentTimeMillis()).putLong(key,p.getLong(key,0).coerceAtMost(Long.MAX_VALUE-1)+1).apply()
    }
    fun notifications(c:Context):NotificationCaptureReport=synchronized(lock){
        val p=prefs(c)
        NotificationCaptureReport(p.getLong("notice_at",0),p.getLong("notice_inspected",0),p.getLong("notice_recognized",0),
            p.getLong("notice_stored",0),p.getLong("notice_duplicate",0),p.getLong("notice_errors",0),p.getLong("notice_overflow",0))
    }
    fun clear(c:Context)=synchronized(lock){prefs(c).edit().clear().apply()}
}
