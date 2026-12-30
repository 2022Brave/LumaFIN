package com.lumafin.app.notifications

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import com.lumafin.app.MainActivity
import com.lumafin.app.ledger.Ledger
import com.lumafin.app.ledger.BillState
import com.lumafin.app.storage.SecureStore
import java.time.*

object ReminderSchedule {
    fun next(now:Long,hour:Int,minute:Int,zone:ZoneId):Long {
        val local=Instant.ofEpochMilli(now).atZone(zone)
        val today=local.toLocalDate().atTime(hour,minute).atZone(zone)
        return (if(today.toInstant().isAfter(local.toInstant()))today else local.toLocalDate().plusDays(1).atTime(hour,minute).atZone(zone)).toInstant().toEpochMilli()
    }
}
object SortReminders {
    const val OPEN_FINANCE="com.lumafin.app.OPEN_FINANCE"
    const val OPEN_REVIEW="com.lumafin.app.OPEN_REVIEW"
    const val ALARM="com.lumafin.app.SORT_REMINDER"
    private const val CHANNEL="evening_sort"
    private fun prefs(c:Context)=c.getSharedPreferences("sort_reminders",Context.MODE_PRIVATE)
    fun enabled(c:Context)=prefs(c).getBoolean("enabled",false)
    fun hour(c:Context)=prefs(c).getInt("hour",20).coerceIn(0,23)
    fun minute(c:Context)=prefs(c).getInt("minute",0).coerceIn(0,59)
    fun permitted(c:Context)= (Build.VERSION.SDK_INT<33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        c.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled()==true
    private fun intent(c:Context,flags:Int)=PendingIntent.getBroadcast(c,151,Intent(c,SortReminderReceiver::class.java).setAction(ALARM),flags or PendingIntent.FLAG_IMMUTABLE)
    fun configure(c:Context,on:Boolean,h:Int,m:Int){
        prefs(c).edit().putBoolean("enabled",on).putInt("hour",h.coerceIn(0,23)).putInt("minute",m.coerceIn(0,59)).apply()
        schedule(c)
        if(!on)c.getSystemService(NotificationManager::class.java)?.let{it.cancel(151);it.cancel(153)}
    }
    fun ensure(c:Context){if(enabled(c)&&intent(c,PendingIntent.FLAG_NO_CREATE)==null)schedule(c)}
    fun schedule(c:Context){
        val alarms=c.getSystemService(AlarmManager::class.java)?:return
        val pending=intent(c,PendingIntent.FLAG_UPDATE_CURRENT)?:return
        alarms.cancel(pending)
        if(!enabled(c)){pending.cancel();return}
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,ReminderSchedule.next(System.currentTimeMillis(),hour(c),minute(c),ZoneId.systemDefault()),pending)
    }
    fun notifyIfNeeded(c:Context){
        if(!enabled(c)||!permitted(c))return
        val current=ZonedDateTime.now()
        val day=current.toLocalDate().toString()
        val scheduled=current.toLocalDate().atTime(hour(c),minute(c)).atZone(current.zone)
        // A very late alarm must not surprise the user the following morning.
        val late=Duration.between(scheduled,current).toMinutes()
        if(late !in 0L..240L || prefs(c).getString("notified_day","")==day)return
        val ledger=SecureStore(c).load()
        val needsReview=ledger.reviews.isNotEmpty()||ledger.entries.any{Ledger.needsSorting(it.canonical)}||Ledger.unresolvedReceipts(ledger).isNotEmpty()
        val dueSoon=ledger.billObservations.any{it.state==BillState.OPEN && it.due in current.toLocalDate().minusDays(7)..current.toLocalDate().plusDays(3)}
        if(!needsReview&&!dueSoon)return
        val manager=c.getSystemService(NotificationManager::class.java)?:return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Evening expense sorting",NotificationManager.IMPORTANCE_DEFAULT))
        if(needsReview){
            val open=PendingIntent.getActivity(c,152,Intent(c,MainActivity::class.java).setAction(OPEN_REVIEW).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(151,Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("Time to sort expenses").setContentText("Open LumaFIN to review your captured payments.")
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
        }
        if(dueSoon){
            val channel="bill_due"
            manager.createNotificationChannel(NotificationChannel(channel,"Upcoming payments",NotificationManager.IMPORTANCE_DEFAULT))
            val open=PendingIntent.getActivity(c,154,Intent(c,MainActivity::class.java).setAction(OPEN_FINANCE).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(153,Notification.Builder(c,channel).setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("Payment reminder").setContentText("Open LumaFIN to review upcoming or recently overdue bills.")
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build())
        }
        prefs(c).edit().putString("notified_day",day).apply()
    }
}
class SortReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val action=intent.action
        if(action !in setOf(SortReminders.ALARM,Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED))return
        SortReminders.schedule(context)
        if(action!=SortReminders.ALARM)return
        val result=goAsync()
        Thread{try{runCatching{SortReminders.notifyIfNeeded(context.applicationContext)}}finally{result.finish()}}.start()
    }
}
