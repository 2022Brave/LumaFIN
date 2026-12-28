package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class RefreshPolicyTest{
    @Test fun respectsNativePanelAndPowerThermalPolicy(){
        assertEquals(120f,RefreshPolicy.rate(true,false,false,120f),0f)
        assertEquals(144f,RefreshPolicy.rate(true,false,false,144f),0f)
        assertEquals(0f,RefreshPolicy.rate(true,true,false,144f),0f)
        assertEquals(0f,RefreshPolicy.rate(true,false,true,144f),0f)
        assertEquals(0f,RefreshPolicy.rate(false,false,false,120f),0f)
        assertEquals(0f,RefreshPolicy.rate(true,false,false,Float.NaN),0f)
    }
    @Test fun limitsWorkAndExtendsIdleWindowWithoutPerTouchRescheduling(){
        assertTrue(RefreshPolicy.shouldCheck(0,null))
        assertFalse(RefreshPolicy.shouldCheck(299,0))
        assertTrue(RefreshPolicy.shouldCheck(300,0))
        assertEquals(800L,RefreshPolicy.remaining(2000,1000))
        assertEquals(0L,RefreshPolicy.remaining(2800,1000))
    }
}
