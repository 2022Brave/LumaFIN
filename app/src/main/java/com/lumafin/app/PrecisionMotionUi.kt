package com.lumafin.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Non-financial fixture for quick repeated, interrupted, upward/downward animations. */
@Composable internal fun PrecisionMotionPreview(){
    var target by remember{mutableIntStateOf(0)}
    val samples=listOf("₹1,299.00","₹1,300.00","₹1,299.00","₹1,999.00","₹2,000.00")
    val barTarget=listOf(.23f,.46f,.30f,.74f,.92f)
    val amount=samples[target]
    val fraction=animateFloatAsState(barTarget[target],FinMotion.chart(),label="Precision preview progress")
    val tint=animateColorAsState(if(target%2==0)lime else cyan,FinMotion.change(),label="Precision preview tint")
    Panel{
        Text("Precision motion",style=MaterialTheme.typography.titleLarge)
        Text("Try rapid taps in either direction. Sample values only.",color=muted,style=MaterialTheme.typography.bodySmall)
        FinAmount(amount,MaterialTheme.typography.headlineLarge,sampleRolling=true)
        PrecisionBar(fraction,tint,Modifier.fillMaxWidth().height(40.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={target=(target+samples.size-1)%samples.size},modifier=Modifier.weight(1f)){Text("Previous")}
            FinAction(onClick={target=(target+1)%samples.size},modifier=Modifier.weight(1f)){Text("Next")}
        }
        Text("Digits share one direction across carries; chart shapes settle without changing recorded money. Android animator settings remain respected.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}
