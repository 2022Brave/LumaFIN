package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class FrameComparisonTest {
    private fun report(workload:FrameWorkload)=FrameReport(frames=1500,p50=5.0,p95=8.0,p99=11.0,missed=20,dropped=0,
        startHz=120f,endHz=120f,estimated=false,observedRates=listOf(120f,120f),maxSupported=144f,
        elapsedMs=15000,workload=workload,cadence=CadenceReport(1700,113.3,8.3,10.0,1400,0,false),
        requestedSeconds=15,fixtureWidth=720,fixtureHeight=400,pairId=1L)

    @Test fun timestampCadenceIsIndependentOfRenderDuration(){
        val samples=listOf(FrameSample(4000000,8333333,10000000),FrameSample(4000000,8333333,18333333),
            FrameSample(4000000,8333333,26666666),FrameSample(4000000,8333333,null))
        val r=FrameAnalysis.report(samples,0,120f,120f,false)!!
        assertEquals(4.0,r.p95,0.001)
        assertEquals(2,r.windowCadence!!.intervals)
        assertEquals(120.0,r.windowCadence!!.callbacksPerSecond,0.1)
        assertNull(FrameAnalysis.report(listOf(FrameSample(4000000,8333333)),0,120f,120f,false)!!.windowCadence)
    }
    @Test fun matchedConditionsCanBeCompared(){
        assertTrue(FrameComparison.comparable(report(FrameWorkload.FLAT),report(FrameWorkload.GLASS)))
    }

    @Test fun interruptedOrUnderSampledRunHasNoComparableDelta(){
        val flat=report(FrameWorkload.FLAT)
        val glass=report(FrameWorkload.GLASS)
        for(bad in listOf(glass.copy(elapsedMs=8500),glass.copy(frames=500),glass.copy(dropped=1),
            glass.copy(truncated=true),glass.copy(cadence=null),glass.copy(severeThermalObserved=true),
            glass.copy(powerSaverObserved=true),glass.copy(observedRates=listOf(90f,120f)),
            glass.copy(fixtureWidth=600),glass.copy(pairId=2L),glass.copy(pairId=null),glass.copy(estimated=true),glass.copy(requestedSeconds=45))){
            assertFalse(FrameComparison.comparable(flat,bad))
        }
        assertFalse(FrameComparison.comparable(glass,flat))
    }
}
