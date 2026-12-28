package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AutomaticCaptureTest {
    private val now=Instant.parse("2026-12-28T08:00:00Z").toEpochMilli()
    private val screenshot="Paid Successfully\nAmount\n₹42\nRupees Forty Two Only\nFood Edit\nTo\nExample Cafe\nFrom\nExample Account\nPaid at 01:00 PM, 28 Dec 2026"
    private fun capture(text:String=screenshot)=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/jpeg",now,
        ReceiptTimes.paymentTime(text,now,ZoneId.of("Asia/Kolkata")))
    @Test fun paidMerchantReceiptAutomaticallyPostsAndReplaysOnce() {
        val c=capture()
        val r=Ledger.captureReceipt(Snapshot(),c)
        assertEquals(Outcome.ADDED,r.outcome)
        assertEquals(4200L,Ledger.totals(r.snapshot,"INR").net)
        assertEquals("Example Cafe",r.snapshot.entries.single().canonical.party)
        assertEquals("Food",r.snapshot.entries.single().canonical.category)
        assertEquals(Instant.parse("2026-12-28T07:30:00Z").toEpochMilli(),c.paymentAt!!)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(r.snapshot,c).outcome)
        assertEquals(1,r.snapshot.receipts.size)
    }
    @Test fun batchReceiptOutcomesDoNotDoubleCountOrAbandonValidItems() {
        var s=Snapshot()
        val original=capture()
        val recorded=Ledger.captureReceipt(s,original)
        s=recorded.snapshot
        assertEquals(Outcome.ADDED,recorded.outcome)
        val duplicate=Ledger.captureReceipt(s,original)
        s=duplicate.snapshot
        assertEquals(Outcome.DUPLICATE,duplicate.outcome)
        val unclear=Ledger.captureReceipt(s,capture("Unclear image"))
        s=unclear.snapshot
        assertEquals(Outcome.REVIEW,unclear.outcome)
        // An unreadable original is still saved for correction; an invalid
        // document fails at ingestion and never changes the ledger.
        val counts=ReceiptBatchCounts().add(ReceiptImportOutcome.RECORDED)
            .add(ReceiptImportOutcome.DUPLICATE).add(ReceiptImportOutcome.REVIEW)
            .add(ReceiptImportOutcome.FAILED)
        assertEquals(4,counts.completed)
        assertEquals(1,counts.recorded)
        assertEquals(1,counts.duplicate)
        assertEquals(1,counts.review)
        assertEquals(1,counts.failed)
        assertEquals(0,counts.linked)
        assertEquals(4200L,Ledger.totals(s,"INR").net)
        assertEquals(2,s.receipts.size)
        assertEquals(1,s.entries.size)
        assertEquals(5,counts.add(ReceiptImportOutcome.LINKED).completed)
    }
    @Test fun unknownOrUnreadableReceiptStillSavedWithoutSpending() {
        val transfer=capture(screenshot.replace("Food Edit","Money Transfer"))
        val s=Ledger.captureReceipt(Snapshot(),transfer).snapshot
        assertEquals(1,s.reviews.size)
        val next=Ledger.captureReceipt(s,capture("Unclear image")).snapshot
        assertEquals(2,next.receipts.size)
        assertEquals(0L,Ledger.totals(next,"INR").net)
    }
    @Test fun duplicateReceiptAgainstCardSmsStaysInReview() {
        val e=BankSms.candidate("AD-HDFCBK-S","INR 42 spent on your credit card at Cafe","id",now,setOf("AD-HDFCBK-S"))!!
        val s=Ledger.captureAlerts(Snapshot(),listOf(e)).snapshot
        assertEquals(4200L,Ledger.totals(s,"INR").net)
        val next=Ledger.captureReceipt(s,capture()).snapshot
        assertEquals(4200L,Ledger.totals(next,"INR").net)
        assertEquals(1,next.reviews.size)
    }
    @Test fun cardBillPaymentNeverDoublesExpense() {
        val p=Evidence(Source.SMS,"p",Kind.PURCHASE,50000,party="Cafe",epochMillis=now)
        val b=Evidence(Source.SMS,"b",Kind.CARD_SETTLEMENT,50000,party="Bank",epochMillis=now)
        val s=Ledger.captureAlerts(Snapshot(),listOf(p,b)).snapshot
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
        assertEquals(Outcome.DUPLICATE,Ledger.captureAlerts(s,listOf(p,b)).outcome)
    }
    @Test fun editsPreserveIdentityEvidenceAndRefundIntegrity() {
        val s=Ledger.captureReceipt(Snapshot(),capture()).snapshot
        val entry=s.entries.single()
        val changed=Ledger.edit(s,entry.id,entry.canonical,entry.canonical.copy(party="Cafe corrected",minor=5000)).snapshot
        assertEquals(entry.id,changed.entries.single().id)
        assertEquals(2,changed.entries.single().evidence.size)
        assertEquals(5000L,Ledger.totals(changed,"INR").net)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(changed,capture()).outcome)
        val refund=Evidence(Source.MANUAL,"refund",Kind.REFUND,3000,party="Cafe",epochMillis=now,originalId=entry.id)
        val refunded=Ledger.ingest(changed,refund).snapshot
        val after=refunded.entries.first()
        assertThrows(IllegalArgumentException::class.java) { Ledger.edit(refunded,after.id,after.canonical,after.canonical.copy(minor=1000)) }
    }
    @Test fun financialHeaderDetectionIsOptInAndBounded() {
        assertTrue(BankSms.senderAllowed("AD-HDFCBK-S",emptySet(),true))
        assertFalse(BankSms.senderAllowed("AD-HDFCBK-S",emptySet(),false))
        assertFalse(BankSms.senderAllowed("AD-HDFCBKX-S",emptySet(),true))
        assertFalse(BankSms.senderAllowed("AD-HDFCBK-P",emptySet(),true))
        assertFalse(BankSms.senderAllowed("+919999999999",emptySet(),true))
    }
}
