package com.lumafin.app.ledger

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class AlertIdentityAndTimeTest {
    private val at=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private val paid=Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
    private val sender="AD-HDFCBK-S"
    private fun assess(raw:String)=BankSms.assess(sender,raw,"synthetic-alert",at,setOf(sender))
    private fun purchase(id:String,time:Long,status:Status=Status.SETTLED,origin:TimeOrigin=TimeOrigin.PAYMENT)=
        Evidence(Source.SMS,id,Kind.PURCHASE,50000,party="Example Shop",epochMillis=time,status=status,
            reference="upi:123456789012",payment=PaymentMetadata(timeOrigin=origin,outgoing=true))

    @Test fun recognizesExplicitExtendedUpiReferenceLabelsWithoutGuessing(){
        for(label in listOf("UPI transaction reference number","UPI txn ref. no.","UPI transaction reference ID")){
            assertEquals("upi:123456789012",PaymentReference.extract("$label: 123456789012"))
        }
        assertEquals("",PaymentReference.extract("UPI transaction reference number: 12345678901234"))
        assertEquals("",PaymentReference.extract("Order reference number: 123456789012; UPI"))
    }

    @Test fun checksInlineAndLabelledPrintedTimeTogether(){
        val raw="INR 500 spent on HDFC Credit Card ending 1234 at Example Shop on 2026-12-29 at 12:00. Transaction time: 2026-12-29 14:30."
        val conflict=assess(raw)
        assertEquals(AlertReason.TIME_CONFLICT,conflict.reason)
        assertNull(conflict.evidence)
        val matched=assess(raw.replace("14:30","12:00"))
        assertEquals(AlertReason.RECOGNIZED,matched.reason)
        assertEquals(TimeOrigin.PAYMENT,matched.evidence!!.payment.timeOrigin)
    }

    @Test fun conflictingMaskedIdentifiersAreNotSilentlyDropped(){
        val raw="INR 500 spent on HDFC credit card ending 1234 at Example Shop. Card ending 9876."
        val result=assess(raw)
        assertEquals(AlertReason.IDENTITY_CONFLICT,result.reason)
        assertNull(result.evidence)
        assertNotNull(SmsIntelligence.observations(sender,raw,"synthetic-alert",at,result).unresolved)
        val notification=PaymentNotification.assess("com.phonepe.app","",raw,"synthetic",at,setOf("com.phonepe.app"))
        assertNotNull(notification.unresolved)
        assertNull(notification.event)
        assertEquals("1234",PaymentDetails.parse(raw.replace("9876","34"),TimeOrigin.SMS).cardSuffix)
        val receipt="Payment successful\nAmount paid: ₹500\nMerchant: Example Shop\nCard ending 1234\nCard ending 9876"
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(receipt),at=at))
        assertNull(ReceiptCapture("a".repeat(64),Source.RECEIPT,receipt,"image/png",at).evidence())
    }

    @Test fun twoDifferentSettledPrintedTimesNeverChooseAnAutomaticBatchWinner(){
        val a=purchase("first",paid)
        val b=purchase("second",paid+120_000)
        for(rows in listOf(listOf(a,b),listOf(b,a))){
            val result=Ledger.captureAlerts(Snapshot(),rows).snapshot
            assertTrue(result.entries.isEmpty())
            assertEquals(2,result.reviews.size)
            assertTrue(result.reviews.none{it.canKeepSeparate})
            assertEquals(0L,Ledger.totals(result,"INR").net)
            assertEquals(result,Ledger.captureAlerts(result,rows).snapshot)
        }
        val posted=Ledger.captureAlerts(Snapshot(),listOf(a)).snapshot
        val later=Ledger.captureAlerts(posted,listOf(b)).snapshot
        assertEquals(posted.entries,later.entries)
        assertEquals(50000L,Ledger.totals(later,"INR").net)
        assertEquals(1,later.reviews.size)
        assertFalse(later.reviews.single().canKeepSeparate)
    }

    @Test fun timestampPrecisionAndOrdinaryPendingLifecycleRemainCompatible(){
        val a=purchase("a",paid)
        val withinMinute=purchase("b",paid+30_000)
        val capturedLater=purchase("c",paid+720_000,origin=TimeOrigin.SMS)
        val confirmed=Ledger.captureAlerts(Snapshot(),listOf(a,withinMinute,capturedLater)).snapshot
        assertEquals(1,confirmed.entries.size)
        assertEquals(3,confirmed.entries.single().evidence.size)
        assertEquals(paid,confirmed.entries.single().canonical.epochMillis)
        assertEquals(50000L,Ledger.totals(confirmed,"INR").net)
        val pending=purchase("pending",paid-120_000,Status.PENDING)
        val settled=Ledger.captureAlerts(Snapshot(),listOf(pending,a)).snapshot
        assertEquals(50000L,Ledger.totals(settled,"INR").net)
        assertEquals(1,settled.entries.size)
        assertTrue(settled.reviews.isEmpty())
    }
}
