package com.lumafin.app

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat

/** UI authentication, separate from Keystore encryption so opted-in background
 * payment capture can run while the UI is locked. No app-specific PIN or secret. */
internal class AppProtection(private val activity:ComponentActivity) {
    private val prefs=activity.getSharedPreferences("app_protection",Context.MODE_PRIVATE)
    private val keyguard=activity.getSystemService(KeyguardManager::class.java)
    var enabled by mutableStateOf(prefs.getBoolean("enabled",false))
        private set
    var unlocked by mutableStateOf(!enabled)
        private set
    var message by mutableStateOf("")
        private set
    var authenticating by mutableStateOf(false)
        private set
    private var pending: (() -> Unit)?=null
    private var signal:CancellationSignal?=null
    val deviceSecure get()=keyguard?.isDeviceSecure==true
    private val credential=activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        complete(result.resultCode==android.app.Activity.RESULT_OK,if(result.resultCode==android.app.Activity.RESULT_OK) "" else "Authentication cancelled.")
    }
    fun configureWindow(){
        if(enabled)activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    fun lock(){
        if(enabled)unlocked=false
    }
    fun unlock(){if(enabled&&!unlocked)authenticate{unlocked=true}}
    fun change(value:Boolean){
        if(value==enabled)return
        authenticate {
            enabled=value;unlocked=true
            prefs.edit().putBoolean("enabled",value).apply()
            configureWindow()
        }
    }
    private fun complete(success:Boolean,error:String){
        val action=pending;pending=null;signal=null;authenticating=false;message=error
        if(success)action?.invoke()
    }
    private fun authenticate(success:()->Unit){
        if(authenticating)return
        if(!deviceSecure){message="Set a secure Android screen lock, then try again.";return}
        authenticating=true;message="";pending=success
        try{
            if(Build.VERSION.SDK_INT>=30){
                val cancel=CancellationSignal();signal=cancel
                val prompt=BiometricPrompt.Builder(activity).setTitle("Unlock LumaFIN")
                    .setSubtitle("Use your fingerprint, face or device screen lock")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build()
                prompt.authenticate(cancel,ContextCompat.getMainExecutor(activity),object:BiometricPrompt.AuthenticationCallback(){
                    override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){complete(true,"")}
                    override fun onAuthenticationError(errorCode:Int,errString:CharSequence){complete(false,"Authentication not completed. Try again.")}
                    override fun onAuthenticationFailed(){message="Not recognized. Try again or use your device credential."}
                })
            }else{
                @Suppress("DEPRECATION")
                val intent=keyguard?.createConfirmDeviceCredentialIntent("Unlock LumaFIN","Confirm your Android screen lock")
                if(intent==null)complete(false,"Device credential unavailable.")else credential.launch(intent)
            }
        }catch(_:Exception){complete(false,"Authentication unavailable. Check your device screen lock.")}
    }
    fun destroy(){pending=null;signal?.cancel();signal=null}
}
