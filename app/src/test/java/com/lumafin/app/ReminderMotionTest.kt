package com.lumafin.app

import com.lumafin.app.notifications.ReminderSchedule
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ReminderMotionTest {
    @Test fun eveningAlarmUsesLocalDay(){
        val zone=ZoneId.of("Asia/Kolkata")
        val now=Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val due=Instant.parse("2026-12-29T14:30:00Z").toEpochMilli()
        assertEquals(due,ReminderSchedule.next(now,20,0,zone))
        assertEquals(due+86400000,ReminderSchedule.next(due,20,0,zone))
    }
    @Test fun highRefreshDeadlineIsMeasuredSeparatelyFromDuration(){
        val r=FrameAnalysis.report(listOf(FrameSample(6_000_000,6_944_444),FrameSample(8_000_000,6_944_444),FrameSample(10_000_000,8_333_333)),2,144f,120f,false)!!
        assertEquals(2,r.missed)
        assertEquals(2,r.dropped)
        assertEquals(2,r.within120)
        assertEquals(1,r.within144)
        assertEquals(8.0,r.p50,0.001)
        assertEquals(10.0,r.p95,0.001)
        assertNull(FrameAnalysis.report(emptyList(),0,120f,120f,false))
    }
    @Test fun sustainedReportCarriesActualConditionsWithoutAssumingPanelFps(){
        val r=FrameAnalysis.report(listOf(FrameSample(7_000_000,6_944_444),FrameSample(7_000_000,8_333_333)),
            0,144f,120f,true,listOf(144f,120f),144f,false,45000,true,false)!!
        assertEquals(1,r.missed);assertEquals(45000L,r.elapsedMs);assertTrue(r.powerSaverObserved)
        assertFalse(r.severeThermalObserved);assertEquals(listOf(144f,120f),r.observedRates)
    }
}
