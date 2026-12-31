package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ReceiptIntegrityAndRetryTest {
    private val imported=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private val paid=Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
    private fun receipt(amount:String,words:String)="Paytm\nPaid Successfully\n$amount\nRupees $words Only\nTo: Example\nBakery\nUPI ID: test@bank\nUPI Ref No: 123456789012"
    private fun capture(text:String,payment:Long?=null)=ReceiptCapture("a".repeat(64),Source.RECEIPT,text,"image/png",imported,payment)

    @Test fun refusesRupeeGlyphMisreadAsSeven(){
        for((numeric,words) in listOf("720" to "Twenty","742" to "Forty Two","₹720" to "Twenty")){
            val raw=receipt(numeric,words)
            assertTrue(ReceiptParser.writtenAmountConflict(raw))
            assertEquals("",ReceiptParser.parse(raw).amount)
            assertNull(capture(raw).evidence())
            val result=Ledger.captureReceipt(Snapshot(),capture(raw))
            assertEquals(Outcome.REVIEW,result.outcome)
            assertTrue(result.snapshot.entries.isEmpty())
            assertTrue(result.snapshot.reviews.isEmpty()) // retained original, not quick-sortable
            assertEquals(1,Ledger.unresolvedReceipts(result.snapshot).size)
        }
    }
    @Test fun validatesWrittenProofAndDoesNotCorrectByGuessing(){
        val raw=receipt("₹20","Twenty")
        assertEquals("20",ReceiptParser.parse(raw).amount)
        assertEquals("Example Bakery",ReceiptDetails.suggest(raw).merchant)
        assertFalse(ReceiptParser.writtenAmountConflict(raw))
        assertTrue(ReceiptParser.writtenAmountConflict(receipt("₹20","Twentee")))
        assertTrue(ReceiptParser.writtenAmountConflict(receipt("₹20","Twenty")+"\nRupees Thirty Only"))
        assertEquals(listOf(12345678L),ReceiptWords.declarations("Rupees One Lakh Twenty Three Thousand Four Hundred Fifty Six and Seventy Eight Paise Only"))
        assertEquals(listOf(2000L),ReceiptWords.declarations("Rupees Twenty Only"))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(receipt("720","Twenty"),raw)))
    }
    @Test fun retryPreservesPreviouslyPrintedPaymentTimeAndIsIdempotent(){
        val first=Ledger.captureReceipt(Snapshot(),capture(receipt("720","Twenty"),paid)).snapshot
        val fresh=capture(receipt("₹20","Twenty"))
        val recovered=Ledger.captureReceipt(first,fresh).snapshot
        assertEquals(paid,recovered.receipts.single().paymentAt)
        val evidence=recovered.reviews.singleOrNull()?.evidence?:recovered.entries.single().canonical
        assertEquals(paid,evidence.epochMillis)
        assertEquals(TimeOrigin.PAYMENT,evidence.payment.timeOrigin)
        assertEquals(2000L,evidence.minor)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(recovered,fresh).outcome)
    }
    @Test fun contradictoryRetryDateCannotOverwriteOriginal(){
        val first=Ledger.captureReceipt(Snapshot(),capture("Unreadable",paid)).snapshot
        val retry=Ledger.captureReceipt(first,capture(receipt("₹20","Twenty"),paid+60_000))
        assertEquals(Outcome.REVIEW,retry.outcome)
        assertEquals(first,retry.snapshot)
    }
    @Test fun legacyWrongAmountFlagDoesNotChangeTotalsAndClearsAfterCorrection(){
        val original=capture(receipt("720","Twenty"),paid)
        val e=Evidence(Source.RECEIPT,original.fingerprint,Kind.PURCHASE,72000,party="Example Bakery",epochMillis=imported)
        val initial=Snapshot(entries=listOf(Entry("legacy",e,listOf(e))),receipts=listOf(original))
        assertEquals(listOf("legacy"),Ledger.suspectReceiptEntries(initial).map{it.id})
        assertEquals(72000L,Ledger.totals(initial,"INR").net)
        val fixed=Ledger.edit(initial,"legacy",e,e.copy(minor=2000,epochMillis=paid)).snapshot
        assertTrue(Ledger.suspectReceiptEntries(fixed).isEmpty())
        assertEquals(2000L,Ledger.totals(fixed,"INR").net)
        assertEquals(1,fixed.receipts.size)
    }
}
