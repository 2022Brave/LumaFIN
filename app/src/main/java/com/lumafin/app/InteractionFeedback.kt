package com.lumafin.app

import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

internal object InteractionFeedback {
    private fun prefs(context:Context)=context.getSharedPreferences("interaction_feedback",Context.MODE_PRIVATE)
    fun haptics(context:Context)=prefs(context).getBoolean("haptics",true)
    fun sounds(context:Context)=prefs(context).getBoolean("sound",false)
    fun set(context:Context,haptic:Boolean,sound:Boolean){prefs(context).edit().putBoolean("haptics",haptic).putBoolean("sound",sound).apply()}
}
internal fun MainActivity.feedback(success:Boolean=false){
    val view=window.decorView
    if(InteractionFeedback.haptics(this))view.performHapticFeedback(
        if(success && android.os.Build.VERSION.SDK_INT>=30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    if(InteractionFeedback.sounds(this))view.playSoundEffect(SoundEffectConstants.CLICK)
}
@Composable internal fun FeedbackSettings(activity:MainActivity){
    var haptic by remember{mutableStateOf(InteractionFeedback.haptics(activity))}
    var sound by remember{mutableStateOf(InteractionFeedback.sounds(activity))}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("Haptic feedback",Modifier.weight(1f))
        Switch(haptic,{haptic=it;InteractionFeedback.set(activity,haptic,sound);activity.feedback()})
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("Interaction sounds",Modifier.weight(1f))
        Switch(sound,{sound=it;InteractionFeedback.set(activity,haptic,sound);activity.feedback()})
    }
    Text("Uses system feedback and sound settings. Background SMS capture stays silent.",color=muted,style=MaterialTheme.typography.bodySmall)
}

internal object CategoryModelPreference {
    private fun prefs(c:Context)=c.getSharedPreferences("local_category_model",Context.MODE_PRIVATE)
    fun enabled(c:Context)=prefs(c).getBoolean("enabled",false)
    fun set(c:Context,value:Boolean){prefs(c).edit().putBoolean("enabled",value).apply()}
}
@Composable internal fun CategoryModelSettings(activity:MainActivity){
    var enabled by remember{mutableStateOf(CategoryModelPreference.enabled(activity))}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Text("Local learned suggestions")
            Text("Optional small on-device classifier learns from your categorization. Suggestions require confirmation; no SMS or receipts are sent online.",color=muted,style=MaterialTheme.typography.bodySmall)
        }
        Switch(enabled,{enabled=it;CategoryModelPreference.set(activity,it);activity.feedback()})
    }
}
