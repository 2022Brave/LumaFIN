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
}
