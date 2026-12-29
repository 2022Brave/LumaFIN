package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class LowFrictionCaptureTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val now=Instant.parse("2026-12-29T08:00:00Z").toEpochMilli()
    // Synthetic fixture modeled on a successful UPI share layout, not a user's actual payment.
    private val receipt="Paytm\nPaid Successfully\n₹10\nRupees Ten Only\nTo: Example Cafe\nUPI ID: example@bank\nFrom: Example account\nHDFC Bank RuPay Credit\nCard - XX42\nUPI Ref No: 123456789012\n09:36 AM, 29 Dec 2026"
    private fun make(text:String=receipt)=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/png",now,ReceiptTimes.paymentTime(text,now,zone))
    private fun sms(text:String,id:String="sms")=BankSms.candidate("AD-HDFCBK-S",text,id,now,setOf("AD-HDFCBK-S"))!!
    @Test fun completePaytmLayoutReadyForOneTapSort(){
        val c=make()
        val e=c.evidence()!!
        assertEquals(1000L,e.minor)
        assertEquals("Example Cafe",e.party)
        assertEquals("Paytm",e.payment.app)
        assertEquals(PaymentMode.UPI,e.payment.mode)
        assertEquals("42",e.payment.cardSuffix)
        assertTrue(e.payment.card.contains("HDFC",true))
        assertEquals(TimeOrigin.PAYMENT,e.payment.timeOrigin)
        assertEquals(Instant.parse("2026-12-29T04:06:00Z").toEpochMilli(),e.epochMillis)
        val initial=Ledger.captureReceipt(Snapshot(),c).snapshot
        assertTrue(Ledger.readyToSort(initial.reviews.single()))
        assertEquals(0L,Ledger.totals(initial,"INR").net)
        val result=Ledger.sortReview(initial,initial.reviews.single().id,"Chai")
        assertEquals(1000L,Ledger.totals(result.snapshot,"INR").net)
        assertEquals("Chai",result.snapshot.entries.single().canonical.category)
        assertEquals(1,result.snapshot.receipts.size)
    }
    @Test fun matchingSmsAndReceiptCountOnceAfterSort(){
        val alert=sms("INR 10 debited via UPI Ref No: 123456789012. Credit Card ending 0042")
        val c=make()
        val saved=Ledger.captureReceipt(Ledger.captureAlerts(Snapshot(),listOf(alert)).snapshot,c).snapshot
        assertEquals(2,saved.reviews.size)
        val sort=Ledger.sortReview(saved,saved.reviews.first{it.evidence.source==Source.RECEIPT}.id,"Coffee").snapshot
        assertEquals(1000L,Ledger.totals(sort,"INR").net)
        assertEquals(2,sort.entries.single().evidence.size)
        assertTrue(sort.reviews.isEmpty())
        assertEquals(Outcome.DUPLICATE,Ledger.captureAlerts(sort,listOf(alert)).outcome)
    }
    @Test fun explicitMerchantWithoutCategoryAutoPostsAndSorts(){
        val c=make(receipt.replace("To: Example Cafe","Merchant: Example Merchant"))
        val s=Ledger.captureReceipt(Snapshot(),c).snapshot
        assertEquals(1000L,Ledger.totals(s,"INR").net)
        val sorted=Ledger.sortEntry(s,s.entries.single().id,"Parking").snapshot
        assertEquals("Parking",sorted.entries.single().canonical.category)
        assertEquals(s.entries.single().id,sorted.entries.single().id)
    }
    @Test fun incomingFailedAndBillNeverInQuickSort(){
        val alerts=listOf(sms("INR 10 credited via UPI","credit"),sms("Payment failed INR 10","failed"),sms("Your credit card bill paid INR 500","bill"))
        val s=Ledger.captureAlerts(Snapshot(),alerts).snapshot
        assertTrue(s.reviews.none(Ledger::readyToSort))
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
    }
    @Test fun noPromoOrCompetingAmountAndNoInventedCardSuffix(){
        assertEquals("",ReceiptParser.parse("Paid Successfully\n₹100\nCashback ₹50").amount)
        assertEquals("",ReceiptParser.parse("Paid Successfully\n₹100\n₹50").amount)
        assertEquals("",PaymentDetails.parse("Account XX1234 paid INR 10",TimeOrigin.SMS).cardSuffix)
        assertEquals("",PaymentDetails.parse("Credit card 1234567890123456",TimeOrigin.SMS).cardSuffix)
        assertEquals("1234",PaymentDetails.parse("Credit card ending 1234",TimeOrigin.SMS).cardSuffix)
        assertEquals("10",ReceiptParser.parse("Money Sent ✅\n₹10").amount)
    }
    @Test fun notificationPackageFillsAppAndTimestampFallback(){
        val e=PaymentNotification.candidate("net.one97.paytm","Payment successful","INR 10 paid via UPI","id",now,setOf("net.one97.paytm"))!!
        assertEquals("Paytm",e.payment.app)
        assertEquals(TimeOrigin.NOTIFICATION,e.payment.timeOrigin)
        assertTrue(e.payment.outgoing)
    }
    @Test fun rescanningExistingUneditedSmsEnrichesWithoutDuplicating(){
        val e=sms("INR 10 debited via UPI")
        val original=e.copy(payment=PaymentMetadata())
        val s=Ledger.captureAlerts(Snapshot(),listOf(original)).snapshot
        val updated=Ledger.captureAlerts(s,listOf(e)).snapshot
        assertEquals(1,updated.reviews.size)
        assertTrue(Ledger.readyToSort(updated.reviews.single()))
    }
}
