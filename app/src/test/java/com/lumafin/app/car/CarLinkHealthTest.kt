package com.lumafin.app.car

import com.luma.shared.carlink.*
import org.junit.Assert.*
import org.junit.Test

class CarLinkHealthTest{
    @Test fun authenticationIsNotScannerCoverage(){
        val disconnected=ObdSnapshot(false,false,emptySet(),emptyList())
        val h=CarLinkHealth.inspect(true,disconnected,1000,1200,100)
        assertTrue(h.freshReply);assertFalse(h.scannerConnected)
        assertFalse(h.speedFresh);assertFalse(h.fuelRateFresh)
    }
    @Test fun partialStaleAndHighLatencyDataNeverAppearFresh(){
        val obs=ObdSnapshot(true,false,setOf(0x0D,0x5E),listOf(CarReading(0x0D,0f,100),CarReading(0x5E,2f,4900)))
        val h=CarLinkHealth.inspect(true,obs,1000,1200,100)
        assertTrue(h.scannerConnected);assertTrue(h.speedFresh);assertFalse(h.fuelRateFresh)
        assertEquals(1,h.freshCount);assertEquals(2,h.supportedCount)
        assertFalse(CarLinkHealth.inspect(true,obs,1000,7000,100).freshReply)
        assertFalse(CarLinkHealth.inspect(true,obs,1000,1200,3001).freshReply)
        assertFalse(CarLinkHealth.inspect(false,obs,1000,1200,100).freshReply)
    }
    @Test fun sessionEvidenceRetainsFreshCoverageAndDoesNotCountLatePids(){
        val fresh=ObdSnapshot(true,false,setOf(0x0D,0x5E),listOf(CarReading(0x0D,0f,0),CarReading(0x5E,1f,0)))
        val relay=fresh.copy(relayed=true)
        val disconnected=ObdSnapshot(false,false,emptySet(),emptyList())
        val report=CarSessionEvidence().observe(fresh,1000,100,false).observe(relay,2000,100,true)
            .observe(fresh,3000,4000,false).observe(disconnected,4000,100,false)
        assertEquals(3L,report.freshReplies)
        assertEquals(2L,report.scannerReplies)
        assertEquals(2L,report.speedReplies)
        assertEquals(2L,report.fuelRateReplies)
        assertEquals(1L,report.directScannerReplies)
        assertEquals(1L,report.relayScannerReplies)
        assertEquals(1L,report.delayedReplies)
        assertEquals(2,report.maxFreshPids)
        assertEquals(1L,report.fuelAcknowledgements)
        assertEquals(4000L,report.maxRoundTripMs)
    }
    @Test fun uniqueFreshCoverageAndScannerTransitionsAreConservative(){
        val connected=ObdSnapshot(true,false,setOf(0x0D,0x5E),listOf(CarReading(0x0D,0f,0),CarReading(0x5E,1f,4900)))
        val disconnected=ObdSnapshot(false,false,emptySet(),emptyList())
        val report=CarSessionEvidence().observe(connected,1000,200,false)
            .observe(disconnected,2000,4000,false) // late reply cannot prove a scanner loss
            .observe(disconnected,4000,100,false)
            .observe(connected,5000,200,false)
        assertEquals(setOf(0x0D,0x5E),report.supportedPids)
        assertEquals(setOf(0x0D),report.freshPids)
        assertEquals(1,report.scannerLosses)
        assertEquals(1,report.scannerReturns)
        assertEquals(3000L,report.maxFreshGapMs)
    }
    @Test fun invalidOrFutureTelemetryCannotAppearFresh(){
        val disconnected=ObdSnapshot(false,false,emptySet(),emptyList())
        assertFalse(CarLinkHealth.inspect(true,disconnected,0,1000,100).freshReply)
        assertFalse(CarLinkHealth.inspect(true,disconnected,1001,1000,100).freshReply)
        val invalid=ObdSnapshot(true,false,setOf(0x0D),listOf(CarReading(0x0D,Float.NaN,0)))
        assertFalse(CarLinkHealth.inspect(true,invalid,1000,1000,100).freshReply)
    }
}
