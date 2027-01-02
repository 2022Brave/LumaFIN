package com.lumafin.app.ledger

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ObservedReportingAndMerchantTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val today=LocalDate.of(2027,1,18)
    private val now=today.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun entry(id:String,day:LocalDate,minor:Long=50000,kind:Kind=Kind.PURCHASE,
                      original:String?=null,category:String="Food"):Entry {
        val e=Evidence(Source.MANUAL,id,kind,minor,party="Example Cafe",epochMillis=day.atStartOfDay(zone).toInstant().toEpochMilli(),
            originalId=original,category=category)
        return Entry(id,e,listOf(e))
    }

    @Test fun futureRefundsDoNotReduceObservedTotalsAndHistoricalLateRefundsStillApply(){
        val purchaseDay=today.minusDays(10)
        val range=DateRange(purchaseDay,purchaseDay)
        val s=Snapshot(entries=listOf(entry("purchase",purchaseDay),entry("known",today,10000,Kind.REFUND,"purchase"),
            entry("future",today.plusDays(1),20000,Kind.REFUND,"purchase"),
            entry("planned",today.plusDays(2))))
        val report=Insights.report(s,"INR",null,Period.CUSTOM,today,zone,custom=range)
        assertEquals(40000L,report.totals.net)
        assertEquals(40000L,report.categories.single().minor)
        assertEquals(40000L,report.trend.single().minor)
        assertEquals(report.totals,Insights.dayDetails(s,"INR",null,purchaseDay,zone,today).totals)
        assertEquals(40000L,ReportRows.scoped(s,range,zone,today).sumOf{it.netExpenseMinor})
        assertEquals(40000L,AdvancedInsights.months(s,"INR",null,today,zone).last().net)
        assertEquals(20000L,Insights.report(s,"INR",null,Period.CUSTOM,today.plusDays(1),zone,custom=range).totals.net)
        assertEquals(4,s.entries.size)
    }

    @Test fun forecastsAndCategoryBudgetIgnoreFutureDatedRefunds(){
        val rows=mutableListOf<Entry>()
        for(back in 1L..3L){
            val month=YearMonth.from(today).minusMonths(back)
            for(d in listOf(1,4,7,10,15,21,24,27))rows+=entry("past-$back-$d",month.atDay(d),10000)
        }
        for(d in listOf(1,4,7,10))rows+=entry("cur-$d",today.withDayOfMonth(d),10000)
        val base=Snapshot(entries=rows,categoryBudgets=listOf(CategoryBudget("Food","INR",50000)))
        val dirty=base.copy(entries=rows+entry("future-refund",today.plusDays(1),10000,Kind.REFUND,"cur-1")+
            entry("future-history",today.plusDays(2),10000,Kind.REFUND,"past-1-21"))
        val forecast=SpendingForecast.breakdown(base,"INR",today,zone)
        assertNotNull(forecast)
        assertEquals(forecast,SpendingForecast.breakdown(dirty,"INR",today,zone))
        assertEquals(SpendingForecast.pacePreview(base,"INR",today,zone),SpendingForecast.pacePreview(dirty,"INR",today,zone))
        assertEquals(MonthlyBudgets.progress(base,"INR",today,zone),MonthlyBudgets.progress(dirty,"INR",today,zone))
    }

    @Test fun entirelyFutureRangeCannotExportObservedSpending(){
        val s=Snapshot(entries=listOf(entry("future",today.plusDays(1))))
        val range=DateRange(today.plusDays(1),today.plusDays(2))
        assertTrue(ReportRows.scoped(s,range,zone,today).isEmpty())
        assertTrue(ReportRows.scoped(s,null,zone,today).isEmpty())
        assertTrue(Insights.report(s,"INR",null,Period.ALL,today,zone).recentDays.isEmpty())
        assertEquals(1,s.entries.size)
    }

    @Test fun conflictingExplicitMerchantLabelsCannotPostFromSmsOrReceipt(){
        val raw="UPI payment successful INR 500\nAmount paid: ₹500\nMerchant: Example Cafe\nSeller: Example Pharmacy\nUPI Ref: 123456789012"
        val sms=BankSms.assess("AD-HDFCBK-S",raw,"sms",now,setOf("AD-HDFCBK-S"))
        assertEquals(AlertReason.IDENTITY_CONFLICT,sms.reason)
        assertNull(sms.evidence)
        assertTrue(ReceiptDetails.conflictingMerchants(raw))
        assertEquals("",ReceiptDetails.suggest(raw).merchant)
        val receipt=ReceiptCapture("b".repeat(64),Source.RECEIPT,raw,"image/png",now)
        assertNull(receipt.evidence())
        val s=Ledger.captureReceipt(Snapshot(),receipt).snapshot
        assertTrue(s.entries.isEmpty())
        assertEquals(listOf(receipt),s.receipts)
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(raw)))
    }

    @Test fun repeatedConsistentMerchantLabelIsNotAnIdentityConflict(){
        val raw="UPI payment successful INR 500\nMerchant: Example Cafe\nSeller: example cafe\nUPI Ref: 123456789012"
        assertFalse(ReceiptDetails.conflictingMerchants(raw))
        assertFalse(BankSms.assess("AD-HDFCBK-S",raw,"sms",now,setOf("AD-HDFCBK-S")).reason==AlertReason.IDENTITY_CONFLICT)
        assertTrue(ReceiptDetails.conflictingMerchants("Merchant: Example Cafe; Merchant: Example Pharmacy"))
    }
}
