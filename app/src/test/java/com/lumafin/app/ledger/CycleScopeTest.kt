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

    @Test fun sixSalaryCyclesAreContiguousAndUseObservedNetSpending(){
        val date=LocalDate.of(2027,1,8)
        val e=listOf(
            event("before",start.minusDays(1),90000),
            event("dec",start,50000),
            event("dec-last",date.minusDays(2),20000),
            event("jan",date.minusDays(1),30000),
            event("refund",date,10000,Kind.REFUND,"dec"),
            event("future-refund",date.plusDays(1),10000,Kind.REFUND,"jan"),
            event("future",date.plusDays(1),90000),
            event("settlement",date,50000,Kind.CARD_SETTLEMENT),
            event("foreign",date,77000,currency="USD"),
            event("pending",date,65000,status=Status.PENDING)
        ).map(::entry)
        val series=AdvancedInsights.cycles(Snapshot(entries=e),"INR",null,date,cycle,zone)
        assertEquals(6,series.size)
        assertTrue(series.zipWithNext().all{(a,b)->a.range.end.plusDays(1)==b.range.start})
        assertEquals(DateRange(start,date.minusDays(2)),series[4].range)
        assertEquals(60000L,series[4].net)
        assertEquals(2,series[4].count)
        assertFalse(series[4].partial)
        assertEquals(DateRange(date.minusDays(1),LocalDate.of(2027,2,6)),series.last().range)
        assertEquals(30000L,series.last().net)
        assertEquals(date,series.last().observedThrough)
        assertTrue(series.last().partial)
        assertEquals(1,series.last().count)
    }

    @Test fun day31SalaryHistoryClampsLeapAndNonLeapBoundaries(){
        for(year in listOf(2027,2028)){
            val febEnd=YearMonth.of(year,2).atEndOfMonth()
            val rows=AdvancedInsights.cycles(Snapshot(),"INR",null,LocalDate.of(year,3,1),RecurringCycle(31),zone)
            assertEquals(febEnd,rows.last().range.start)
            assertEquals(LocalDate.of(year,3,30),rows.last().range.end)
            assertEquals(febEnd.minusDays(1),rows[4].range.end)
            assertTrue(rows.zipWithNext().all{(a,b)->a.range.end.plusDays(1)==b.range.start})
            assertTrue(rows.all{it.count==0&&it.net==0L})
        }
    }

    @Test fun calendarHistoryAgreesWithExistingCalendarTotals(){
        val s=Snapshot(entries=listOf(entry(event("month",today,50000)),
            entry(event("last",today.minusMonths(1),30000))))
        val original=AdvancedInsights.months(s,"INR",null,today,zone)
        val cycles=AdvancedInsights.cycles(s,"INR",null,today,RecurringCycle(),zone)
        assertEquals(original.map{it.net to it.count},cycles.map{it.net to it.count})
        assertEquals(original.map{it.month},cycles.map{YearMonth.from(it.range.start)})
    }

    @Test fun salaryComparisonsUseSameElapsedDaysFromPreviousSalaryBoundary(){
        val date=start.plusDays(4)
        val prior=start.minusMonths(1)
        val s=Snapshot(entries=listOf(
            entry(event("now",date,40000)),
            entry(event("prior-early",prior,30000)),
            entry(event("prior-late",start.minusDays(1),90000)),
            entry(event("return",date,10000,Kind.REFUND,"prior-early")),
            entry(event("future-return",date.plusDays(1),5000,Kind.REFUND,"prior-early"))
        ))
        val report=Insights.report(s,"INR",null,Period.SALARY,date,zone,salaryDay=7)
        assertEquals(DateRange(start,date),report.range)
        assertEquals(DateRange(prior,prior.plusDays(4)),report.comparisonRange)
        assertEquals(20000L,report.previousNet)
        assertEquals(40000L,report.totals.net)
    }

    @Test fun comparisonDoesNotSpillIntoAnotherCycleWhenPrecedingCycleIsShorter(){
        val salary=RecurringCycle(31)
        val day=LocalDate.of(2027,3,30)
        val start=salary.containing(day).start
        val s=Snapshot(entries=listOf(entry(event("now",day,60000)),
            entry(event("preceding",salary.previous(salary.containing(day)).start,30000))))
        val report=Insights.report(s,"INR",null,Period.SALARY,day,zone,salaryDay=31)
        assertEquals(DateRange(start,day),report.range)
        assertNull(report.comparisonRange)
        assertNull(report.previousNet)
        val previous=Insights.report(s,"INR",null,Period.PREVIOUS_SALARY,day.plusDays(1),zone,salaryDay=31)
        assertNull(previous.previousNet)
    }

    @Test fun historicalCycleTripScopeKeepsLinkedRefundAndDistinguishesNoRecordedPurchases(){
        val purchase=event("trip",start,30000).copy(trip="Road")
        val s=Snapshot(entries=listOf(entry(purchase),entry(event("other",start,40000)),
            entry(event("refund",today,30000,Kind.REFUND,purchase.sourceId))))
        val rows=AdvancedInsights.cycles(s,"INR","Road",today,cycle,zone)
        assertEquals(0L,rows.last().net)
        assertEquals(1,rows.last().count)
        assertTrue(rows.dropLast(1).all{it.count==0})
    }
}
