package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class BudgetForecastTest {
    private val zone=ZoneId.of("UTC")
    private val today=LocalDate.parse("2026-12-20")
    private fun purchase(id:String,date:LocalDate,amount:Long=10000,category:String="Food",kind:Kind=Kind.PURCHASE,currency:String="INR",status:Status=Status.SETTLED,original:String?=null)=
        Evidence(Source.MANUAL,id,kind,amount,currency,party="Shop $id",epochMillis=date.atStartOfDay(zone).toInstant().toEpochMilli(),status=status,category=category,originalId=original)
    private fun add(s:Snapshot,e:Evidence)=Ledger.ingest(s,e).snapshot
    @Test fun monthlyLimitsNeverDoubleCountCardSettlementOrOtherCurrency(){
        val empty=MonthlyBudgets.save(Snapshot(),"Food","INR",50000)
        val first=add(empty,purchase("a",today,40000))
        assertEquals(80,MonthlyBudgets.progress(first,"INR",today,zone).single().level)
        assertEquals(1,MonthlyBudgets.crossings(empty,first,today,zone).size)
        var next=add(first,purchase("settle",today,40000,kind=Kind.CARD_SETTLEMENT))
        next=add(next,purchase("usd",today,40000,currency="USD"))
        next=add(next,purchase("pending",today,40000,status=Status.PENDING))
        next=add(next,purchase("last",today.minusMonths(1),60000))
        assertEquals(40000L,MonthlyBudgets.progress(next,"INR",today,zone).single().spent)
        assertTrue(MonthlyBudgets.crossings(first,next,today,zone).isEmpty())
        val final=add(next,purchase("b",today,10000))
        assertEquals(100,MonthlyBudgets.crossings(next,final,today,zone).single().level)
        val refund=add(final,purchase("r",today,10000,kind=Kind.REFUND,original=first.entries.single().id))
        assertEquals(40000L,MonthlyBudgets.progress(refund,"INR",today,zone).single().spent)
        assertEquals(0L,MonthlyBudgets.progress(final,"INR",today.plusMonths(1),zone).single().spent)
    }
    @Test fun budgetRingSaturatesWithoutLosingOverspend() {
        val budget=CategoryBudget("Fuel","INR",50000)
        val over=BudgetProgress(budget,75000)
        assertEquals(1f,over.ringFraction,0f)
        assertEquals(25000L,over.overMinor)
        assertEquals(0L,over.remainingMinor)
        val under=BudgetProgress(budget,12500)
        assertEquals(.25f,under.ringFraction,0f)
        assertEquals(37500L,under.remainingMinor)
        assertEquals(0L,under.overMinor)
        assertEquals(0f,BudgetProgress(budget,0).ringFraction,0f)
    }
    @Test fun budgetDeletionAndIndependentCurrencies(){
        var s=MonthlyBudgets.save(Snapshot(),"Food","INR",50000)
        s=MonthlyBudgets.save(s,"Food","USD",6000)
        s=MonthlyBudgets.save(s,"Food","INR",null)
        assertEquals("USD",s.categoryBudgets.single().currency)
    }
    @Test fun forecastRequiresRepeatedHistoryAndReturnsOrderedPaceScenarios(){
        var s=Snapshot()
        val days=listOf(1,4,7,10,15,21,24,27)
        for(back in 1L..3L){
            val month=YearMonth.from(today).minusMonths(back)
            for(d in days)s=add(s,purchase("m$back-$d",month.atDay(d),10000L*back))
        }
        for(d in listOf(1,4,7,10))s=add(s,purchase("cur-$d",today.withDayOfMonth(d),10000))
        val forecast=SpendingForecast.estimate(s,"INR",today,zone)
        assertNotNull(forecast)
        assertEquals(40000L,forecast!!.recorded)
        assertTrue(forecast.low<=forecast.expected&&forecast.expected<=forecast.high)
        assertTrue(forecast.low>=forecast.recorded)
        assertNull(SpendingForecast.estimate(Snapshot(),"INR",today,zone))
        assertNull(SpendingForecast.estimate(s,"USD",today,zone))
        assertNull(SpendingForecast.estimate(s,"INR",today.withDayOfMonth(6),zone))
    }
    @Test fun categoryProjectionUsesItsOwnHistoryAndBudgetWithoutInventingDormantSpending(){
        var s=MonthlyBudgets.save(Snapshot(),"Food","INR",45000)
        s=MonthlyBudgets.save(s,"Fuel","INR",20000)
        for(back in 1L..3L){
            val month=YearMonth.from(today).minusMonths(back)
            for(d in listOf(1,4,7,10,15,21,24,27)){
                s=add(s,purchase("food-$back-$d",month.atDay(d),10000,category="Food"))
            }
        }
        for(d in listOf(1,4,7,10))s=add(s,purchase("cur-$d",today.withDayOfMonth(d),10000,category="Food"))
        s=add(s,purchase("card-bill",today,50000,kind=Kind.CARD_SETTLEMENT,category="Food"))
        s=add(s,purchase("fuel-pending",today,40000,category="Fuel",status=Status.PENDING))
        s=add(s,purchase("foreign-fuel",today,40000,category="Fuel",currency="USD"))
        val breakdown=SpendingForecast.breakdown(s,"INR",today,zone)!!
        val food=breakdown.categories.single()
        assertEquals("Food",food.category)
        assertEquals(40000L,food.forecast.recorded)
        assertEquals(breakdown.overall,food.forecast)
        assertEquals(45000L,food.budgetMinor!!)
        assertTrue(food.forecast.expected>food.budgetMinor!!)
        assertEquals(listOf("Fuel"),breakdown.missingBudgetHistory)
    }
}
