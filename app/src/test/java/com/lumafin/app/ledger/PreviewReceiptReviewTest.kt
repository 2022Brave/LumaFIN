package com.lumafin.app.ledger

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PreviewReceiptReviewTest {
    private val at=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private fun receipt(amount:String="₹25",words:String="Twenty Five",merchant:String="Example Shop") =
        "Paytm\nPaid Successfully\n$amount\nRupees $words Only\nMerchant: $merchant\nUPI Ref No: 123456789012"
    private fun capture(raw:String)=ReceiptCapture("b".repeat(64),Source.RECEIPT,raw,"image/png",at)

    @Test fun conflictingMerchantsKeepAgreedAmountOnlyForManualReview(){
        val result=ReceiptRecognition.chooseForCapture(listOf(receipt(),receipt(merchant="Other Shop")),at)
        assertTrue(result.startsWith(ReceiptRecognition.CONFLICT))
        val fields=ReceiptRecognition.reviewFields(result,at)
        assertEquals(2,fields.passes)
        assertEquals("25",fields.amount)
        assertEquals("",fields.merchant)
        assertNull(capture(result).evidence())
        val saved=Ledger.captureReceipt(Snapshot(),capture(result))
        assertEquals(Outcome.REVIEW,saved.outcome)
        assertTrue(saved.snapshot.entries.isEmpty())
        assertEquals(1,Ledger.unresolvedReceipts(saved.snapshot).size)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(saved.snapshot,capture(result)).outcome)
        assertEquals(result,ReceiptRecognition.document(listOf(result),at=at))
        assertEquals(0,ReceiptRecognition.reviewFields(ReceiptRecognition.document(listOf(result,receipt()),at=at),at).passes)
    }

    @Test fun agreeingMetadataIsReviewOnlyAndCompetingReferenceStaysBlank(){
        val raw=ReceiptRecognition.chooseForCapture(listOf(receipt(),receipt(merchant="Other Shop")),at)
        val fields=ReceiptRecognition.reviewFields(raw,at)
        assertEquals("Paytm",fields.payment.app)
        assertEquals(PaymentMode.UPI,fields.payment.mode)
        assertEquals("upi:123456789012",fields.reference)
        assertFalse(fields.payment.outgoing)
        assertNull(capture(raw).evidence())
        val other=receipt().replace("123456789012","987654321098").replace("Paytm","PhonePe")
        val competing=ReceiptRecognition.reviewFields(ReceiptRecognition.chooseForCapture(listOf(receipt(),other),at),at)
        assertEquals("",competing.reference)
        assertEquals("",competing.payment.app)
        val internal=ReceiptRecognition.conflictText(listOf(receipt()+"\nPhonePe\nUPI Ref: 987654321098",receipt()))
        val internallyConflicted=ReceiptRecognition.reviewFields(internal,at)
        assertEquals("",internallyConflicted.reference)
        assertEquals("",internallyConflicted.payment.app)
    }

    @Test fun competingNumericAmountsRemainBlankEvenWithWrittenEvidence(){
        val raw=ReceiptRecognition.chooseForCapture(listOf(receipt(),receipt("₹35","Thirty Five")),at)
        val fields=ReceiptRecognition.reviewFields(raw,at)
        assertEquals("",fields.amount)
        assertEquals(listOf("25","35"),fields.writtenAmounts)
        assertNull(capture(raw).evidence())
        val glyph=ReceiptRecognition.chooseForCapture(listOf(receipt("725"),receipt()),at)
        assertEquals("",ReceiptRecognition.reviewFields(glyph,at).amount)
        assertNull(capture(glyph).evidence())
    }

    @Test fun explicitRetryEnrichesLegacyConflictButCannotPostOrResolveIt(){
        val old=Ledger.captureReceipt(Snapshot(),capture(ReceiptRecognition.CONFLICT)).snapshot
        val retry=Ledger.retainReceiptRetry(old,capture(receipt()))
        assertEquals(Outcome.REVIEW,retry.outcome)
        assertTrue(retry.snapshot.entries.isEmpty())
        assertEquals("25",ReceiptRecognition.reviewFields(retry.snapshot.receipts.single().text,at).amount)
        assertNull(retry.snapshot.receipts.single().evidence())
        assertEquals(old.receipts.single().capturedAt,retry.snapshot.receipts.single().capturedAt)
        assertEquals(retry.snapshot,Ledger.retainReceiptRetry(retry.snapshot,capture(receipt("₹35","Thirty Five"))).snapshot)
        assertEquals(Outcome.REVIEW,Ledger.captureReceipt(retry.snapshot,capture(receipt())).outcome)
    }

    @Test fun wrappedCurrencyAndReferenceAreRecognizedWithoutGuessing(){
        val raw=receipt("₹\n25").replace("UPI Ref No: 123456789012","UPI Ref No:\n123456789012\n12:00 PM, 29 Dec 2026")
        assertEquals("25",ReceiptParser.parse(raw).amount)
        assertEquals("upi:123456789012",PaymentReference.extract(raw))
        assertEquals(Instant.parse("2026-12-29T12:00:00Z").toEpochMilli(),ReceiptTimes.assess(raw,at,ZoneOffset.UTC).epochMillis)
        assertEquals("",ReceiptParser.parse(raw.replace("Twenty Five","Thirty Five")).amount)
    }

    @Test fun oversizedAlternativesCannotProduceFalseAgreement(){
        val raw=ReceiptRecognition.conflictText(listOf(receipt()+"\n"+"x".repeat(7000),receipt("₹35","Thirty Five")+"\n"+"y".repeat(7000)))
        assertTrue(raw.contains(ReceiptRecognition.CONFLICT))
        assertEquals(0,ReceiptRecognition.reviewFields(raw,at).passes)
        assertNull(capture(raw).evidence())
    }
}
