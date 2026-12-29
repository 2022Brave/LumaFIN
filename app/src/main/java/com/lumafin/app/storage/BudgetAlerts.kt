package com.lumafin.app.storage

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.lumafin.app.MainActivity
import com.lumafin.app.FinancialPreferences
import com.lumafin.app.ledger.MonthlyBudgets
import com.lumafin.app.ledger.ReceiptParser
import com.lumafin.app.ledger.Snapshot
import java.time.LocalDate

object BudgetAlerts {
    private const val CHANNEL="category-budgets"
    private fun prefs(context:Context)=context.getSharedPreferences("budget_alert_options",Context.MODE_PRIVATE)
    fun enabled(context:Context)=prefs(context).getBoolean("enabled",false)
    fun permitted(context:Context)=Build.VERSION.SDK_INT<33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
    fun setEnabled(context:Context,value:Boolean){prefs(context).edit().putBoolean("enabled",value).apply()}
    fun onChange(context:Context,before:Snapshot,after:Snapshot) {
        if(before.entries==after.entries&&before.categoryBudgets==after.categoryBudgets)return
        if(!enabled(context)||!permitted(context)||after.categoryBudgets.isEmpty())return
        val manager=context.getSystemService(NotificationManager::class.java)?:return
        if(!manager.areNotificationsEnabled())return
        val today=LocalDate.now()
        val cycle=FinancialPreferences.recurringCycle(context)
        val month=cycle.key(today)
        val prefs=prefs(context)
        val sent=prefs.getStringSet("sent:$month",emptySet()).orEmpty().toMutableSet()
        if(!cycle.isSalary)sent.addAll(prefs.getStringSet("sent:${java.time.YearMonth.from(today)}",emptySet()).orEmpty())
        val crossed=MonthlyBudgets.crossings(before,after,today,cycle=cycle).filter { p ->
            val key=ReceiptParser.fingerprint(("${p.budget.currency}:${p.budget.category}:${p.level}").toByteArray())
            if(key in sent) false else { sent.add(key); true }
        }
        if(crossed.isEmpty())return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Recurring spending alerts",NotificationManager.IMPORTANCE_DEFAULT).apply {
            lockscreenVisibility=Notification.VISIBILITY_PRIVATE
        })
        val open=PendingIntent.getActivity(context,705,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Never expose the category, spend or financial amount on the system lock screen.
        val notification=Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("LumaFIN budget alert").setContentText("A recurring spending limit needs attention. Open LumaFIN to review.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
        manager.notify(705,notification)
        val editor=prefs.edit().putStringSet("sent:$month",sent)
        prefs.all.keys.filter { it.startsWith("sent:") && it!="sent:$month" }.sortedDescending().drop(12).forEach { editor.remove(it) }
        editor.apply()
    }
}
