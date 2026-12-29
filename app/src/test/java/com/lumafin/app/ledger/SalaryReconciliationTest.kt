package com.lumafin.app.ledger

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class SalaryReconciliationTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val dec=LocalDate.of(2026,12,7)
    private val jan=LocalDate.of(2027,1,7)
    private val now=dec.plusDays(10).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun sms(id:String,body:String,sender:String="AD-HDFCBK-S",at:Long=now):Evidence =
        requireNotNull(BankSms.candidate(sender,body,id,at,setOf(sender)))

    @Test fun cycleBoundariesAndExclusiveSmsEnd(){
        val range=ReportPeriods.salary(dec,7)
        assertEquals(DateRange(dec,jan.minusDays(1)),range)
        assertEquals(range,ReportPeriods.salary(jan.minusDays(1),7))
        assertEquals(jan,ReportPeriods.salary(jan,7).start)
        assertEquals(range,ReportPeriods.salary(jan,7,true))
        assertEquals(LocalDate.of(2027,2,28),ReportPeriods.salary(LocalDate.of(2027,2,28),31).start)
        val (lower,upper)=ReportPeriods.bounds(range,zone)
        assertEquals(dec.atStartOfDay(zone).toInstant().toEpochMilli(),lower)
        assertEquals(jan.atStartOfDay(zone).toInstant().toEpochMilli(),upper)
    }

    @Test fun threeSourcesOneSettlementInAnyOrder(){
        val debit=sms("debit","INR 500 debited via UPI. UPI ref 123456789012")
        val app=sms("app","Credit card bill payment successful INR 500 via Amazon Pay UPI ref 123456789012","APP")
        val issuer=sms("issuer","Payment received for your PNB credit card INR 500. Card ending 1234","PNBSMS",now+86400000L)
        assertEquals(Kind.UNKNOWN,debit.kind)
        assertEquals(Kind.CARD_SETTLEMENT,app.kind)
        assertEquals(Kind.CARD_SETTLEMENT,issuer.kind)
        assertEquals("Amazon Pay",app.payment.app)
        for(order in listOf(listOf(debit,app,issuer),listOf(issuer,debit,app),listOf(app,issuer,debit))){
            var s=Ledger.captureAlerts(Snapshot(),order).snapshot
            // Different reference/no shared reference cannot auto-merge. If issuer arrived
            // first, confirm the app settlement then repeat reconciliation of the debit.
            while(s.reviews.any{it.candidates.isNotEmpty()}){
                val r=s.reviews.first{it.candidates.isNotEmpty()}
                val resolved=Ledger.resolve(s,r.id,targetId=r.candidates.first()).snapshot
                assertNotEquals(s,resolved)
                s=resolved
            }
            // In the issuer-first case an unknown debit can require explicit confirmation
            // if the app reference was still in review at initial import.
            assertEquals(1,s.entries.size)
            assertEquals(0,s.reviews.size)
            assertEquals(3,s.entries.single().evidence.size)
            assertEquals(50000L,Ledger.totals(s,"INR").movement)
            assertEquals(0L,Ledger.totals(s,"INR").net)
            assertEquals(Outcome.DUPLICATE,Ledger.captureAlerts(s,order).outcome)
        }
    }

    @Test fun NovemberPurchaseNotDecemberExpenseAndActivityRespectsSameDates(){
        val original=Evidence(Source.MANUAL,"nov",Kind.PURCHASE,50000,party="Cafe",
            epochMillis=dec.minusDays(10).atStartOfDay(zone).toInstant().toEpochMilli())
        val paid=sms("bill","Credit card bill paid INR 500")
        val s=Ledger.captureAlerts(Ledger.ingest(Snapshot(),original).snapshot,listOf(paid)).snapshot
        val current=Insights.report(s,"INR",null,Period.SALARY,jan.minusDays(1),zone,salaryDay=7)
        assertEquals(0L,current.totals.net)
        assertEquals(50000L,current.totals.movement)
        assertEquals(50000L,Insights.report(s,"INR",null,Period.PREVIOUS_SALARY,jan.minusDays(1),zone).totals.net)
        assertEquals(listOf("bill"),Insights.filteredHistory(s,"",HistoryFilter.ALL,current.range,zone).map{it.canonical.sourceId})
    }

    @Test fun sameAmountWithoutSharedReferenceNeverAutoMerges(){
        val a=sms("a","Credit card bill payment successful INR 500 UPI ref 123456789012")
        val b=sms("b","Credit card bill payment successful INR 500 UPI ref 123456789013")
        val s=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        assertEquals(1,s.entries.size)
        assertEquals(1,s.reviews.size)
        val separate=Ledger.resolve(s,s.reviews.single().id,keepSeparate=true).snapshot
        assertEquals(2,separate.entries.size)
        assertEquals(100000L,Ledger.totals(separate,"INR").movement)
    }

    @Test fun uncertainDebitNearSettlementCannotBeQuickSortedAsPurchase(){
        val debit=sms("debit","INR 500 debited through UPI")
        val bill=sms("bill","Credit card bill paid INR 500")
        val s=Ledger.captureAlerts(Snapshot(),listOf(debit,bill)).snapshot
        assertEquals(1,s.entries.size)
        assertFalse(Ledger.readyToSort(s.reviews.single()))
        val linked=Ledger.resolve(s,s.reviews.single().id,targetId=s.entries.single().id).snapshot
        assertEquals(2,linked.entries.single().evidence.size)
        assertEquals(0L,Ledger.totals(linked,"INR").net)
    }
}
