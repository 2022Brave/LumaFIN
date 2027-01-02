package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class BudgetPaceTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val day=LocalDate.of(2027,1,1)
    private fun entry(id:String,kind:Kind,minor:Long,date:LocalDate=day,currency:String="INR",original:String?=null):Entry {
        val e=Evidence(Source.MANUAL,id,kind,minor,currency,epochMillis=date.atStartOfDay(zone).toInstant().toEpochMilli(),
            category="Food",originalId=original)
        return Entry(id,e,listOf(e))
    }
    @Test fun salaryPaceUsesNetSettledSpendingAndInclusiveElapsedDays(){
        val s=Snapshot(entries=listOf(entry("food",Kind.PURCHASE,32000),entry("refund",Kind.REFUND,2000,original="food"),
            entry("settlement",Kind.CARD_SETTLEMENT,12000),entry("future",Kind.PURCHASE,5000,day.plusDays(1)),
            entry("foreign",Kind.PURCHASE,1000,currency="USD")),categoryBudgets=listOf(CategoryBudget("Food","INR",31000)))
        val p=MonthlyBudgets.pace(s,"INR",day,zone,RecurringCycle(7)).single()
        assertEquals(26,p.elapsedDays)
        assertEquals(31,p.cycleDays)
        assertEquals(5,p.daysLeft)
        assertEquals(26000L,p.plannedMinor)
        assertEquals(30000L,p.progress.spent)
        assertEquals(4000L,p.aheadMinor)
        assertEquals(200L,p.remainingPerDay)
    }
    @Test fun largeLimitDoesNotOverflowAndFinalDayHasNoDailyAllowance(){
        val s=Snapshot(categoryBudgets=listOf(CategoryBudget("Food","INR",Long.MAX_VALUE)))
        val p=MonthlyBudgets.pace(s,"INR",LocalDate.of(2027,1,31),zone).single()
        assertEquals(Long.MAX_VALUE,p.plannedMinor)
        assertEquals(0,p.daysLeft)
        assertNull(p.remainingPerDay)
    }
}
