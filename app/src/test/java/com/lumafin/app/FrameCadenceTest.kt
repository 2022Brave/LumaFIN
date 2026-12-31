package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class FrameCadenceTest{
    @Test fun tracks120And144Separately(){
        val cadence=FrameCadence()
        (0L..120L).forEach{cadence.record(it*8_333_333)}
        val report=cadence.report()!!
        assertEquals(120,report.intervals)
        assertEquals(120.0,report.callbacksPerSecond,.01)
        assertEquals(120,report.near120)
        assertEquals(0,report.near144)
        val fast=FrameCadence()
        (0L..144L).forEach{fast.record(it*6_944_444)}
        assertEquals(144,fast.report()!!.near144)
    }
    @Test fun gapsAndCapsRemainVisible(){
        val cadence=FrameCadence(2)
        cadence.record(0);assertNull(cadence.report())
        cadence.record(8_000_000);cadence.record(7_000_000);cadence.record(28_000_000)
        cadence.record(36_000_000)
        val report=cadence.report()!!
        assertEquals(2,report.intervals)
        assertEquals(20.0,report.p95Ms,.001)
        assertTrue(report.capped)
        assertEquals(1,report.near120)
    }
}
