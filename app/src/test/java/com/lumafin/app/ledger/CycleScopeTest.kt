package com.lumafin.app.ledger

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class CycleScopeTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val start=LocalDate.of(2026,12,7)
    private val today=LocalDate.of(2026,12,29)
    private val cycle=RecurringCycle(7)
    private fun event(id:String,day:LocalDate,minor:Long,kind:Kind=Kind.PURCHASE,original:String?=null,currency:String="INR",status:Status=Status.SETTLED)=
        Evidence(Source.MANUAL,id,kind,minor,currency,party="Shop $id",epochMillis=day.atStartOfDay(zone).toInstant().toEpochMilli(),status=status,originalId=original,category="Food")
    private fun entry(e:Evidence)=Entry(e.sourceId,e,listOf(e))

    @Test fun budgetAlertsAndExportUseSameSalaryBoundaryAndOriginalRefundDate(){
        val purchases=listOf(
            event("nov",start.minusDays(1),90000),
            event("current",start,50000),
            event("bill",today,90000,Kind.CARD_SETTLEMENT),
            event("old-refund",today,10000,Kind.REFUND,"nov"),
            event("late-refund",start.plusMonths(1),10000,Kind.REFUND,"current"),
            event("future",today.plusDays(1),10000),
            event("usd",today,2000,currency="USD"),
            event("pending",today,99900,status=Status.PENDING)
        ).map(::entry)
        val budget=MonthlyBudgets.save(Snapshot(),"Food","INR",50000)
        val s=budget.copy(entries=purchases)
        val period=cycle.elapsed(today)
        assertEquals(DateRange(start,today),period)
        assertEquals(50000L,MonthlyBudgets.progress(s,"INR",today,zone,cycle).single().spent)
        assertEquals(100,MonthlyBudgets.crossings(budget,s,today,zone,cycle).single().level)
        assertEquals(0L,MonthlyBudgets.progress(s,"INR",start.plusMonths(1),zone,cycle).single().spent)
        assertNotEquals(cycle.key(start),cycle.key(start.plusMonths(1)))
        val observed=Ledger.observedThrough(s,today,zone)
        val nowRows=ReportRows.scoped(s,period,zone,today).filter{it.entry.canonical.currency=="INR"}
        assertEquals(Ledger.totals(observed,"INR",from=period.start,through=period.end,zone=zone).net,nowRows.sumOf{it.netExpenseMinor})
        assertFalse(nowRows.any{it.entry.id=="late-refund"})
        // When the late return actually occurs, the historical purchase is
        // reduced even though the refund date lies outside the selected range.
        val asOf=start.plusMonths(1)
        val rows=ReportRows.scoped(s,period,zone,asOf).filter{it.entry.canonical.currency=="INR"}
        assertEquals(40000L,rows.sumOf{it.netExpenseMinor})
        assertEquals(-10000L,rows.single{it.entry.id=="late-refund"}.netExpenseMinor)
        assertFalse(rows.single{it.entry.id=="late-refund"}.inDateRange)
        assertEquals(0L,rows.single{it.entry.id=="old-refund"}.netExpenseMinor)
        assertEquals(0L,rows.single{it.entry.id=="bill"}.netExpenseMinor)
        assertFalse(rows.any{it.entry.id=="nov"||it.entry.id=="future"})
        val csv=StringBuilder().also{ReportRows.scopedCsv(s,it,period,zone,asOf)}.toString()
        assertTrue(csv.contains("Net expense contribution"))
        assertTrue(csv.contains("No - linked adjustment"))
        assertTrue(csv.contains(",-100.00"))
    }

    @Test fun salaryForecastUsesThreeCompleteCyclesNotCalendarMonths(){
        var previous=cycle.containing(today)
        val entries=mutableListOf<Entry>()
        for(i in 1..3){
            previous=cycle.previous(previous)
            listOf(0,3,6,9,13,20,23,26).forEach{d->
                entries.add(entry(event("prior-$i-$d",previous.start.plusDays(d.toLong()),10000)))
            }
        }
        listOf(0,3,6,9).forEach{d->entries.add(entry(event("now-$d",start.plusDays(d.toLong()),10000)))}
        entries.add(entry(event("bill",today,100000,Kind.CARD_SETTLEMENT)))
        val s=Snapshot(entries=entries,categoryBudgets=listOf(CategoryBudget("Food","INR",60000)))
        val f=SpendingForecast.breakdown(s,"INR",today,zone,cycle)
        assertNotNull(f)
        assertEquals(40000L,f!!.overall.recorded)
        assertEquals(8,f.overall.remainingDays)
        assertEquals(3,f.overall.historicalMonths)
        assertEquals("Food",f.categories.single().category)
        assertTrue(f.overall.low<=f.overall.expected&&f.overall.expected<=f.overall.high)
        assertNull(SpendingForecast.estimate(s,"INR",start.plusDays(5),zone,cycle))
        assertEquals(LocalDate.of(2027,2,28),RecurringCycle(31).containing(LocalDate.of(2027,3,1)).start)
    }
}
