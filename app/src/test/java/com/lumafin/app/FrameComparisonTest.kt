package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class FrameComparisonTest {
    private fun report(workload:FrameWorkload)=FrameReport(frames=1500,p50=5.0,p95=8.0,p99=11.0,missed=20,dropped=0,
        startHz=120f,endHz=120f,estimated=false,observedRates=listOf(120f,120f),maxSupported=144f,
        elapsedMs=15000,workload=workload,cadence=CadenceReport(1700,113.3,8.3,10.0,1400,0,false),
        requestedSeconds=15,fixtureWidth=720,fixtureHeight=400,pairId=1L)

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
