package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ObservedPeriodAndCapture27Test {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val today=LocalDate.of(2027,1,1)
    private val start=LocalDate.of(2026,12,7)
    private val now=today.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun sms(text:String,id:String="sms")=BankSms.assess("AD-HDFCBK-S",text,id,now,setOf("AD-HDFCBK-S"))

    @Test fun malformedAmountCannotDisappearBesideValidAmount(){
        for(bad in listOf("INR 1,23","₹12.345","₹1.2.3","1,23 INR","₹500abc")){
            val text="Payment successful INR 500. $bad"
            assertEquals(text,"",SharedText.parse(text).amount)
            assertEquals(text,AlertReason.AMOUNT_UNCLEAR,sms(text).reason)
        }
        assertEquals("123456.78",SharedText.parse("Rs. 1,23,456.78 debited.").amount)
        assertEquals("500",SharedText.parse("INR 500. Paid successfully").amount)
        assertEquals("500",SharedText.parse("500 INR paid").amount)
    }

    @Test fun malformedReceiptLabelCannotFallbackToOtherValue(){
        for(bad in listOf("₹12.345","5,00","INR 1,23")){
            val raw="Payment successful\nAmount paid: $bad\nTotal paid: ₹500\nMerchant: Example Cafe"
            assertEquals(raw,"",ReceiptParser.parse(raw).amount)
            assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(raw,raw.replace(bad,"₹500"))))
            for(source in listOf(Source.RECEIPT,Source.SHARED_TEXT)){
                val c=ReceiptCapture(ReceiptParser.fingerprint(raw.toByteArray()),source,raw,"text/plain",now)
                assertNull(c.evidence())
                assertTrue(Ledger.captureReceipt(Snapshot(),c).snapshot.entries.isEmpty())
            }
        }
    }

    @Test fun futureOrNegatedActionCannotAutoPost(){
        for(text in listOf(
            "Card XX1234 has not been charged INR 500 at CAFE",
            "INR 500 will be credited to account",
            "UPI payment successful INR 500. Payment awaiting confirmation. Merchant: CAFE.",
            "UPI payment successful INR 500. Payment request. Merchant: CAFE."
        )){
            val e=sms(text).evidence!!
            assertNotEquals(text,Status.SETTLED,e.status)
            assertEquals(0L,Ledger.totals(Ledger.captureAlerts(Snapshot(),listOf(e)).snapshot,"INR").net)
        }
        assertEquals(Status.PENDING,sms("INR 500 not yet debited").evidence!!.status)
        assertFalse(ReceiptParser.explicitSuccess("Payment successful\nAmount paid: ₹500\nPayment awaiting confirmation"))
    }

    @Test fun labelledWalletPurchaseAndTopupAreDifferent(){
        val e=sms("Wallet payment successful INR 500. Merchant: Example Cafe.").evidence!!
        assertEquals(Kind.PURCHASE,e.kind)
        val top=sms("Wallet recharged INR 500. Merchant: Example Cafe.","topup").evidence!!
        assertEquals(Kind.WALLET_TOPUP,top.kind)
        val s=Ledger.captureAlerts(Snapshot(),listOf(e,top)).snapshot
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
    }

    private fun row(id:String,day:LocalDate,minor:Long,kind:Kind=Kind.PURCHASE,original:String?=null):Entry{
        val e=Evidence(Source.MANUAL,id,kind,minor,party="Example",epochMillis=day.atStartOfDay(zone).toInstant().toEpochMilli(),originalId=original)
        return Entry(id,e,listOf(e))
    }
    @Test fun salaryComparisonAndChartsStopAtToday(){
        val priorStart=LocalDate.of(2026,11,7)
        val priorEnd=LocalDate.of(2026,12,2)
        val s=Snapshot(entries=listOf(row("now",start,50000),row("future",today.plusDays(1),90000),
            row("prior-first",priorStart,30000),row("prior-last",priorEnd,10000),
            row("before-prior",priorStart.minusDays(1),80000),
            row("after-matched-days",priorEnd.plusDays(1),60000),
            row("prior-tail",start.minusDays(1),90000),
            row("settlement",today,50000,Kind.CARD_SETTLEMENT),row("refund",today.plusDays(2),10000,Kind.REFUND,"now")))
        val r=Insights.report(s,"INR",null,Period.SALARY,today,zone,7)
        assertEquals(DateRange(start,today),r.range)
        assertEquals(DateRange(start,LocalDate.of(2027,1,6)),r.requestedRange)
        assertEquals(DateRange(priorStart,priorEnd),r.comparisonRange)
        assertEquals(r.range!!.days,r.comparisonRange!!.days)
        assertEquals(50000L,r.totals.net)
        assertEquals(40000L,r.previousNet)
        assertEquals(today,r.recentDays.last().day)
        assertEquals(today,r.trend.last().through)
        assertEquals(r.totals.net,r.trend.sumOf{it.minor})
        assertEquals(r.totals.net,MonthlyBudgets.progress(s.copy(categoryBudgets=listOf(CategoryBudget("Other","INR",100000))),"INR",today,zone,RecurringCycle(7)).single().spent)
        val future=Insights.report(s,"INR",null,Period.CUSTOM,today,zone,custom=DateRange(today.plusDays(1),today.plusDays(3)))
        assertNull(future.range)
        assertEquals(0L,future.totals.net)
        assertTrue(future.recentDays.isEmpty())
    }
}
