package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class PrecisionMotionTest{
    @Test fun carryDirectionsAreConsistentAcrossDigits(){
        assertEquals(1,PrecisionMotion.digitDirection("₹1,299.00","₹1,300.00"))
        assertEquals(-1,PrecisionMotion.digitDirection("₹1,300.00","₹1,299.00"))
        assertEquals(-1,PrecisionMotion.digitDirection("−₹1,299.00","−₹1,300.00"))
        assertEquals(0,PrecisionMotion.digitDirection("₹999.00","₹1,000.00"))
        assertEquals(0,PrecisionMotion.digitDirection("₹1,299.00","\$1,300.00"))
    }
    @Test fun gestureMappingIsBoundedAndSymmetrical(){
        assertEquals(0f,PrecisionMotion.backTransform(Float.NaN,-1).offsetFraction,0f)
        val left=PrecisionMotion.backTransform(2f,1);val right=PrecisionMotion.backTransform(1f,-1)
        assertEquals(.16f,left.offsetFraction,.0001f)
        assertEquals(-left.offsetFraction,right.offsetFraction,.0001f)
        assertEquals(left.scale,right.scale,0f)
        assertEquals(1f,PrecisionMotion.backTransform(-2f,1).scale,0f)
    }
    @Test fun chartGeometryIncludesNegativeAndFlatRanges(){
        assertEquals(listOf(0f,.5f,1f),PrecisionMotion.normalized(listOf(-10.0,0.0,10.0)))
        assertEquals(listOf(.5f,.5f),PrecisionMotion.normalized(listOf(20.0,20.0)))
        assertTrue(PrecisionMotion.normalized(listOf(Double.NaN)).isEmpty())
        assertEquals(0,PrecisionMotion.stagger(-1))
        assertEquals(96,PrecisionMotion.stagger(Int.MAX_VALUE))
        assertEquals(-1,PrecisionMotion.direction(4,1))
    }
}
