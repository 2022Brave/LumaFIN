package com.lumafin.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.compose.runtime.*

internal data class RenderPowerState(val saver:Boolean=false,val severeThermal:Boolean=false)

/** Foreground-only interaction preference. React to actual system restrictions
 * even in the middle of an animation; idle and background return to OS control. */
internal class RefreshControl(private val activity:Activity) {
    private val prefs=activity.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("interactive_refresh",true))
        private set
    var renderPower by mutableStateOf(RenderPowerState())
        private set
    private val handler=Handler(Looper.getMainLooper())
    private val power=activity.getSystemService(PowerManager::class.java)
    private var active=false
    private var receiverRegistered=false
    private var removeThermal:(()->Unit)?=null
    private var lastCheck:Long?=null
    private var lastInteraction=0L
    private var idleScheduled=false
    private data class RateCache(val id:Int,val width:Int,val height:Int,val at:Long,val rate:Float)
    private var cached:RateCache?=null
    private val reset=object:Runnable{
        override fun run(){
            val remaining=RefreshPolicy.remaining(SystemClock.elapsedRealtime(),lastInteraction)
            if(remaining>0&&enabled&&active)handler.postDelayed(this,remaining)
            else {idleScheduled=false;lastCheck=null;request(0f)}
        }
    }
    private val powerReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            if(intent?.action==PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)restrictionsChanged()
        }
    }
    @RequiresApi(29)
    private fun listenThermal(manager:PowerManager):()->Unit {
        val listener=PowerManager.OnThermalStatusChangedListener{restrictionsChanged()}
        manager.addThermalStatusListener(activity.mainExecutor,listener)
        return {manager.removeThermalStatusListener(listener)}
    }
    private fun samplePower(){
        val saver=power?.isPowerSaveMode==true
        val severe=Build.VERSION.SDK_INT>=29&&runCatching{(power?.currentThermalStatus?:0)>=PowerManager.THERMAL_STATUS_SEVERE}.getOrDefault(false)
        renderPower=RenderPowerState(saver,severe)
    }
    private fun restrictionsChanged(){
        if(!active)return
        samplePower()
        lastCheck=null
        if(RefreshPolicy.shouldHold(active,enabled,idleScheduled,SystemClock.elapsedRealtime(),lastInteraction)){
            applyRate()
        }else request(0f)
    }
    fun start(){
        if(active)return
        active=true;cached=null;samplePower()
        receiverRegistered=runCatching{
            ContextCompat.registerReceiver(activity,powerReceiver,IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        if(Build.VERSION.SDK_INT>=29)power?.let{manager->removeThermal=runCatching{listenThermal(manager)}.getOrNull()}
    }
    fun pause(){
        active=false
        if(receiverRegistered)runCatching{activity.unregisterReceiver(powerReceiver)}
        receiverRegistered=false
        removeThermal?.let{runCatching{it()}};removeThermal=null;cached=null
        stop()
    }
    @Suppress("DEPRECATION")
    private fun display()=if(Build.VERSION.SDK_INT>=30)activity.display else activity.windowManager.defaultDisplay
    fun maxRate():Float {
        val display=display()?:return 0f
        val mode=display.mode
        val now=SystemClock.elapsedRealtime()
        cached?.takeIf{it.id==display.displayId&&it.width==mode.physicalWidth&&it.height==mode.physicalHeight&&
            RefreshPolicy.cacheFresh(now,it.at)}?.let{return it.rate}
        val rate=display.supportedModes.filter{it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}
            .maxOfOrNull{it.refreshRate}?:mode.refreshRate
        cached=RateCache(display.displayId,mode.physicalWidth,mode.physicalHeight,now,rate)
        return rate
    }
    fun set(value:Boolean){
        enabled=value;prefs.edit().putBoolean("interactive_refresh",value).apply()
        stop();if(value)boost()
    }
    private fun request(rate:Float) {
        val params=activity.window.attributes
        if(params.preferredRefreshRate!=rate){params.preferredRefreshRate=rate;activity.window.attributes=params}
    }
    private fun applyRate(){
        val state=renderPower
        request(RefreshPolicy.rate(enabled&&active,state.saver,state.severeThermal,
            if(!enabled||!active||state.saver||state.severeThermal)0f else maxRate()))
    }
    fun boost(){
        if(!active)return
        val now=SystemClock.elapsedRealtime()
        lastInteraction=now
        if(RefreshPolicy.shouldCheck(now,lastCheck)){
            lastCheck=now
            // Keep a throttled fallback for devices that fail to deliver listeners.
            samplePower();applyRate()
        }
        if(enabled&&!idleScheduled){idleScheduled=true;handler.postDelayed(reset,RefreshPolicy.IDLE_MS)}
    }
    fun stop(){handler.removeCallbacks(reset);idleScheduled=false;lastCheck=null;request(0f)}
}
