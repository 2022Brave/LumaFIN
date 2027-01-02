package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class GlassSampleGeometryTest {
    @Test fun sampleHasRoomOutsidePane(){
        val g=GlassSampleGeometry.forPane(1000,500)!!
        assertEquals(37,g.padding)
        assertEquals(1074,g.inputWidth)
        assertEquals(574,g.inputHeight)
        assertTrue(g.padding>500*.07)
    }
    @Test fun oversizedOrInvalidUsesFlatFallback(){
        assertNull(GlassSampleGeometry.forPane(0,200))
        assertNull(GlassSampleGeometry.forPane(8192,8192))
        assertNull(GlassSampleGeometry.forPane(Int.MAX_VALUE,10))
        assertNotNull(GlassSampleGeometry.forPane(1440,800))
    }
}
