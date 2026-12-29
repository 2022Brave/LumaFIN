package com.lumafin.app

import android.app.Activity
import android.os.*
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.util.Locale

internal data class FrameSample(val duration:Long,val budget:Long)
internal data class FrameReport(val frames:Int,val p50:Double,val p95:Double,val p99:Double,val missed:Int,val dropped:Int,val startHz:Float,val endHz:Float,val estimated:Boolean)
internal object FrameAnalysis {
    fun report(samples:List<FrameSample>,dropped:Int,start:Float,end:Float,estimated:Boolean):FrameReport?{
        if(samples.isEmpty())return null
        val ordered=samples.map{it.duration}.sorted()
        fun percentile(p:Double)=ordered[(kotlin.math.ceil(p*ordered.size).toInt()-1).coerceIn(0,ordered.lastIndex)]/1_000_000.0
        return FrameReport(samples.size,percentile(.5),percentile(.95),percentile(.99),samples.count{it.duration>it.budget},dropped,start,end,estimated)
    }
}

/** Opt-in, bounded, window-only measurements. Never emits one Compose update per frame. */
internal class FrameBenchmark(private val activity:Activity){
    var running by mutableStateOf(false)
        private set
    var result by mutableStateOf<FrameReport?>(null)
        private set
    var status by mutableStateOf("")
        private set
    private val handler=Handler(Looper.getMainLooper())
    private var worker:HandlerThread?=null
    private var listener:Window.OnFrameMetricsAvailableListener?=null
    private val samples=ArrayList<FrameSample>(2200)
    private var dropped=0
    private var estimated=false
    private var startHz=60f
    @Volatile private var generation=0
    @Suppress("DEPRECATION")
    private fun hz()=activity.windowManager.defaultDisplay.refreshRate.takeIf{it.isFinite()&&it>0}?:60f
    private val finish=Runnable{stop(true)}
    fun start(){
        if(running)return
        val session=++generation
        result=null;status="Measuring for 15 seconds — navigate, scroll and tap charts."
        startHz=hz()
        val fallbackBudget=(1_000_000_000.0/startHz).toLong()
        synchronized(samples){samples.clear();dropped=0;estimated=false}
        val thread=HandlerThread("LumaFIN-frame-metrics").apply{start()}
        worker=thread
        val observe=Window.OnFrameMetricsAvailableListener{_,metrics,skipped->
            synchronized(samples){
                if(session==generation){
                    dropped+=skipped
                    if(samples.size<2200&&metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME)==0L){
                        val total=metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                        val deadline=if(Build.VERSION.SDK_INT>=31)metrics.getMetric(FrameMetrics.DEADLINE) else -1L
                        if(total>0){
                            if(deadline<=0)estimated=true
                            samples.add(FrameSample(total,if(deadline>0)deadline else fallbackBudget))
                        }
                    }
                }
            }
        }
        listener=observe
        try{
            activity.window.addOnFrameMetricsAvailableListener(observe,Handler(thread.looper))
            running=true;handler.postDelayed(finish,15_000)
        }catch(_:Exception){stop(false);status="Frame measurements are unavailable on this window."}
    }
    fun stop(completed:Boolean){
        handler.removeCallbacks(finish)
        listener?.let{runCatching{activity.window.removeOnFrameMetricsAvailableListener(it)}}
        listener=null
        synchronized(samples){
            generation++
            if(completed)result=FrameAnalysis.report(samples.toList(),dropped,startHz,hz(),estimated)
        }
        worker?.quitSafely();worker=null
        if(running)status=if(completed){if(result==null)"No animation frames recorded." else "Measurement complete."}else "Measurement interrupted; start again while the app is visible."
        running=false
    }
}
@Composable internal fun FrameBenchmarkSettings(activity:MainActivity){
    val benchmark=activity.frameBenchmark
    Panel {
        Text("Motion performance",style=MaterialTheme.typography.titleLarge)
        Text("Measure your display during real scrolling, screen transitions and chart interactions. Results cover this app window only.",color=muted,style=MaterialTheme.typography.bodySmall)
        FinAction(onClick={activity.refresh.boost();benchmark.start()},enabled=!benchmark.running){Text(if(benchmark.running)"Measuring…" else "Measure 15 seconds")}
        if(benchmark.status.isNotBlank())Text(benchmark.status,color=cyan)
        benchmark.result?.let{r->
            Text(String.format(Locale.US,"%.0f → %.0f Hz · %d frames",r.startHz,r.endHz,r.frames),style=MaterialTheme.typography.titleMedium)
            Text(String.format(Locale.US,"Frame duration p50 %.2f ms · p95 %.2f ms · p99 %.2f ms",r.p50,r.p95,r.p99))
            Text("${r.missed} over deadline · ${r.dropped} missed metrics callbacks",color=muted)
            Text(if(r.estimated)"Some deadlines estimated from starting refresh rate." else "Deadlines reported by Android. Frame time is not the same as display refresh rate.",color=muted,style=MaterialTheme.typography.bodySmall)
        }
    }
}
