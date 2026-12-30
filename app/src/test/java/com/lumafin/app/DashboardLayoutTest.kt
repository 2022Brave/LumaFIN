package com.lumafin.app

import org.junit.Assert.*
import org.junit.Test

class DashboardLayoutTest{
    @Test fun invalidAndRepeatedPreferencesAreNormalized(){
        val layout=DashboardLayout.decode("RECENT,INVALID,RECENT,METRICS","BUDGET,INVALID")
        assertEquals(DashboardWidget.RECENT,layout.order.first())
        assertEquals(DashboardWidget.entries.toSet(),layout.order.toSet())
        assertEquals(DashboardWidget.entries.size,layout.order.size)
        assertFalse(DashboardWidget.BUDGET in layout.visible)
    }
    @Test fun moveAndVisibilityStayIndependent(){
        val layout=DashboardLayout.defaults.move(DashboardWidget.RECENT,-1).toggle(DashboardWidget.BUDGET)
        assertEquals(DashboardWidget.RECENT,layout.order[1])
        assertTrue(DashboardWidget.BUDGET in layout.visible)
        assertEquals(layout,layout.move(DashboardWidget.METRICS,-1))
        assertEquals(DashboardLayout.defaults,DashboardLayout.decode(null,null))
    }
}
