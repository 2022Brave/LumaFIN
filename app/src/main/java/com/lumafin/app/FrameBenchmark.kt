package com.lumafin.app

import android.os.*
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import java.util.Locale

internal data class FrameSample(val duration:Long,val budget:Long,val intendedVsyncNs:Long?=null)
internal data class FrameReport(val frames:Int,val p50:Double,val p95:Double,val p99:Double,val missed:Int,val dropped:Int,val startHz:Float,val endHz:Float,val estimated:Boolean,
    val within120:Int=0,val within144:Int=0,val observedRates:List<Float> = emptyList(),val maxSupported:Float=0f,val truncated:Boolean=false,
    val elapsedMs:Long=0,val powerSaverObserved:Boolean=false,val severeThermalObserved:Boolean=false,
    val workload:FrameWorkload=FrameWorkload.MANUAL,val cadence:CadenceReport?=null,val requestedSeconds:Int=0,val fixtureWidth:Int=0,val fixtureHeight:Int=0,val pairId:Long?=null,val windowCadence:CadenceReport?=null,
    val batteryStartPercent:Int?=null,val batteryEndPercent:Int?=null,val peakThermalStatus:Int?=null)
internal object FrameAnalysis {
    fun report(samples:List<FrameSample>,dropped:Int,start:Float,end:Float,estimated:Boolean,rates:List<Float> = emptyList(),maxSupported:Float=0f,truncated:Boolean=false,elapsedMs:Long=0,powerSaverObserved:Boolean=false,severeThermalObserved:Boolean=false):FrameReport?{
        if(samples.isEmpty())return null
        val ordered=samples.map{it.duration}.sorted()
        fun percentile(p:Double)=ordered[(kotlin.math.ceil(p*ordered.size).toInt()-1).coerceIn(0,ordered.lastIndex)]/1_000_000.0
        val timestamps=FrameCadence()
        samples.mapNotNull{it.intendedVsyncNs?.takeIf{ns->ns>0}}.distinct().sorted().forEach(timestamps::record)
        return FrameReport(samples.size,percentile(.5),percentile(.95),percentile(.99),samples.count{it.duration>it.budget},dropped,start,end,estimated,samples.count{it.duration<=8_333_333L},samples.count{it.duration<=6_944_444L},rates,maxSupported,truncated,elapsedMs,powerSaverObserved,severeThermalObserved,
            windowCadence=timestamps.report())
    }
}

/** Refuse to quantify a difference from short, interrupted or badly
 * under-sampled runs; treat refresh / cadence / render timing independently. */
internal object FrameComparison {
    fun coverage(r:FrameReport):Boolean{
        val cadence=r.cadence?:return false
        if(r.requestedSeconds !in setOf(15,45)||r.fixtureWidth<=0||r.fixtureHeight<=0)return false
        val expected=r.requestedSeconds*1000L
        return r.elapsedMs in (expected-500)..(expected+2000)&&r.frames>=120&&cadence.intervals>=120&&
            r.frames.toLong()*5>=cadence.intervals.toLong()*4&&!cadence.capped&&!r.truncated&&r.dropped==0&&
            !r.powerSaverObserved&&!r.severeThermalObserved&&r.observedRates.isNotEmpty()
    }
    fun comparable(flat:FrameReport,glass:FrameReport):Boolean=
        flat.workload==FrameWorkload.FLAT&&glass.workload==FrameWorkload.GLASS&&coverage(flat)&&coverage(glass)&&
            flat.pairId!=null&&flat.pairId==glass.pairId&&flat.requestedSeconds==glass.requestedSeconds&&flat.fixtureWidth==glass.fixtureWidth&&flat.fixtureHeight==glass.fixtureHeight&&
            flat.estimated==glass.estimated&&
            kotlin.math.abs(flat.observedRates.maxOrNull()!!-glass.observedRates.maxOrNull()!!)<=2f&&
            kotlin.math.abs(flat.observedRates.minOrNull()!!-glass.observedRates.minOrNull()!!)<=2f
}

/** Opt-in, bounded, window-only measurements. Never emits one Compose update per frame. */
internal class FrameBenchmark(private val activity:MainActivity){
    var running by mutableStateOf(false)
        private set
    // Two bounded measurements in the same activity window. Warmups are
    // excluded; stopping during a warmup cancels the entire remaining sequence.
    var pairActive by mutableStateOf(false)
        private set
    private var pairSeconds=15
    private var pairId=0L
    private val warmup=Runnable{
        if(pairActive)start(pairSeconds,workload,fixtureWidth,fixtureHeight)
    }
    var result by mutableStateOf<FrameReport?>(null)
        private set
    var workload by mutableStateOf(FrameWorkload.MANUAL)
        private set
    var manualResult by mutableStateOf<FrameReport?>(null)
        private set
    var flatResult by mutableStateOf<FrameReport?>(null)
        private set
    var glassResult by mutableStateOf<FrameReport?>(null)
        private set
    private var cadence=FrameCadence()
    private var requestedSeconds=0
    private var fixtureWidth=0
    private var fixtureHeight=0
    fun matchesScene(width:Int,height:Int)=width==fixtureWidth&&height==fixtureHeight
    fun recordSceneFrame(frameTimeNs:Long){
        if(running&&workload!=FrameWorkload.MANUAL)cadence.record(frameTimeNs)
    }
    var status by mutableStateOf("")
        private set
    private val handler=Handler(Looper.getMainLooper())
    private var worker:HandlerThread?=null
    private var listener:Window.OnFrameMetricsAvailableListener?=null
    private val samples=ArrayList<FrameSample>(2200)
    private var dropped=0
    private var estimated=false
    private var startHz=60f
    private var maxSupported=0f
    private var truncated=false
    private val rates=mutableListOf<Float>()
    private var beganAt=0L
    private var powerSaverObserved=false
    private var severeThermalObserved=false
    private val power=activity.getSystemService(PowerManager::class.java)
    private val battery=activity.getSystemService(BatteryManager::class.java)
    private var batteryStartPercent:Int?=null
    private var peakThermalStatus:Int?=null
    private fun batteryPercent():Int?=runCatching{battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf{it in 0..100}}.getOrNull()
    @Volatile private var latestBudgetNs=16_666_667L
    private fun observeDisplay(){
        val current=hz()
        rates.add(current)
        latestBudgetNs=(1_000_000_000.0/current).toLong()
        powerSaverObserved=powerSaverObserved||power?.isPowerSaveMode==true
        if(Build.VERSION.SDK_INT>=29){
            val thermal=runCatching{power?.currentThermalStatus}.getOrNull()
            if(thermal!=null){
                peakThermalStatus=maxOf(peakThermalStatus?:thermal,thermal)
                severeThermalObserved=severeThermalObserved||thermal>=PowerManager.THERMAL_STATUS_SEVERE
            }
        }
    }
    private val poll=object:Runnable{
        override fun run(){
            if(running){if(workload!=FrameWorkload.MANUAL)activity.refresh.boost();observeDisplay();handler.postDelayed(this,1000)}
        }
    }
    @Volatile private var generation=0
    @Suppress("DEPRECATION")
    private fun hz()=activity.windowManager.defaultDisplay.refreshRate.takeIf{it.isFinite()&&it>0}?:60f
    private val finish=Runnable{stop(true)}
    fun startPair(seconds:Int,width:Int,height:Int){
        if(running||pairActive||seconds !in setOf(15,45)||width<=0||height<=0)return
        pairId++;pairActive=true;pairSeconds=seconds;fixtureWidth=width;fixtureHeight=height
        flatResult=null;glassResult=null;result=null
        preparePair(FrameWorkload.FLAT)
    }
    private fun preparePair(scene:FrameWorkload){
        workload=scene;status="Preparing ${scene.label.lowercase(Locale.ROOT)} · keep this screen visible"
        activity.refresh.boost()
        handler.postDelayed(warmup,2000)
    }
    fun start(seconds:Int=15,scene:FrameWorkload=FrameWorkload.MANUAL,width:Int=0,height:Int=0){
        if(running||pairActive&&scene==FrameWorkload.MANUAL||seconds !in setOf(15,45)||scene!=FrameWorkload.MANUAL&&(width<=0||height<=0))return
        workload=scene;requestedSeconds=seconds;fixtureWidth=width;fixtureHeight=height;cadence=FrameCadence()
        if(scene==FrameWorkload.MANUAL)manualResult=null
        if(scene==FrameWorkload.FLAT)flatResult=null
        if(scene==FrameWorkload.GLASS)glassResult=null
        if(scene!=FrameWorkload.MANUAL)activity.refresh.boost()
        val session=++generation
        val sampleCap=if(seconds==45)7500 else 2500
        result=null;status=if(scene==FrameWorkload.MANUAL)"Measuring for $seconds seconds — navigate, scroll and tap charts." else "Measuring ${scene.label} for $seconds seconds — keep the scene visible."
        startHz=hz()
        @Suppress("DEPRECATION")
        val d=activity.windowManager.defaultDisplay
        val mode=d.mode
        maxSupported=d.supportedModes.filter{it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}.maxOfOrNull{it.refreshRate}?:startHz
        rates.clear();beganAt=SystemClock.elapsedRealtime()
        powerSaverObserved=false;severeThermalObserved=false;peakThermalStatus=null;batteryStartPercent=batteryPercent();observeDisplay()
        synchronized(samples){samples.clear();dropped=0;estimated=false;truncated=false}
        val thread=HandlerThread("LumaFIN-frame-metrics").apply{start()}
        worker=thread
        val observe=Window.OnFrameMetricsAvailableListener{_,metrics,skipped->
            synchronized(samples){
                if(session==generation){
                    dropped+=skipped
                    if(samples.size>=sampleCap)truncated=true
                    else if(metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==0L){
                        val total=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                        val deadline=if(Build.VERSION.SDK_INT>=31)metrics.getMetric(FrameMetrics.DEADLINE) else -1L
                        if(total>0){
                            if(deadline<=0)estimated=true
                            val intended=metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP).takeIf{it>0}
                            samples.add(FrameSample(total,if(deadline>0)deadline else latestBudgetNs,intended))
                        }
                    }
                }
            }
        }
        listener=observe
        try{
            activity.window.addOnFrameMetricsAvailableListener(observe,Handler(thread.looper))
            running=true;handler.postDelayed(poll,1000);handler.postDelayed(finish,seconds*1000L)
        }catch(_:Exception){stop(false);status="Frame measurements are unavailable on this window."}
    }
    fun stop(completed:Boolean){
        val wasRunning=running
        val wasPair=pairActive
        handler.removeCallbacks(finish);handler.removeCallbacks(poll);handler.removeCallbacks(warmup)
        listener?.let{runCatching{activity.window.removeOnFrameMetricsAvailableListener(it)}}
        listener=null
        synchronized(samples){
            generation++
            if(completed&&wasRunning){
                observeDisplay()
                result=FrameAnalysis.report(samples.toList(),dropped,startHz,hz(),estimated,rates.toList(),maxSupported,truncated,
                    (SystemClock.elapsedRealtime()-beganAt).coerceAtLeast(0),powerSaverObserved,severeThermalObserved)
                    ?.copy(workload=workload,cadence=if(workload==FrameWorkload.MANUAL)null else cadence.report(),
                        requestedSeconds=requestedSeconds,fixtureWidth=fixtureWidth,fixtureHeight=fixtureHeight,pairId=if(wasPair)pairId else null,
                        batteryStartPercent=batteryStartPercent,batteryEndPercent=batteryPercent(),peakThermalStatus=peakThermalStatus)
                if(workload==FrameWorkload.MANUAL)manualResult=result
                if(workload==FrameWorkload.FLAT)flatResult=result
                if(workload==FrameWorkload.GLASS)glassResult=result
            }
        }
        worker?.quitSafely();worker=null
        running=false
        if(wasPair&&completed&&wasRunning&&workload==FrameWorkload.FLAT&&flatResult!=null){
            preparePair(FrameWorkload.GLASS)
            return
        }
        pairActive=false
        if(wasPair||wasRunning)status=when{
            !completed->"Measurement interrupted; completed results retained."
            wasPair&&flatResult!=null&&glassResult!=null->"Comparison complete."
            result==null->"No animation frames recorded."
            else->"Measurement complete."
        }
    }
}
internal fun diagnosticVersion(activity:MainActivity):String=runCatching{
    @Suppress("DEPRECATION")
    activity.packageManager.getPackageInfo(activity.packageName,0).versionName.orEmpty()
}.getOrDefault("Unknown")

@Composable internal fun FrameBenchmarkSettings(activity:MainActivity){
    val benchmark=activity.frameBenchmark
    var copied by remember{mutableStateOf(false)}
    Panel {
        Text("Motion performance",style=MaterialTheme.typography.titleLarge)
        Text("Measure your display during real scrolling, screen transitions and chart interactions. Results cover this app window only.",color=muted,style=MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.layout.Row(horizontalArrangement=androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)){
            FinAction(onClick={copied=false;activity.refresh.boost();benchmark.start(15)},enabled=!benchmark.running&&!benchmark.pairActive){Text("15 s quick")}
            FinAction(onClick={copied=false;activity.refresh.boost();benchmark.start(45)},enabled=!benchmark.running&&!benchmark.pairActive){Text("45 s sustained")}
        }
        Text("Use 45 seconds to exercise scrolling, charts and page changes. Android controls the actual refresh rate.",color=muted,style=MaterialTheme.typography.bodySmall)
        if(benchmark.workload==FrameWorkload.MANUAL&&benchmark.status.isNotBlank())Text(benchmark.status,color=cyan)
        benchmark.manualResult?.let{r->
            Text(String.format(Locale.US,"%.0f → %.0f Hz · %d frames",r.startHz,r.endHz,r.frames),style=MaterialTheme.typography.titleMedium)
            Text(String.format(Locale.US,"Frame duration p50 %.2f ms · p95 %.2f ms · p99 %.2f ms",r.p50,r.p95,r.p99))
            Text("${r.missed} over deadline · ${r.dropped} missed metrics callbacks",color=muted)
            r.windowCadence?.let{c->
                Text(String.format(Locale.US,"Window intended-vsync cadence %.1f/s · p95 interval %.2f ms",c.callbacksPerSecond,c.p95Ms),style=MaterialTheme.typography.bodySmall,color=muted)
                Text("Includes idle gaps; not physical present timestamps.",style=MaterialTheme.typography.bodySmall,color=muted)
            }
            Text(String.format(Locale.US,"Observed %.1f seconds · power saver %s · severe thermal status %s",r.elapsedMs/1000.0,
                if(r.powerSaverObserved)"yes" else "no",if(r.severeThermalObserved)"yes" else "no"),style=MaterialTheme.typography.bodySmall,color=muted)
            Text("Battery level: "+(r.batteryStartPercent?.let{"$it%"}?:"unknown")+" → "+(r.batteryEndPercent?.let{"$it%"}?:"unknown")+" · peak Android thermal status "+(r.peakThermalStatus?.toString()?:"unknown"),style=MaterialTheme.typography.bodySmall,color=muted)
            Text("Within 120 Hz budget: ${r.within120}/${r.frames} (8.33 ms)",style=MaterialTheme.typography.bodySmall)
            FinProgress(r.within120.toFloat()/r.frames.coerceAtLeast(1),lime)
            Text("Within 144 Hz budget: ${r.within144}/${r.frames} (6.94 ms)",style=MaterialTheme.typography.bodySmall)
            FinProgress(r.within144.toFloat()/r.frames.coerceAtLeast(1),cyan)
            if(r.frames<120||r.dropped>0||r.truncated)Text("Limited sample coverage; repeat the run before comparing devices.",color=warm,style=MaterialTheme.typography.bodySmall)
            if(r.observedRates.isNotEmpty())Text(String.format(Locale.US,"OS refresh samples %.0f–%.0f Hz · supported maximum %.0f Hz at current resolution",r.observedRates.minOrNull()?:0f,r.observedRates.maxOrNull()?:0f,r.maxSupported),color=muted)
            if(r.truncated)Text("Frame sample cap reached; report covers captured samples only.",color=muted)
            TextButton(onClick={
                copied=copyDiagnostic(activity,"LumaFIN frame report",buildString{
                    appendLine("LumaFIN ${diagnosticVersion(activity)} motion report — ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
                    appendLine("Workload: ${r.workload.label}; requested ${r.requestedSeconds} s; scene ${r.fixtureWidth} × ${r.fixtureHeight} px")
                    appendLine("Observed ${r.elapsedMs} ms; power saver ${r.powerSaverObserved}; severe thermal status ${r.severeThermalObserved}")
                    appendLine("Battery level start/end: ${r.batteryStartPercent?: "unknown"}/${r.batteryEndPercent?: "unknown"}%; peak Android thermal status: ${r.peakThermalStatus?: "unknown"}; battery level is coarse, not energy use.")
                    appendLine("Frames ${r.frames}; over deadline ${r.missed}; callback drops ${r.dropped}; cap reached ${r.truncated}")
                    appendLine(String.format(Locale.US,"p50 %.2f ms; p95 %.2f ms; p99 %.2f ms",r.p50,r.p95,r.p99))
                    appendLine("Within 120Hz ${r.within120}/${r.frames}; within 144Hz ${r.within144}/${r.frames}")
                    appendLine("OS refresh samples: "+r.observedRates.joinToString(","){String.format(Locale.US,"%.1f",it)}+" Hz; max supported ${r.maxSupported}")
                    r.windowCadence?.let{c->appendLine(String.format(Locale.US,"Window intended-vsync timestamp cadence: %.1f/s; p95 interval %.2f ms; %d intervals; includes idle gaps",c.callbacksPerSecond,c.p95Ms,c.intervals))}
                    r.cadence?.let{c->appendLine(String.format(Locale.US,"Scene frame-clock: %.1f callbacks/s; p50 %.2f ms; p95 %.2f ms; intervals %d; cap %s",c.callbacksPerSecond,c.p50Ms,c.p95Ms,c.intervals,c.capped))}
                    appendLine("Deadline estimated: ${r.estimated}. Not proof of sustained panel FPS.")
                })
            }){Text(if(copied)"Report copied" else "Copy device test report")}
            Text(if(r.estimated)"Some deadlines estimated from the latest sampled refresh rate." else "Deadlines reported by Android. Frame time is not the same as display refresh rate.",color=muted,style=MaterialTheme.typography.bodySmall)
        }
    }
}
