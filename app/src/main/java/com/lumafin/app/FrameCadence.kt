package com.lumafin.app

import kotlin.math.ceil

/** Animation frame-clock intervals, not presented-frame timestamps or physical panel FPS. */
internal data class CadenceReport(val intervals:Int,val callbacksPerSecond:Double,val p50Ms:Double,val p95Ms:Double,
    val near120:Int,val near144:Int,val capped:Boolean)
internal class FrameCadence(private val cap:Int=7500){
    private var last:Long?=null
    private val intervals=ArrayList<Long>()
    private var capped=false
    fun record(frameTimeNs:Long){
        if(frameTimeNs<0)return
        val previous=last
        if(previous!=null&&frameTimeNs<=previous)return
        last=frameTimeNs
        if(previous!=null){
            if(intervals.size<cap)intervals.add(frameTimeNs-previous) else capped=true
        }
    }
    fun report():CadenceReport?{
        if(intervals.isEmpty())return null
        val sorted=intervals.sorted()
        fun percentile(q:Double)=sorted[(ceil(q*sorted.size).toInt()-1).coerceIn(0,sorted.lastIndex)]/1_000_000.0
        val sum=intervals.sumOf{it.toDouble()}
        if(sum<=0.0)return null
        // Allow 5% scheduling/clock tolerance around the nominal interval.
        return CadenceReport(intervals.size,intervals.size*1e9/sum,percentile(.5),percentile(.95),
            intervals.count{it<=8_750_000L},intervals.count{it<=7_291_667L},capped)
    }
}
internal enum class FrameWorkload(val label:String){MANUAL("Manual interaction"),FLAT("Flat reference"),GLASS("Glass refraction")}
