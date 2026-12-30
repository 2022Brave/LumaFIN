package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ForecastScenarioTest{
    @Test fun onlyRemainingSpendChanges(){
        assertEquals(17500L,ForecastScenario.adjusted(10000,20000,-25))
        assertEquals(22500L,ForecastScenario.adjusted(10000,20000,25))
        assertEquals(20000L,ForecastScenario.adjusted(10000,20000,0))
        assertEquals(10000L,ForecastScenario.adjusted(10000,10000,25))
    }
    @Test fun invalidAndOverflowAreNotFabricated(){
        assertNull(ForecastScenario.adjusted(10000,9000,0))
        assertNull(ForecastScenario.adjusted(10000,20000,26))
        assertNull(ForecastScenario.adjusted(0,Long.MAX_VALUE,25))
    }
}
