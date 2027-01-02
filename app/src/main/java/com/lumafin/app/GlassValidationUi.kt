package com.lumafin.app

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale

/** Synthetic scene: no receipts, balances, transactions, camera or screen capture.
 * Same scene workload for both runs. All per-frame state is read only in drawing. */
@Composable internal fun GlassValidationPanel(activity:MainActivity){
    val benchmark=activity.frameBenchmark
    Panel{
        Text("Glass & refresh validation",style=MaterialTheme.typography.titleLarge)
        Text("Run a matched flat/refraction comparison in a dedicated synthetic scene. No financial data is sampled.",color=muted,style=MaterialTheme.typography.bodyMedium)
        FinAction(onClick={activity.glassLabOpen=true},enabled=!benchmark.running&&!benchmark.pairActive,modifier=Modifier.fillMaxWidth()){Text("Open glass test")}
        if(benchmark.flatResult!=null||benchmark.glassResult!=null)Text("Completed measurements available in the test screen.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}

/** Same activity window, not a Dialog (which would measure the wrong window).
 * Results remain in the activity when leaving; no automatic/background restart. */
@Composable internal fun GlassValidationScreen(activity:MainActivity){
    val benchmark=activity.frameBenchmark
    val view=LocalView.current
    var size by remember{mutableStateOf(IntSize.Zero)}
    var sceneVisible by remember{mutableStateOf(false)}
    var support by remember{mutableStateOf(glassSupport(activity,view.isHardwareAccelerated))}
    var glassPreview by remember{mutableStateOf(true)}
    var sustained by remember{mutableStateOf(false)}
    var copied by remember{mutableStateOf(false)}
    val labRunning=(benchmark.running||benchmark.pairActive)&&benchmark.workload!=FrameWorkload.MANUAL
    val busy=benchmark.running||benchmark.pairActive
    val phase=remember{mutableFloatStateOf(.35f)}
    LaunchedEffect(view){
        while(true){support=glassSupport(activity,view.isHardwareAccelerated);delay(1000)}
    }
    val effect=remember(size,support){
        if(support==GlassSupport.READY&&Build.VERSION.SDK_INT>=33&&size.width>0&&size.height>0)
            runCatching{refraction(size,GlassRegion.TEST_PANE)}.getOrNull() else null
    }
    val actualSupport=when{
        support!=GlassSupport.READY->support
        size.width<=0||size.height<=0->GlassSupport.PREPARING
        effect==null->GlassSupport.FAILED
        else->GlassSupport.READY
    }
    val usingGlass=if(labRunning)benchmark.workload==FrameWorkload.GLASS else glassPreview
    LaunchedEffect(labRunning,benchmark.workload,actualSupport,size,sceneVisible){
        if(labRunning&&(!sceneVisible||!benchmark.matchesScene(size.width,size.height)||benchmark.workload==FrameWorkload.GLASS&&actualSupport!=GlassSupport.READY)){
            benchmark.stop(false)
        }
    }
    LaunchedEffect(labRunning,benchmark.workload){
        if(labRunning){
            var first:Long?=null
            while(true){
                withFrameNanos{frame->
                    if(first==null)first=frame
                    phase.floatValue=((frame-(first?:frame))%2_600_000_000L)/2_600_000_000f
                    benchmark.recordSceneFrame(frame)
                }
            }
        }else phase.floatValue=.35f
    }
    DisposableEffect(benchmark){
        onDispose{if((benchmark.running||benchmark.pairActive)&&benchmark.workload!=FrameWorkload.MANUAL)benchmark.stop(false)}
    }
    Surface(Modifier.fillMaxSize(),color=background){
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("Glass test",style=MaterialTheme.typography.headlineSmall,modifier=Modifier.weight(1f))
            TextButton(onClick={benchmark.stop(false);activity.glassLabOpen=false}){Text("Close")}
        }
        Text("Compare the same synthetic grid with and without refraction. Stay on this screen until the test finishes.",color=muted,style=MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Preview refraction",Modifier.weight(1f))
            Switch(checked=glassPreview,onCheckedChange={glassPreview=it},enabled=!busy)
        }
        Text("Shader: ${actualSupport.label}"+if(usingGlass&&effect!=null)" · attached to reference scene" else "",color=if(usingGlass&&effect!=null)lime else muted,style=MaterialTheme.typography.bodySmall)
        BoxWithConstraints(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(18.dp)).onSizeChanged{size=it}
            .onGloballyPositioned{coords->
                val bounds=coords.boundsInWindow()
                sceneVisible=coords.size.width>0&&coords.size.height>0&&bounds.width>=coords.size.width*.9f&&bounds.height>=coords.size.height*.8f
            }){
            Canvas(Modifier.matchParentSize().then(if(usingGlass&&effect!=null)Modifier.graphicsLayer{renderEffect=effect} else Modifier)){
                drawRect(Brush.linearGradient(listOf(Color(0xFF152838),Color(0xFF163B40),Color(0xFF281F35))))
                val gap=22.dp.toPx()
                val shift=phase.floatValue*gap
                for(i in -1..(this.size.width/gap).toInt()+1){
                    val x=i*gap+shift
                    drawLine(Color(0xFF71E7DA),Offset(x,0f),Offset(x,this.size.height),1.2.dp.toPx())
                }
                for(i in 0..(this.size.height/gap).toInt()){
                    val y=i*gap
                    drawLine(Color(0xFFC7DEDC).copy(alpha=.47f),Offset(0f,y),Offset(this.size.width,y),1.dp.toPx())
                }
                drawLine(Color(0xFFFFCB75),Offset(0f,this.size.height*.87f),Offset(this.size.width,this.size.height*.13f),5.dp.toPx())
                drawCircle(Color(0xFFE3A6FF),radius=18.dp.toPx(),center=Offset(this.size.width*(.12f+.76f*phase.floatValue),this.size.height*.42f))
            }
            Box(Modifier.align(Alignment.Center).width(maxWidth*.68f).height(maxHeight*.68f)
                .border(1.dp,Color.White.copy(alpha=.78f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){
                // This label is not part of the sampled layer.
                Surface(color=Color(0xFF172027).copy(alpha=.90f),shape=RoundedCornerShape(9.dp)){
                    Text(if(usingGlass&&effect!=null)"Refractive pane" else "Flat pane",color=Color.White,modifier=Modifier.padding(8.dp),style=MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(if(sustained)"45-second sustained run" else "15-second quick run",Modifier.weight(1f))
            Switch(checked=sustained,onCheckedChange={sustained=it},enabled=!busy)
        }
        Button(onClick={copied=false;benchmark.startPair(if(sustained)45 else 15,size.width,size.height)},
            enabled=!busy&&sceneVisible&&effect!=null&&actualSupport==GlassSupport.READY,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
            Text(if(sustained)"Compare flat + glass · 94 s" else "Compare flat + glass · 34 s")
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={copied=false;glassPreview=false;benchmark.start(if(sustained)45 else 15,FrameWorkload.FLAT,size.width,size.height)},
                enabled=!busy&&sceneVisible&&size.width>0&&size.height>0,modifier=Modifier.weight(1f)){Text("Test flat")}
            Button(onClick={copied=false;glassPreview=true;benchmark.start(if(sustained)45 else 15,FrameWorkload.GLASS,size.width,size.height)},
                enabled=!busy&&sceneVisible&&effect!=null&&actualSupport==GlassSupport.READY,modifier=Modifier.weight(1f)){Text("Test glass")}
        }
        if(!sceneVisible)Text("Scroll until the reference scene is visible to start a test.",color=muted,style=MaterialTheme.typography.bodySmall)
        if(benchmark.workload!=FrameWorkload.MANUAL&&benchmark.status.isNotBlank())Text(benchmark.status,color=cyan)
        if(labRunning){
            TextButton(onClick={benchmark.stop(false)}){Text(if(benchmark.pairActive)"Cancel comparison" else "Cancel run")}
        }
        listOfNotNull(benchmark.flatResult,benchmark.glassResult).forEach{r->
            HorizontalDivider()
            Text(r.workload.label+" · ${r.requestedSeconds}s",style=MaterialTheme.typography.titleMedium)
            Text(String.format(Locale.US,"p95 render %.2f ms · %d/%d on deadline",r.p95,r.frames-r.missed,r.frames),style=MaterialTheme.typography.bodySmall)
            r.cadence?.let{c->Text(String.format(Locale.US,"Frame-clock %.1f callbacks/s · p95 interval %.2f ms",c.callbacksPerSecond,c.p95Ms),color=muted,style=MaterialTheme.typography.bodySmall)}
            Text(String.format(Locale.US,"OS %.0f–%.0f Hz · %d dropped callbacks",r.observedRates.minOrNull()?:r.startHz,r.observedRates.maxOrNull()?:r.endHz,r.dropped),color=muted,style=MaterialTheme.typography.bodySmall)
        }
        val flat=benchmark.flatResult;val glass=benchmark.glassResult
        if(flat!=null&&glass!=null){
            val comparable=FrameComparison.comparable(flat,glass)
            Text(if(comparable)String.format(Locale.US,"Observed glass minus flat p95 render: %+.2f ms",glass.p95-flat.p95)
                else "Only a completed, adequately sampled comparison under matching conditions can report a delta.",color=if(comparable)lime else warm,style=MaterialTheme.typography.bodySmall)
        }
        if(flat!=null||glass!=null){
            TextButton(onClick={
                copied=copyDiagnostic(activity,"LumaFIN glass validation",buildString{
                    appendLine("LumaFIN ${diagnosticVersion(activity)} · ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
                    listOfNotNull(flat,glass).forEach{r->
                        appendLine("${r.workload.label}: ${r.requestedSeconds}s, ${r.elapsedMs}ms, scene ${r.fixtureWidth}x${r.fixtureHeight}px; comparison ${r.pairId?.toString()?:"standalone"}")
                        appendLine("frames ${r.frames}, missed ${r.missed}, drops ${r.dropped}, capped ${r.truncated}")
                        appendLine(String.format(Locale.US,"Render p50 %.2f p95 %.2f p99 %.2f ms; 120 budget %d/%d, 144 budget %d/%d",r.p50,r.p95,r.p99,r.within120,r.frames,r.within144,r.frames))
                        appendLine("OS refresh ${r.observedRates.joinToString(",")} · max supported ${r.maxSupported}; power saver ${r.powerSaverObserved}; thermal ${r.severeThermalObserved}; deadline estimated ${r.estimated}")
                        appendLine("Battery level start/end: ${r.batteryStartPercent?: "unknown"}/${r.batteryEndPercent?: "unknown"}%; peak thermal status ${r.peakThermalStatus?: "unknown"}; not energy use.")
                        r.windowCadence?.let{c->appendLine(String.format(Locale.US,"Window intended-vsync cadence %.2f/s, p95 %.2f ms; %d intervals; not physical present timestamps",c.callbacksPerSecond,c.p95Ms,c.intervals))}
                        r.cadence?.let{c->appendLine(String.format(Locale.US,"Frame-clock %.2f callbacks/s, p50 %.2f p95 %.2f ms, near 120/144 intervals %d/%d of %d; capped %s",c.callbacksPerSecond,c.p50Ms,c.p95Ms,c.near120,c.near144,c.intervals,c.capped))}
                    }
                    if(flat!=null&&glass!=null)appendLine(if(FrameComparison.comparable(flat,glass))
                        String.format(Locale.US,"Matched conditions; glass minus flat p95 %+.2f ms",glass.p95-flat.p95)
                        else "Conditions/sample coverage not comparable; no performance delta reported.")
                    appendLine("Frame-clock callbacks and window metrics are not proof of physically presented FPS. No financial data included.")
                })
            }){Text(if(copied)"Report copied" else "Copy both test reports")}
        }
        Text("Check the grid and diagonal line bend at pane edges. Foreground text should stay sharp. Frame-clock cadence, render duration and OS display mode are separate measurements.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}
}
