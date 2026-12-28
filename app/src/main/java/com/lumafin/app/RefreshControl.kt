package com.lumafin.app

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.*

/** Request the largest refresh rate advertised at the current physical
 * resolution only during interaction. Never force a display mode/resolution;
 * the OS retains battery, thermal, accessibility and user-policy control. */
internal class RefreshControl(private val activity:Activity) {
    private val prefs=activity.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("interactive_refresh",true))
        private set
    private val handler=Handler(Looper.getMainLooper())
    private val reset=Runnable{request(0f)}
    @Suppress("DEPRECATION")
    private fun display()=if(Build.VERSION.SDK_INT>=30)activity.display else activity.windowManager.defaultDisplay
    fun maxRate():Float {
        val display=display()?:return 0f
        val mode=display.mode
        return display.supportedModes.filter{it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}
            .maxOfOrNull{it.refreshRate}?:mode.refreshRate
    }
    fun set(value:Boolean){enabled=value;prefs.edit().putBoolean("interactive_refresh",value).apply();if(value)boost()else stop()}
    private fun request(rate:Float) {
        val params=activity.window.attributes
        if(params.preferredRefreshRate!=rate){params.preferredRefreshRate=rate;activity.window.attributes=params}
    }
    fun boost(){
        if(!enabled||activity.getSystemService(PowerManager::class.java)?.isPowerSaveMode==true)return
        val rate=maxRate()
        if(rate<=0f)return
        request(rate)
        handler.removeCallbacks(reset);handler.postDelayed(reset,1800)
    }
    fun stop(){handler.removeCallbacks(reset);request(0f)}
}
