package com.lumafin.app

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.*

/** Request high refresh only while interacting; throttle display/thermal
 * service lookups and use one idle callback instead of rescheduling per touch.
 * The OS retains final control; never force a physical display mode. */
internal class RefreshControl(private val activity:Activity) {
    private val prefs=activity.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("interactive_refresh",true))
        private set
    private val handler=Handler(Looper.getMainLooper())
    private val power=activity.getSystemService(PowerManager::class.java)
    private var lastCheck:Long?=null
    private var lastInteraction=0L
    private var idleScheduled=false
    private val reset=object:Runnable{
        override fun run(){
            val remaining=RefreshPolicy.remaining(SystemClock.elapsedRealtime(),lastInteraction)
            if(remaining>0&&enabled)handler.postDelayed(this,remaining)
            else {idleScheduled=false;lastCheck=null;request(0f)}
        }
    }
    @Suppress("DEPRECATION")
    private fun display()=if(Build.VERSION.SDK_INT>=30)activity.display else activity.windowManager.defaultDisplay
    fun maxRate():Float {
        val display=display()?:return 0f
        val mode=display.mode
        return display.supportedModes.filter{it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}
            .maxOfOrNull{it.refreshRate}?:mode.refreshRate
    }
    fun set(value:Boolean){
        enabled=value;prefs.edit().putBoolean("interactive_refresh",value).apply()
        stop();if(value)boost()
    }
    private fun request(rate:Float) {
        val params=activity.window.attributes
        if(params.preferredRefreshRate!=rate){params.preferredRefreshRate=rate;activity.window.attributes=params}
    }
    fun boost(){
        if(!enabled)return
        val now=SystemClock.elapsedRealtime()
        lastInteraction=now
        if(RefreshPolicy.shouldCheck(now,lastCheck)){
            lastCheck=now
            val saver=power?.isPowerSaveMode==true
            val thermal=Build.VERSION.SDK_INT>=29&&runCatching{(power?.currentThermalStatus?:0)>=PowerManager.THERMAL_STATUS_SEVERE}.getOrDefault(false)
            request(RefreshPolicy.rate(enabled,saver,thermal,if(saver||thermal)0f else maxRate()))
        }
        if(!idleScheduled){idleScheduled=true;handler.postDelayed(reset,RefreshPolicy.IDLE_MS)}
    }
    fun stop(){handler.removeCallbacks(reset);idleScheduled=false;lastCheck=null;request(0f)}
}
