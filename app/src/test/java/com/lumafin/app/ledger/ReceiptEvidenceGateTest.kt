package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ReceiptEvidenceGateTest {
    private val now=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private val zone=ZoneId.of("Asia/Kolkata")
    private val paid="Paytm\nPaid successfully\nAmount paid: ₹500\nMerchant: Example Cafe\nUPI Ref No: 123456789012"
    private fun capture(text:String)=ReceiptCapture("b".repeat(64),Source.RECEIPT,text,"image/png",now)

    @Test fun alternateExplicitPendingOrReversedCannotBePromoted(){
        for(status in listOf("Payment pending","Payment processing","Payment failed","Payment reversed")){
            val other=paid.replace("Paid successfully",status)
            assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(paid,other),at=now))
            assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(other,paid),at=now))
        }
        assertEquals(paid,ReceiptRecognition.choose(listOf("Example Cafe",paid),at=now))
        assertNull(capture(paid+"\nPayment pending").evidence())
    }

    @Test fun documentCannotBorrowPaymentProofFromCaptionOrMultiplePages(){
        val invoice="Grand total: ₹500\nMerchant: Example Cafe"
        val madePaid=ReceiptRecognition.document(listOf(invoice),"Paid successfully",now)
        assertTrue(madePaid.contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(emptyList(),paid,now).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(listOf(paid,paid),at=now).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(listOf("Paid successfully","Amount paid: ₹500"),at=now).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(listOf(paid,""),at=now).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(listOf(paid),"Amount paid: ₹600",now).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.document(listOf(paid+"\n"+"A".repeat(12000)),at=now).contains(ReceiptRecognition.CONFLICT))
        assertEquals(paid,ReceiptRecognition.document(listOf(paid),at=now))
        assertFalse(ReceiptRecognition.document(listOf(paid,"Thank you for visiting"),at=now).contains(ReceiptRecognition.CONFLICT))
    }

    @Test fun conflictingPrintedTimeIsNotMissingTime(){
        val a="Payment time: 2026-12-29 10:00"
        val b="Payment time: 2026-12-29 11:00"
        assertEquals(PaymentTimeAssessment(),ReceiptTimes.assess(paid,now,zone))
        assertNotNull(ReceiptTimes.assess(paid+"\n"+a,now,zone).epochMillis)
        assertTrue(ReceiptTimes.assess(paid+"\n"+a+"\n"+b,now,zone).conflict)
        assertTrue(ReceiptTimes.assess(paid+"\nPayment time: 2026-12-29 25:00",now,zone).conflict)
        assertNull(capture(paid+"\n"+a+"\n"+b).evidence())
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(paid+"\n"+a+"\n"+b,paid),at=now))
        val alert="INR 500 spent on HDFC Credit Card ending 1234 at Example Cafe. "+a+"\n"+b
        val assessed=BankSms.assess("HDFCBK",alert,"test",now,setOf("HDFCBK"))
        assertEquals(AlertReason.TIME_CONFLICT,assessed.reason)
        assertNull(assessed.evidence)
        assertNotNull(SmsIntelligence.observations("HDFCBK",alert,"test",now,assessed).unresolved)
        val notification=PaymentNotification.assess("net.one97.paytm","Payment",alert,"notice",now,setOf("net.one97.paytm"))
        assertNull(notification.event)
        assertNotNull(notification.unresolved)
    }

    @Test fun retainedPaymentTimeSurvivesTimezoneChangeWithoutRelaxingConflictGate(){
        val captured=Instant.parse("2026-12-29T08:00:00Z").toEpochMilli()
        val text=paid+"\nPaid at 01:00 PM, 29 Dec 2026"
        val original=Instant.parse("2026-12-29T07:30:00Z").toEpochMilli()
        assertEquals(original,ReceiptTimes.paymentTime(text,captured,zone))
        val utc=ZoneId.of("UTC")
        assertTrue(ReceiptTimes.assess(text,captured,utc).conflict)
        assertEquals(original,ReceiptTimes.assessCapture(text,captured,original,utc).epochMillis)
        assertEquals(original,ReceiptTimes.assessCapture(text,captured,original,ZoneId.of("America/New_York")).epochMillis)
        val c=ReceiptCapture("c".repeat(64),Source.RECEIPT,text,"image/png",captured,original)
        assertEquals(original,c.evidence()!!.epochMillis)
        assertTrue(ReceiptTimes.assessCapture(text,captured,null,utc).conflict)
        assertTrue(ReceiptTimes.assessCapture(text+"\nPayment time: 2026-12-29 14:00",captured,original,utc).conflict)
        assertTrue(ReceiptTimes.assessCapture(paid+"\nPaid at 01:00 PM, 31 Feb 2026",captured,original,utc).conflict)
        assertTrue(ReceiptTimes.assessCapture(text,captured,original-86_400_000L,utc).conflict)
        assertNull(c.copy(text=text+"\nPayment time: 2026-12-29 14:00").evidence())
    }

    @Test fun earlierOcrConflictStaysOutsideLedgerOnRetry(){
        val saved=Ledger.captureReceipt(Snapshot(),capture(ReceiptRecognition.CONFLICT)).snapshot
        val retry=Ledger.captureReceipt(saved,capture(paid))
        assertEquals(Outcome.REVIEW,retry.outcome)
        assertEquals(saved,retry.snapshot)
        assertTrue(retry.snapshot.entries.isEmpty())
        assertEquals(1,Ledger.unresolvedReceipts(retry.snapshot).size)
        assertEquals(0L,Ledger.totals(retry.snapshot,"INR").net)
    }
}
