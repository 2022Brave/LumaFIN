package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class ForecastReplayTest {
    private val today=LocalDate.of(2026,12,20)
    private fun entry(id:String,date:LocalDate,amount:Long=10000,kind:Kind=Kind.PURCHASE,currency:String="INR",original:String?=null):Entry {
        val e=Evidence(Source.MANUAL,id,kind,amount,currency,party="Example",epochMillis=date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),originalId=original)
        return Entry(id,e,listOf(e))
    }
    private fun history():Snapshot=Snapshot(entries=(0L..5L).flatMap{back->
        val month=today.minusMonths(back)
        listOf(1,4,7,10,15,21,24,27).filter{back>0L||it<=today.dayOfMonth}.map{d->entry("p$back-$d",month.withDayOfMonth(d))}
    })
    @Test fun completedCyclesOnlyAndCurrencyScope(){
        val s=history()
        val result=SpendingForecast.replay(s,"INR",today,ZoneOffset.UTC)!!
        assertEquals(2,result.cycles)
        assertTrue(result.meanAbsoluteError>=0)
        assertTrue(result.withinScenarioRange in 0..2)
        val extra=listOf(entry("future",today.plusDays(1),900000),entry("card",today.minusDays(30),900000,Kind.CARD_SETTLEMENT),
            entry("foreign",today.minusDays(35),900000,currency="USD"),entry("later-return",today,10000,Kind.REFUND,original="p1-1"))
        assertEquals(result,SpendingForecast.replay(s.copy(entries=s.entries+extra),"INR",today,ZoneOffset.UTC))
    }
    @Test fun sparseAndNoRemainingDaysHaveNoReplay(){
        assertNull(SpendingForecast.replay(Snapshot(),"INR",today,ZoneOffset.UTC))
        assertNull(SpendingForecast.replay(history(),"INR",today.withDayOfMonth(31),ZoneOffset.UTC))
        assertNull(SpendingForecast.replay(history(),"INR",today.withDayOfMonth(3),ZoneOffset.UTC))
    }
}
